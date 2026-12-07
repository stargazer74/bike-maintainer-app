package de.bikemaintainer.app.data.network

import de.bikemaintainer.app.api.infrastructure.Serializer
import de.bikemaintainer.app.api.models.Currency
import de.bikemaintainer.app.api.models.MaintenanceLogResponse
import de.bikemaintainer.app.api.models.MaterialUnit
import de.bikemaintainer.app.api.models.MeasurementStatus
import de.bikemaintainer.app.api.models.UserResponse
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Converter
import retrofit2.Retrofit

class UnknownEnumConverterFactoryTest {
    private val factory = UnknownEnumConverterFactory(Serializer.kotlinxSerializationJson)
    private val retrofit = Retrofit.Builder().baseUrl("http://localhost/").build()

    private fun log(currency: String, unit: String, status: String) = """{"id":9,"vehicleId":3,
        "performedAt":"2026-11-09","mileageAtPerformed":24100,"currency":"$currency","createdAt":"2026-11-09T10:00:00Z",
        "materials":[{"name":"Motoröl","quantity":4,"unit":"$unit"}],
        "measurements":{"brakes":{"padFront":3.5,"padFrontStatus":"$status","padRearStatus":"OK",
            "discFrontStatus":"UNKNOWN","discRearStatus":"UNKNOWN"},
            "customMeasurements":[{"customSpecificationId":1,"name":"Akku","unit":"V","archived":false,"value":12.6,"status":"$status"}]}}"""

    private fun <T> decode(type: Type, body: String): T {
        @Suppress("UNCHECKED_CAST")
        val converter = factory.responseBodyConverter(type, emptyArray(), retrofit)!! as Converter<ResponseBody, T>
        return converter.convert(body.toResponseBody("application/json".toMediaType()))!!
    }

    private val listOfLogs = object : ParameterizedType {
        override fun getRawType(): Type = List::class.java
        override fun getActualTypeArguments(): Array<Type> = arrayOf(MaintenanceLogResponse::class.java)
        override fun getOwnerType(): Type? = null
    }

    @Test fun unknownValuesOfANewerServerDoNotFailALog() {
        val log = decode<MaintenanceLogResponse>(MaintenanceLogResponse::class.java, log("JPY", "BARREL", "WORN"))
        assertEquals(Currency.EUR, log.currency)
        assertEquals(MaterialUnit.PIECE, log.materials.single().unit)
        assertEquals(MeasurementStatus.UNKNOWN, log.measurements!!.brakes!!.padFrontStatus)
        assertEquals(MeasurementStatus.OK, log.measurements!!.brakes!!.padRearStatus)
        assertEquals(MeasurementStatus.UNKNOWN, log.measurements!!.customMeasurements!!.single().status)
    }

    @Test fun knownValuesStayAsTheyAre() {
        val log = decode<MaintenanceLogResponse>(MaintenanceLogResponse::class.java, log("CHF", "LITER", "OUT_OF_RANGE"))
        assertEquals(Currency.CHF, log.currency)
        assertEquals(MaterialUnit.LITER, log.materials.single().unit)
        assertEquals(MeasurementStatus.OUT_OF_RANGE, log.measurements!!.brakes!!.padFrontStatus)
    }

    @Test fun theLogBookIsReadWithUnknownValues() {
        val logs = decode<List<MaintenanceLogResponse>>(listOfLogs, "[${log("JPY", "BARREL", "WORN")}]")
        assertEquals(listOf(9L), logs.map { it.id })
    }

    @Test fun otherTypesPassThrough() {
        assertNull(factory.responseBodyConverter(UserResponse::class.java, emptyArray(), retrofit))
    }
}
