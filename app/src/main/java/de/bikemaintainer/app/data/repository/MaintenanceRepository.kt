package de.bikemaintainer.app.data.repository

import de.bikemaintainer.app.api.infrastructure.Serializer
import de.bikemaintainer.app.api.models.MaintenanceLogRequest
import de.bikemaintainer.app.api.models.MaintenanceLogResponse
import de.bikemaintainer.app.api.models.MaintenanceMaterialRequest
import de.bikemaintainer.app.api.models.MaintenanceTaskRequest
import de.bikemaintainer.app.data.network.ApiProvider
import de.bikemaintainer.app.data.storage.OfflineStore
import de.bikemaintainer.app.data.storage.OutboxEntry
import de.bikemaintainer.app.domain.MaintenanceLog
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.Measurements
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.Recorded
import de.bikemaintainer.app.domain.Snapshot
import de.bikemaintainer.app.domain.TaskInput
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Maintenance tasks and logs; implemented by [ApiMaintenanceRepository], faked in UI tests. */
interface MaintenanceRepository {
    suspend fun tasks(vehicleId: Long): Outcome<List<MaintenanceTask>>

    /** The task list as stored on the device, without asking the server (app#69). */
    suspend fun storedTasks(vehicleId: Long): Snapshot<List<MaintenanceTask>>? = null

    suspend fun task(vehicleId: Long, taskId: Long): Outcome<MaintenanceTask>

    suspend fun createTask(vehicleId: Long, input: TaskInput): Outcome<MaintenanceTask>

    /** PUT replaces the whole task: [input] carries every field, including whether it is active. */
    suspend fun updateTask(vehicleId: Long, taskId: Long, input: TaskInput): Outcome<MaintenanceTask>

    /**
     * [clientEntryId] identifies this recording: the same id twice never creates two logs (keep it across retries of
     * the same form). Without a connection the log is kept on the device and sent later ([Recorded.QUEUED]). The
     * server raises the vehicle's mileage with a log above it (backend#90).
     */
    suspend fun logMaintenance(
        vehicleId: Long,
        performedAt: LocalDate,
        mileage: Int,
        taskIds: Set<Long>,
        notes: String?,
        measurements: Measurements? = null,
        clientEntryId: UUID = UUID.randomUUID(),
        /** Kept with a queued log, to name a task deleted before it is sent (app#70). */
        taskNames: Map<Long, String> = emptyMap(),
    ): Outcome<Recorded>

    /** The log book, newest first; without a connection the stored one (app#141). */
    suspend fun logs(vehicleId: Long): Outcome<List<MaintenanceLog>>

    /** The log book as stored on the device, without asking the server. */
    suspend fun storedLogs(vehicleId: Long): Snapshot<List<MaintenanceLog>>? = null

    /** One entry, online only: it is opened to be changed. */
    suspend fun log(vehicleId: Long, logId: Long): Outcome<MaintenanceLog>

    /**
     * Replaces the entry [logId], online only. Materials and labour cost, which the app does not show, are taken over
     * unchanged from the server's current version.
     */
    suspend fun updateLog(
        vehicleId: Long,
        logId: Long,
        performedAt: LocalDate,
        mileage: Int,
        taskIds: Set<Long>,
        notes: String?,
        measurements: Measurements?,
    ): Outcome<Unit>

    /** Deletes the entry [logId], online only. */
    suspend fun deleteLog(vehicleId: Long, logId: Long): Outcome<Unit>
}

