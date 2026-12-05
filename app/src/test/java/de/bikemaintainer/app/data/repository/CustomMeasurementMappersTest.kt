package de.bikemaintainer.app.data.repository

import de.bikemaintainer.app.api.models.CustomMeasurementRequest
import de.bikemaintainer.app.domain.CustomMeasurement
import de.bikemaintainer.app.domain.Measurements
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomMeasurementMappersTest {
    @Test
    fun requestAlwaysListsOwnTargetValues() {
        val request = Measurements(custom = listOf(CustomMeasurement(7, BigDecimal("-30"), name = "ignored"))).toRequest()
        assertEquals(listOf(CustomMeasurementRequest(7, BigDecimal("-30"))), request.customMeasurements)
        // An empty list (not a missing one): editing a log removes values taken out in the app.
        assertEquals(emptyList<CustomMeasurementRequest>(), Measurements().toRequest().customMeasurements)
    }

    @Test
    fun queuedRequestComesBackWithItsValues() {
        val request = Measurements(custom = listOf(CustomMeasurement(7, BigDecimal("0.8")))).toRequest()
        assertEquals(listOf(CustomMeasurement(7, BigDecimal("0.8"))), request.toDomain().custom)
    }
}
