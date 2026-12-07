package de.bikemaintainer.app.data.repository

import de.bikemaintainer.app.data.repository.RepositoryTestEnv.Companion.json
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.Measurements
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.TaskInput
import de.bikemaintainer.app.domain.ServerMode
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MaintenanceRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val LOG = """{"id":9,"vehicleId":3,"performedAt":"2026-11-09","mileageAtPerformed":24100,"materials":[],
        "currency":"EUR","createdAt":"2026-11-09T10:00:00Z"}"""
    private lateinit var env: RepositoryTestEnv

    @After
    fun tearDown() {
        env.close()
    }

    private fun setUp(
        configured: Boolean = true,
        response: () -> MockResponse = { json(LOG, 201) },
    ): MaintenanceRepository {
        env = RepositoryTestEnv(tmp.newFile("s.preferences_pb"), handler = { response() })
        if (configured) runBlocking { env.settings.setServer(env.url, ServerMode.PORTAL) }
        return ApiMaintenanceRepository(env.provider)
    }

    private fun send(notes: String?) = runBlocking {
        setUp().logMaintenance(3, LocalDate.of(2026, 11, 9), 24100, setOf(1L, 2L), notes)
    }

    private fun body() = Json.parseToJsonElement(env.requests.single().body!!.utf8()).jsonObject

    private val TASK = """{"id":5,"vehicleId":3,"name":"Ventile","description":"alle 4","intervalKm":24000,
        "firstDueKm":12000,"oneTime":false,"active":true,"status":"OK"}"""

    @Test
    fun taskCarriesItsIntervals() {
        val repo = setUp(response = { json(TASK) })
        val task = (runBlocking { repo.task(3, 5) } as Outcome.Success).value
        assertEquals("/api/v1/vehicles/3/maintenance-tasks/5", env.requests.single().url.encodedPath)
        assertEquals("alle 4", task.description)
        assertEquals(24000, task.intervalKm)
        assertEquals(null, task.intervalMonths)
        assertEquals(12000, task.firstDueKm)
    }

    @Test
    fun createTaskPostsTheFields() {
        val repo = setUp(response = { json(TASK, 201) })
        val input = TaskInput("Ventile", null, 24000, 24, null, null, oneTime = false, active = true)
        assertEquals(5L, (runBlocking { repo.createTask(3, input) } as Outcome.Success).value.id)
        val request = env.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/vehicles/3/maintenance-tasks", request.url.encodedPath)
        val body = body()
        assertEquals("Ventile", body.getValue("name").jsonPrimitive.content)
        assertEquals("24000", body.getValue("intervalKm").jsonPrimitive.content)
        assertEquals("24", body.getValue("intervalMonths").jsonPrimitive.content)
    }

    @Test
    fun switchingOffSendsActiveFalse() {
        val repo = setUp(response = { json(TASK) })
        val input = TaskInput("Ventile", "alle 4", 24000, null, 12000, null, oneTime = false, active = false)
        runBlocking { repo.updateTask(3, 5, input) }
        val request = env.requests.single()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/vehicles/3/maintenance-tasks/5", request.url.encodedPath)
        assertEquals("false", body().getValue("active").jsonPrimitive.content)
        assertEquals("alle 4", body().getValue("description").jsonPrimitive.content)
    }

    @Test
    fun withoutStoredServerNotConfiguredIsReported() {
        val repo = setUp(configured = false)
        val notConfigured = Outcome.Failure(AppError.NotConfigured)
        assertEquals(notConfigured, runBlocking { repo.tasks(3) })
        assertEquals(notConfigured, runBlocking { repo.logMaintenance(3, LocalDate.of(2026, 11, 9), 1, setOf(1L), null) })
        assertEquals(0, env.requests.size)
    }

    @Test
    fun logMaintenanceSendsPerformedTaskIds() {
        assertEquals(Outcome.Success(de.bikemaintainer.app.domain.Recorded.SAVED), send("Oil changed"))
        val request = env.requests.single()
        assertEquals("/api/v1/vehicles/3/maintenance-logs", request.url.encodedPath)
        val body = body()
        assertEquals("2026-11-09", body["performedAt"]!!.jsonPrimitive.content)
        assertEquals("24100", body["mileageAtPerformed"]!!.jsonPrimitive.content)
        assertEquals(listOf("1", "2"), body["performedTaskIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("Oil changed", body["notes"]!!.jsonPrimitive.content)
    }

    @Test
    fun blankNotesAreOmitted() {
        send("  ")
        assertTrue(body()["notes"] == null || body()["notes"] == JsonNull)
    }

    @Test
    fun unreadableCreatedResponseCountsAsSaved() {
        val repo = setUp(response = { json("{", 201) })
        val result = runBlocking { repo.logMaintenance(3, LocalDate.of(2026, 11, 9), 24100, setOf(1L), null) }
        assertEquals(Outcome.Success(de.bikemaintainer.app.domain.Recorded.SAVED), result)
        assertEquals(1, env.requests.size)
    }

    @Test
    fun logMaintenanceServerErrorStaysFailure() {
        val repo = setUp(response = { json("{}", 500) })
        val result = runBlocking { repo.logMaintenance(3, LocalDate.of(2026, 11, 9), 24100, setOf(1L), null) }
        assertEquals(Outcome.Failure(AppError.Http(500, null)), result)
    }

    private val STORED_LOG = """{"id":9,"vehicleId":3,"performedAt":"2026-11-09","mileageAtPerformed":24100,
        "notes":"Öl","performedTaskIds":[1,2],
        "materials":[{"name":"Motoröl","quantity":4,"unit":"LITER","price":40.5}],"laborCost":60,
        "currency":"EUR","totalCost":100.5,
        "measurements":{"tires":{"treadFront":3.5,"treadFrontStatus":"OK","treadRearStatus":"UNKNOWN","pressureFrontStatus":"UNKNOWN","pressureRearStatus":"UNKNOWN"}},"createdAt":"2026-11-09T10:00:00Z"}"""

    private val NEWER_LOG = """{"id":9,"vehicleId":3,"performedAt":"2026-11-09","mileageAtPerformed":24100,
        "clientEntryId":"2a7c2f4e-2a1f-4b55-9a51-3f9c1b0d6e11","performedTaskIds":[1],
        "materials":[{"name":"Motoröl","quantity":4,"unit":"BARREL","partNumber":"ART-1","price":40.5,"lineTotal":40.5}],
        "laborCost":60,"currency":"JPY","totalCost":100.5,
        "measurements":{"tires":{"treadFront":3.5,"treadFrontStatus":"WORN","treadRearStatus":"UNKNOWN","pressureFrontStatus":"UNKNOWN","pressureRearStatus":"UNKNOWN"}},"createdAt":"2026-11-09T10:00:00Z"}"""

    private val OLDER_LOG = """{"id":8,"vehicleId":3,"performedAt":"2026-05-01","mileageAtPerformed":20000,
        "performedTaskIds":[1],"materials":[],"currency":"EUR","createdAt":"2026-05-01T10:00:00Z"}"""

    private fun setUpLogs(handler: (mockwebserver3.RecordedRequest) -> MockResponse): ApiMaintenanceRepository {
        env = RepositoryTestEnv(tmp.newFile("s.preferences_pb"), handler = handler)
        runBlocking { env.settings.setServer(env.url, ServerMode.PORTAL) }
        val offline = de.bikemaintainer.app.data.storage.FileOfflineStore(
            java.io.File(tmp.root, "offline"),
            de.bikemaintainer.app.api.infrastructure.Serializer.kotlinxSerializationJson,
            java.time.Clock.systemUTC(),
        )
        return ApiMaintenanceRepository(env.provider, offline)
    }

    @Test
    fun logsAreNewestFirstAndReadableOffline() {
        val repo = setUpLogs { json("[$OLDER_LOG,$STORED_LOG]") }
        val logs = (runBlocking { repo.logs(3) } as Outcome.Success).value
        assertEquals("/api/v1/vehicles/3/maintenance-logs", env.requests.single().url.encodedPath)
        assertEquals(listOf(9L, 8L), logs.map { it.id })
        val log = logs.first()
        assertEquals(LocalDate.of(2026, 11, 9), log.performedAt)
        assertEquals(24100, log.mileage)
        assertEquals(setOf(1L, 2L), log.taskIds)
        assertEquals("Öl", log.notes)
        assertEquals(java.math.BigDecimal("3.5"), log.measurements!!.tires!!.treadFront.value)

        env.server.close() // no connection from here on
        val offline = runBlocking { repo.logs(3) } as Outcome.Success
        assertEquals(listOf(9L, 8L), offline.value.map { it.id })
        assertTrue(offline.asOf != null)
        assertEquals(listOf(9L, 8L), runBlocking { repo.storedLogs(3) }!!.value.map { it.id })
    }

    @Test
    fun updatingALogKeepsMaterialsAndLaborCost() {
        val repo = setUpLogs { req -> if (req.method == "GET") json(STORED_LOG) else json(STORED_LOG) }
        val result = runBlocking {
            repo.updateLog(3, 9, LocalDate.of(2026, 11, 10), 24200, setOf(1L), "  ", null)
        }
        assertEquals(Outcome.Success(Unit), result)
        val (get, put) = env.requests
        assertEquals("GET", get.method)
        assertEquals("/api/v1/vehicles/3/maintenance-logs/9", get.url.encodedPath)
        assertEquals("PUT", put.method)
        assertEquals("/api/v1/vehicles/3/maintenance-logs/9", put.url.encodedPath)
        val body = Json.parseToJsonElement(put.body!!.utf8()).jsonObject
        assertEquals("2026-11-10", body["performedAt"]!!.jsonPrimitive.content)
        assertEquals("24200", body["mileageAtPerformed"]!!.jsonPrimitive.content)
        assertEquals(listOf("1"), body["performedTaskIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(body["notes"] == null || body["notes"] == JsonNull)
        val material = body["materials"]!!.jsonArray.single().jsonObject
        assertEquals("Motoröl", material["name"]!!.jsonPrimitive.content)
        assertEquals("LITER", material["unit"]!!.jsonPrimitive.content)
        assertEquals("40.5", material["price"]!!.jsonPrimitive.content)
        assertEquals("60", body["laborCost"]!!.jsonPrimitive.content)
    }

    @Test
    fun removingAllMeasurementsOfALogSendsAnEmptyMeasurementsObject() {
        // app#148: a PUT without `measurements` keeps the stored ones, so removing them all must say so.
        val repo = setUpLogs { json(STORED_LOG) }
        val result = runBlocking { repo.updateLog(3, 9, LocalDate.of(2026, 11, 10), 24200, setOf(1L), null, null) }
        assertEquals(Outcome.Success(Unit), result)
        val body = Json.parseToJsonElement(env.requests.last().body!!.utf8()).jsonObject
        val measurements = body["measurements"]!!.jsonObject
        assertEquals(listOf("customMeasurements"), measurements.filterValues { it != JsonNull }.keys.toList())
        assertTrue(measurements["customMeasurements"]!!.jsonArray.isEmpty())
    }

    @Test
    fun removingAllMeasurementsAlsoWhenTheFormPassesAnEmptySet() {
        val repo = setUpLogs { json(STORED_LOG) }
        runBlocking { repo.updateLog(3, 9, LocalDate.of(2026, 11, 10), 24200, setOf(1L), null, Measurements()) }
        val body = Json.parseToJsonElement(env.requests.last().body!!.utf8()).jsonObject
        assertTrue(body["measurements"]!!.jsonObject["customMeasurements"]!!.jsonArray.isEmpty())
    }

    @Test
    fun aLogWithoutMeasurementsStaysWithout() {
        val repo = setUpLogs { json(OLDER_LOG) }
        runBlocking { repo.updateLog(3, 8, LocalDate.of(2026, 5, 2), 20000, setOf(1L), null, null) }
        val body = Json.parseToJsonElement(env.requests.last().body!!.utf8()).jsonObject
        assertTrue(body["measurements"] == null || body["measurements"] == JsonNull)
    }

    @Test
    fun aNewerServersUnknownValuesDoNotHideTheLogBook() {
        // app#149: currency, material unit and measurement status this app does not know yet.
        val repo = setUpLogs { json(if (it.url.encodedPath.endsWith("/9")) NEWER_LOG else "[$NEWER_LOG]") }
        val logs = (runBlocking { repo.logs(3) } as Outcome.Success).value
        assertEquals(listOf(9L), logs.map { it.id })
        val log = (runBlocking { repo.log(3, 9) } as Outcome.Success).value
        assertEquals(java.math.BigDecimal("3.5"), log.measurements!!.tires!!.treadFront.value)
    }

    @Test
    fun changingALogKeepsValuesTheAppDoesNotKnow() {
        val repo = setUpLogs { json(NEWER_LOG) }
        val result = runBlocking { repo.updateLog(3, 9, LocalDate.of(2026, 11, 10), 24200, setOf(1L), null, null) }
        assertEquals(Outcome.Success(Unit), result)
        val body = Json.parseToJsonElement(env.requests.last().body!!.utf8()).jsonObject
        val material = body["materials"]!!.jsonArray.single().jsonObject
        assertEquals("BARREL", material["unit"]!!.jsonPrimitive.content)
        assertEquals("ART-1", material["partNumber"]!!.jsonPrimitive.content)
        assertEquals(setOf("name", "quantity", "unit", "partNumber", "price"), material.keys)
        assertEquals("60", body["laborCost"]!!.jsonPrimitive.content)
        assertEquals("2a7c2f4e-2a1f-4b55-9a51-3f9c1b0d6e11", body["clientEntryId"]!!.jsonPrimitive.content)
        assertTrue(body["currency"] == null)
    }

    @Test
    fun updatingADeletedLogIsNotFound() {
        val repo = setUpLogs { json("{}", 404) }
        val result = runBlocking { repo.updateLog(3, 9, LocalDate.of(2026, 11, 10), 24200, setOf(1L), null, null) }
        assertEquals(Outcome.Failure(AppError.NotFound), result)
        assertEquals(1, env.requests.size)
    }

    @Test
    fun loadingAndDeletingALog() {
        val repo = setUpLogs { req -> if (req.method == "DELETE") MockResponse.Builder().code(204).build() else json(STORED_LOG) }
        val log = (runBlocking { repo.log(3, 9) } as Outcome.Success).value
        assertEquals(9L, log.id)
        assertEquals(Outcome.Success(Unit), runBlocking { repo.deleteLog(3, 9) })
        assertEquals("DELETE", env.requests.last().method)
        assertEquals("/api/v1/vehicles/3/maintenance-logs/9", env.requests.last().url.encodedPath)
    }

    @Test
    fun deletingAnAlreadyDeletedLogIsNotFound() {
        val repo = setUpLogs { json("{}", 404) }
        assertEquals(Outcome.Failure(AppError.NotFound), runBlocking { repo.deleteLog(3, 9) })
    }
}
