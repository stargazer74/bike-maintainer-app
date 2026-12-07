package de.bikemaintainer.app.data.network

import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path

/**
 * The maintenance log as the server's own JSON, for changing a log (app#149): a PUT replaces the whole entry, so what
 * the app does not show (materials, labour cost) is sent back exactly as the server sent it, including enum values a
 * newer server knows and this app does not. Same paths as the generated `MaintenanceLogsApi`.
 */
interface RawLogsApi {
    @GET("api/v1/vehicles/{vehicleId}/maintenance-logs/{logId}")
    suspend fun getMaintenanceLog(@Path("vehicleId") vehicleId: Long, @Path("logId") logId: Long): Response<JsonObject>

    @PUT("api/v1/vehicles/{vehicleId}/maintenance-logs/{logId}")
    suspend fun updateMaintenanceLog(
        @Path("vehicleId") vehicleId: Long,
        @Path("logId") logId: Long,
        @Body request: JsonObject,
    ): Response<JsonObject>
}