/** Without a connection, the task lists come from [offline] (see [callCached]); single tasks are edited online only. */
class ApiMaintenanceRepository(
    private val provider: ApiProvider,
    private val offline: OfflineStore = OfflineStore.None,
    /** Where recordings go without a connection; null: they fail with [AppError.Network] (tests). */
    private val pending: PendingRepository? = null,
    private val clock: Clock = Clock.systemUTC(),
) : MaintenanceRepository {
    override suspend fun tasks(vehicleId: Long): Outcome<List<MaintenanceTask>> =
        provider.callCached(offline, OfflineKeys.tasks(vehicleId), TASKS) { it.tasks.listMaintenanceTasks(vehicleId) }
            .map { list -> list.map { it.toDomain() } }

    override suspend fun storedTasks(vehicleId: Long): Snapshot<List<MaintenanceTask>>? =
        offline.load(OfflineKeys.tasks(vehicleId), TASKS)?.let { stored ->
            Snapshot(stored.value.map { it.toDomain() }, stored.fetchedAt)
        }

    override suspend fun task(vehicleId: Long, taskId: Long): Outcome<MaintenanceTask> =
        provider.callStored { it.tasks.getMaintenanceTask(vehicleId, taskId) }.map { it.toDomain() }

    override suspend fun createTask(vehicleId: Long, input: TaskInput): Outcome<MaintenanceTask> =
        provider.callStored { it.tasks.createMaintenanceTask(vehicleId, input.toRequest()) }.map { it.toDomain() }

    override suspend fun updateTask(vehicleId: Long, taskId: Long, input: TaskInput): Outcome<MaintenanceTask> =
        provider.callStored { it.tasks.updateMaintenanceTask(vehicleId, taskId, input.toRequest()) }.map { it.toDomain() }

    private fun TaskInput.toRequest() = MaintenanceTaskRequest(
        name = name,
        description = description,
        intervalKm = intervalKm,
        intervalMonths = intervalMonths,
        firstDueKm = firstDueKm,
        firstDueMonths = firstDueMonths,
        oneTime = oneTime,
        active = active,
    )

    /**
     * A 2xx whose body cannot be read (Http(-1)) means the POST reached the server and the log exists;
     * reporting a failure would invite a retry that creates a duplicate.
     */
    private fun Outcome<Unit>.unreadableCreatedAsSaved(): Outcome<Unit> =
        if (this is Outcome.Failure && error == AppError.Http(-1, null)) Outcome.Success(Unit) else this

    private suspend fun queued(
        vehicleId: Long,
        request: MaintenanceLogRequest,
        taskNames: Map<Long, String>,
    ): Outcome<Recorded> {
        val entry = OutboxEntry(
            id = request.clientEntryId.toString(),
            vehicleId = vehicleId,
            createdAt = clock.millis(),
            log = request,
            taskNames = taskNames.filterKeys { it in request.performedTaskIds.orEmpty() },
        )
        return if (pending!!.enqueue(entry)) Outcome.Success(Recorded.QUEUED) else Outcome.Failure(AppError.Storage)
    }

    /** Blank [notes] are not sent (the spec requires at least one character); empty [measurements] neither. */
    override suspend fun logMaintenance(
        vehicleId: Long,
        performedAt: LocalDate,
        mileage: Int,
        taskIds: Set<Long>,
        notes: String?,
        measurements: Measurements?,
        clientEntryId: UUID,
        taskNames: Map<Long, String>,
    ): Outcome<Recorded> {
        val request = logRequest(clientEntryId, performedAt, mileage, taskIds, notes, measurements)
        val result = provider.callStored { it.logs.createMaintenanceLog(vehicleId, request) }.map { }
            .unreadableCreatedAsSaved()
        return when {
            result is Outcome.Success -> Outcome.Success(Recorded.SAVED)
            result is Outcome.Failure && result.error == AppError.Network && pending != null ->
                queued(vehicleId, request, taskNames)
            else -> result as Outcome.Failure
        }
    }

    override suspend fun logs(vehicleId: Long): Outcome<List<MaintenanceLog>> =
        provider.callCached(offline, OfflineKeys.logs(vehicleId), LOGS) { it.logs.listMaintenanceLogs(vehicleId) }
            .map { it.toLogBook() }

    override suspend fun storedLogs(vehicleId: Long): Snapshot<List<MaintenanceLog>>? =
        offline.load(OfflineKeys.logs(vehicleId), LOGS)?.let { Snapshot(it.value.toLogBook(), it.fetchedAt) }

    override suspend fun log(vehicleId: Long, logId: Long): Outcome<MaintenanceLog> =
        provider.callStored { it.logs.getMaintenanceLog(vehicleId, logId) }.map { it.toDomain() }

    override suspend fun updateLog(
        vehicleId: Long,
        logId: Long,
        performedAt: LocalDate,
        mileage: Int,
        taskIds: Set<Long>,
        notes: String?,
        measurements: Measurements?,
    ): Outcome<Unit> {
        // PUT replaces the whole entry: what the app does not show comes from the server's current version, as the
        // server's own JSON, so values a newer server knows and this app does not are kept (app#149).
        val current = when (val result = provider.callStored { it.rawLogs.getMaintenanceLog(vehicleId, logId) }) {
            is Outcome.Failure -> return result
            is Outcome.Success -> result.value
        }
        val shown = MaintenanceLogRequest(
            performedAt = performedAt,
            mileageAtPerformed = mileage,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            performedTaskIds = taskIds,
            measurements = updatedMeasurements(measurements, hadMeasurements = current["measurements"].let { it != null && it != JsonNull }),
        )
        val request = JsonObject(
            Serializer.kotlinxSerializationJson.encodeToJsonElement(MaintenanceLogRequest.serializer(), shown).jsonObject +
                keptFrom(current),
        )
        return provider.callStored { it.rawLogs.updateMaintenanceLog(vehicleId, logId, request) }.map { }
            .unreadableCreatedAsSaved()
    }

    override suspend fun deleteLog(vehicleId: Long, logId: Long): Outcome<Unit> =
        provider.callStoredNoBody { it.logs.deleteMaintenanceLog(vehicleId, logId) }

    private companion object {
        val LOGS = ListSerializer(MaintenanceLogResponse.serializer())
    }
}

