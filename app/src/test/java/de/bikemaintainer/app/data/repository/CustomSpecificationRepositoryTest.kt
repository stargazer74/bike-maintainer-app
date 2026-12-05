package de.bikemaintainer.app.data.repository

import de.bikemaintainer.app.data.repository.RepositoryTestEnv.Companion.json
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationInput
import de.bikemaintainer.app.domain.CustomSpecificationRemoved
import de.bikemaintainer.app.domain.CustomSpecificationSaved
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.ServerMode
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CustomSpecificationRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private lateinit var env: RepositoryTestEnv

    private val spec = """{"id":7,"name":"Leerlauf","unit":"U/min","min":1100,"max":1300,"taskId":2,"sortOrder":0,"archived":false}"""
    private val input = CustomSpecificationInput("Leerlauf", "U/min", BigDecimal("1100"), null, null)

    @After
    fun tearDown() {
        env.close()
    }

    private fun setUp(handler: (RecordedRequest) -> MockResponse): CustomSpecificationRepository {
        env = RepositoryTestEnv(tmp.newFile("s.preferences_pb"), handler = handler)
        runBlocking { env.settings.setServer(env.url, ServerMode.PORTAL) }
        return ApiCustomSpecificationRepository(env.provider)
    }

    @Test
    fun listAsksForArchivedOnesAndSortsByOrder() {
        val repo = setUp {
            json(
                """[{"id":8,"name":"B","unit":"mm","max":1,"sortOrder":1,"archived":true},$spec]""",
            )
        }
        val list = (runBlocking { repo.list(3) } as Outcome.Success).value
        assertEquals(
            listOf(
                CustomSpecification(7, "Leerlauf", "U/min", BigDecimal("1100"), BigDecimal("1300"), 2, false),
                CustomSpecification(8, "B", "mm", null, BigDecimal("1"), null, true),
            ),
            list,
        )
        val request = env.requests.single()
        assertEquals("/api/v1/vehicles/3/custom-specifications", request.url.encodedPath)
        assertEquals("true", request.url.queryParameter("includeArchived"))
    }

    @Test
    fun createTellsCreatedFromRestored() {
        var code = 201
        val repo = setUp { json(spec, code) }
        assertEquals(Outcome.Success(CustomSpecificationSaved.CREATED), runBlocking { repo.create(3, input) })
        code = 200
        assertEquals(Outcome.Success(CustomSpecificationSaved.RESTORED), runBlocking { repo.create(3, input) })
        val body = Json.parseToJsonElement(env.requests.first().body!!.utf8()).jsonObject
        assertEquals("Leerlauf", body["name"]!!.jsonPrimitive.content)
        assertEquals("1100", body["min"]!!.jsonPrimitive.content)
    }

    @Test
    fun updateAndRestoreUseTheirEndpoints() {
        val repo = setUp { json(spec) }
        assertEquals(Outcome.Success(CustomSpecificationSaved.UPDATED), runBlocking { repo.update(3, 7, input) })
        assertEquals(Outcome.Success(Unit), runBlocking { repo.restore(3, 7) })
        assertEquals(
            listOf("PUT /api/v1/vehicles/3/custom-specifications/7", "POST /api/v1/vehicles/3/custom-specifications/7/restore"),
            env.requests.map { "${it.method} ${it.url.encodedPath}" },
        )
    }

    @Test
    fun deleteTellsDeletedFromArchived() {
        var response = MockResponse.Builder().code(204).build()
        val repo = setUp { response }
        assertEquals(Outcome.Success(CustomSpecificationRemoved.DELETED), runBlocking { repo.delete(3, 7) })
        response = json(spec.replace("\"archived\":false", "\"archived\":true"))
        assertEquals(Outcome.Success(CustomSpecificationRemoved.ARCHIVED), runBlocking { repo.delete(3, 7) })
        response = json("""{"code":"NOT_FOUND"}""", 404)
        assertEquals(Outcome.Failure(AppError.NotFound), runBlocking { repo.delete(3, 7) })
    }

    @Test
    fun conflictKeepsItsCode() {
        val repo = setUp { json("""{"code":"CUSTOM_SPECIFICATION_LIMIT"}""", 409) }
        assertEquals(Outcome.Failure(AppError.Http(409, "CUSTOM_SPECIFICATION_LIMIT")), runBlocking { repo.create(3, input) })
    }
}
