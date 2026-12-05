package de.bikemaintainer.app.domain

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomSpecificationsTest {
    private val valid = CustomSpecificationDraft(name = " Elektrodenabstand ", unit = " mm ", min = "0,6", max = "0.7", taskId = 4)

    @Test fun validDraftBecomesTrimmedInput() {
        assertEquals(
            CustomSpecificationInput("Elektrodenabstand", "mm", BigDecimal("0.6"), BigDecimal("0.7"), 4),
            valid.toInput(),
        )
    }

    @Test fun oneLimitIsEnoughAndMayBeNegative() {
        val input = CustomSpecificationDraft(name = "Frostschutz", unit = "°C", max = "-25").toInput()
        assertEquals(CustomSpecificationInput("Frostschutz", "°C", null, BigDecimal("-25"), null), input)
    }

    @Test fun needsNameUnitAndALimit() {
        assertEquals(
            setOf(CustomSpecificationField.NAME, CustomSpecificationField.UNIT, CustomSpecificationField.NO_LIMIT),
            CustomSpecificationDraft().invalidFields(),
        )
        assertNull(CustomSpecificationDraft().toInput())
    }

    @Test fun checksLengthsLimitsAndOrder() {
        val tooLong = valid.copy(name = "x".repeat(CustomLimits.MAX_NAME + 1), unit = "y".repeat(CustomLimits.MAX_UNIT + 1))
        assertEquals(setOf(CustomSpecificationField.NAME, CustomSpecificationField.UNIT), tooLong.invalidFields())
        assertEquals(setOf(CustomSpecificationField.MIN), valid.copy(min = "0,1234").invalidFields())
        assertEquals(setOf(CustomSpecificationField.MAX), valid.copy(max = "100000").invalidFields())
        assertEquals(setOf(CustomSpecificationField.MIN_ABOVE_MAX), valid.copy(min = "0,8").invalidFields())
    }

    @Test fun nameOfAnotherActiveTargetValueIsTakenIgnoringCase() {
        assertEquals(setOf(CustomSpecificationField.NAME_TAKEN), valid.invalidFields(listOf("ELEKTRODENABSTAND")))
        assertEquals(emptySet<CustomSpecificationField>(), valid.invalidFields(listOf("Leerlauf")))
    }

    @Test fun draftOfAStoredTargetValueReadsLikeInput() {
        val spec = CustomSpecification(1, "Leerlauf", "U/min", BigDecimal("1100.000"), null, 3)
        assertEquals(CustomSpecificationDraft("Leerlauf", "U/min", "1100", "", 3), CustomSpecificationDraft.of(spec, ','))
        assertEquals("0,65", BigDecimal("0.650").toInputText(','))
    }

    @Test fun contextOffersOnlyActiveTargetValues() {
        val active = CustomSpecification(1, "A", "mm", max = BigDecimal.ONE)
        val archived = CustomSpecification(2, "B", "mm", max = BigDecimal.ONE, archived = true)
        val context = MeasurementContext(emptyList(), Specification(), LatestMeasurements(), listOf(active, archived))
        assertEquals(listOf(active), context.activeCustom)
        assertEquals(false, Measurements(custom = listOf(CustomMeasurement(1, BigDecimal.ONE))).isEmpty)
    }
}