/**
 * The measurements of a changed log (app#148). A PUT without `measurements` keeps the stored ones, so when the entry
 * had measurements and none are left, an empty object is sent (own target values as an empty list) to remove them.
 */
private fun updatedMeasurements(measurements: Measurements?, hadMeasurements: Boolean) = when {
    measurements != null && !measurements.isEmpty -> measurements.toRequest()
    hadMeasurements -> Measurements().toRequest()
    else -> null
}

/** The material fields a request takes; the response has the same names plus computed ones. */
private val MATERIAL_FIELDS: Set<String> = MaintenanceMaterialRequest.serializer().descriptor.let { d ->
    (0 until d.elementsCount).map { d.getElementName(it) }.toSet()
}

/** What a changed log keeps from the server's [current] JSON unchanged: client entry id, materials, labour cost. */
private fun keptFrom(current: JsonObject): Map<String, JsonElement> = buildMap {
    current["clientEntryId"]?.let { put("clientEntryId", it) }
    val materials = (current["materials"] as? JsonArray).orEmpty()
    put("materials", JsonArray(materials.map { JsonObject(it.jsonObject.filterKeys { key -> key in MATERIAL_FIELDS }) }))
    current["laborCost"]?.let { put("laborCost", it) }
}

/** Newest first; on the same day the later recorded one first. */
private fun List<MaintenanceLogResponse>.toLogBook(): List<MaintenanceLog> =
    sortedWith(compareByDescending<MaintenanceLogResponse> { it.performedAt }.thenByDescending { it.createdAt })
        .map { it.toDomain() }

private fun MaintenanceLogResponse.toDomain() = MaintenanceLog(
    id = id,
    performedAt = performedAt,
    mileage = mileageAtPerformed,
    taskIds = performedTaskIds.orEmpty().toSet(),
    notes = notes,
    measurements = measurements?.toDomain(),
)

/** Blank [notes] are not sent (the spec requires at least one character); empty [measurements] neither. */
internal fun logRequest(
    clientEntryId: UUID,
    performedAt: LocalDate,
    mileage: Int,
    taskIds: Set<Long>,
    notes: String?,
    measurements: Measurements?,
) = MaintenanceLogRequest(
    clientEntryId = clientEntryId,
    performedAt = performedAt,
    mileageAtPerformed = mileage,
    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
    performedTaskIds = taskIds,
    measurements = measurements?.takeUnless { it.isEmpty }?.toRequest(),
)
