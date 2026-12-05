package de.bikemaintainer.app.data.repository

import de.bikemaintainer.app.data.network.ApiProvider
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationInput
import de.bikemaintainer.app.domain.CustomSpecificationRemoved
import de.bikemaintainer.app.domain.CustomSpecificationSaved
import de.bikemaintainer.app.domain.Outcome

/** Own target values of a vehicle (Epic backend#192); changing them needs the server, there is no offline queue. */
interface CustomSpecificationRepository {
    /** All own target values in their order, archived ones last. */
    suspend fun list(vehicleId: Long): Outcome<List<CustomSpecification>>

    /** Creates one, or restores an archived one of the same name with [input] ([CustomSpecificationSaved.RESTORED]). */
    suspend fun create(vehicleId: Long, input: CustomSpecificationInput): Outcome<CustomSpecificationSaved>

    suspend fun update(vehicleId: Long, id: Long, input: CustomSpecificationInput): Outcome<CustomSpecificationSaved>

    /** Deletes one without measurements; one with measurements is archived instead. */
    suspend fun delete(vehicleId: Long, id: Long): Outcome<CustomSpecificationRemoved>

    /** Makes an archived one active again. */
    suspend fun restore(vehicleId: Long, id: Long): Outcome<Unit>
}

class ApiCustomSpecificationRepository(private val provider: ApiProvider) : CustomSpecificationRepository {
    override suspend fun list(vehicleId: Long): Outcome<List<CustomSpecification>> =
        provider.callStored { it.measurements.listCustomSpecifications(vehicleId, includeArchived = true) }
            .map { list -> list.sortedBy { it.sortOrder }.map { it.toDomain() } }

    override suspend fun create(vehicleId: Long, input: CustomSpecificationInput): Outcome<CustomSpecificationSaved> {
        var status = 0
        val result = provider.callStored { apis ->
            apis.measurements.createCustomSpecification(vehicleId, input.toRequest()).also { status = it.code() }
        }
        return result.map { if (status == HTTP_OK) CustomSpecificationSaved.RESTORED else CustomSpecificationSaved.CREATED }
    }

    override suspend fun update(vehicleId: Long, id: Long, input: CustomSpecificationInput): Outcome<CustomSpecificationSaved> =
        provider.callStored { it.measurements.updateCustomSpecification(vehicleId, id, input.toRequest()) }
            .map { CustomSpecificationSaved.UPDATED }

    override suspend fun delete(vehicleId: Long, id: Long): Outcome<CustomSpecificationRemoved> =
        // 204 (deleted) has no body, which the generic call reports as a failure with that status.
        when (val result = provider.callStored { it.measurements.deleteCustomSpecification(vehicleId, id) }) {
            is Outcome.Success -> Outcome.Success(CustomSpecificationRemoved.ARCHIVED)
            is Outcome.Failure -> if (result.error == AppError.Http(HTTP_NO_CONTENT, null)) {
                Outcome.Success(CustomSpecificationRemoved.DELETED)
            } else {
                result
            }
        }

    override suspend fun restore(vehicleId: Long, id: Long): Outcome<Unit> =
        provider.callStored { it.measurements.restoreCustomSpecification(vehicleId, id) }.map { }

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_NO_CONTENT = 204
    }
}
