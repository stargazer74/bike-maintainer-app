package de.bikemaintainer.app.ui

import de.bikemaintainer.app.data.repository.CustomSpecificationRepository
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationInput
import de.bikemaintainer.app.domain.CustomSpecificationRemoved
import de.bikemaintainer.app.domain.CustomSpecificationSaved
import de.bikemaintainer.app.domain.Outcome

/** Configurable [CustomSpecificationRepository]; records the calls. */
class FakeCustomSpecificationRepository : CustomSpecificationRepository {
    var listResult: Outcome<List<CustomSpecification>> = Outcome.Success(emptyList())
    var saveResult: Outcome<CustomSpecificationSaved>? = null
    var deleteResult: Outcome<CustomSpecificationRemoved> = Outcome.Success(CustomSpecificationRemoved.DELETED)
    var restoreResult: Outcome<Unit> = Outcome.Success(Unit)
    val calls = mutableListOf<String>()
    val inputs = mutableListOf<CustomSpecificationInput>()

    override suspend fun list(vehicleId: Long) = listResult.also { calls += "list $vehicleId" }

    override suspend fun create(vehicleId: Long, input: CustomSpecificationInput): Outcome<CustomSpecificationSaved> {
        calls += "create $vehicleId"
        inputs += input
        return saveResult ?: Outcome.Success(CustomSpecificationSaved.CREATED)
    }

    override suspend fun update(vehicleId: Long, id: Long, input: CustomSpecificationInput): Outcome<CustomSpecificationSaved> {
        calls += "update $vehicleId $id"
        inputs += input
        return saveResult ?: Outcome.Success(CustomSpecificationSaved.UPDATED)
    }

    override suspend fun delete(vehicleId: Long, id: Long) = deleteResult.also { calls += "delete $vehicleId $id" }

    override suspend fun restore(vehicleId: Long, id: Long) = restoreResult.also { calls += "restore $vehicleId $id" }
}
