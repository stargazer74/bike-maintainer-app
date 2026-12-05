package de.bikemaintainer.app.data.network

import kotlinx.serialization.json.JsonArray
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path

/**
 * `GET /api/v1/vehicles/{vehicleId}/worksheets` as plain JSON. The generated client fails the whole answer on a
 * template it does not know – a server newer than the app (e.g. `CUSTOM` from API 2.23) would hide every template.
 * Read this way, templates the app does not know are skipped instead (see `templateNames`).
 */
interface WorksheetTemplatesApi {
    @GET("api/v1/vehicles/{vehicleId}/worksheets")
    suspend fun listWorksheetTemplates(@Path("vehicleId") vehicleId: Long): Response<JsonArray>
}
