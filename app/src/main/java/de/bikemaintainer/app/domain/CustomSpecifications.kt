package de.bikemaintainer.app.domain

import java.math.BigDecimal

/**
 * An own target value of a vehicle (Epic backend#192), e.g. spark plug gap: at least one limit, in a unit the user
 * chose. [taskId] links it to a maintenance task, so recording that task suggests it. Archived ones have measurements
 * but were deleted: they are no longer offered for new measurements, the history keeps them.
 */
data class CustomSpecification(
    val id: Long,
    val name: String,
    val unit: String,
    val min: BigDecimal? = null,
    val max: BigDecimal? = null,
    val taskId: Long? = null,
    val archived: Boolean = false,
)

/** What creating or changing an own target value sends. */
data class CustomSpecificationInput(
    val name: String,
    val unit: String,
    val min: BigDecimal?,
    val max: BigDecimal?,
    val taskId: Long?,
)

/** How a save ended: created, or an archived target value of the same name was restored with the new values. */
enum class CustomSpecificationSaved { CREATED, RESTORED, UPDATED }

/** Deleting removes a target value without measurements; one with measurements is archived instead. */
enum class CustomSpecificationRemoved { DELETED, ARCHIVED }

/** Limits of the API for own target values and their measurements. */
object CustomLimits {
    /** Highest absolute value of a limit or a measured value; negative values are allowed (e.g. -25 °C). */
    val VALUE = BigDecimal("99999.999")
    const val DECIMALS = 3
    const val MAX_NAME = 100
    const val MAX_UNIT = 20

    /** Active target values per vehicle; the backend answers 409 [LIMIT_CODE] beyond. */
    const val MAX_ACTIVE = 50
    const val LIMIT_CODE = "CUSTOM_SPECIFICATION_LIMIT"
}

/** A problem of the form for an own target value. */
enum class CustomSpecificationField { NAME, NAME_TAKEN, UNIT, MIN, MAX, NO_LIMIT, MIN_ABOVE_MAX }

/** The form for an own target value as typed; empty limits mean "no limit". */
data class CustomSpecificationDraft(
    val name: String = "",
    val unit: String = "",
    val min: String = "",
    val max: String = "",
    val taskId: Long? = null,
) {
    /**
     * Problems like the API checks them. [takenNames] are the names of the other active target values (case
     * ignored, like the backend); the name of an archived one is fine, saving restores it.
     */
    fun invalidFields(takenNames: Collection<String> = emptyList()): Set<CustomSpecificationField> = buildSet {
        val trimmedName = name.trim()
        when {
            trimmedName.isEmpty() || trimmedName.length > CustomLimits.MAX_NAME -> add(CustomSpecificationField.NAME)
            takenNames.any { it.equals(trimmedName, ignoreCase = true) } -> add(CustomSpecificationField.NAME_TAKEN)
        }
        if (unit.isBlank() || unit.trim().length > CustomLimits.MAX_UNIT) add(CustomSpecificationField.UNIT)
        val minInput = parseLimit(min)
        val maxInput = parseLimit(max)
        if (minInput is DecimalInput.Invalid) add(CustomSpecificationField.MIN)
        if (maxInput is DecimalInput.Invalid) add(CustomSpecificationField.MAX)
        if (minInput == DecimalInput.Empty && maxInput == DecimalInput.Empty) add(CustomSpecificationField.NO_LIMIT)
        val low = minInput.valueOrNull()
        val high = maxInput.valueOrNull()
        if (low != null && high != null && low > high) add(CustomSpecificationField.MIN_ABOVE_MAX)
    }

    /** The input to save, `null` while something is invalid. */
    fun toInput(takenNames: Collection<String> = emptyList()): CustomSpecificationInput? {
        if (invalidFields(takenNames).isNotEmpty()) return null
        return CustomSpecificationInput(
            name = name.trim(),
            unit = unit.trim(),
            min = parseLimit(min).valueOrNull(),
            max = parseLimit(max).valueOrNull(),
            taskId = taskId,
        )
    }

    companion object {
        /** The stored target value as the user would type it, with [decimalSeparator]. */
        fun of(specification: CustomSpecification, decimalSeparator: Char) = CustomSpecificationDraft(
            name = specification.name,
            unit = specification.unit,
            min = specification.min?.toInputText(decimalSeparator).orEmpty(),
            max = specification.max?.toInputText(decimalSeparator).orEmpty(),
            taskId = specification.taskId,
        )
    }
}

/** A limit or a measured value of an own target value, as typed: signed, up to [CustomLimits.VALUE]. */
fun parseCustomValue(text: String): DecimalInput =
    parseDecimal(text, CustomLimits.VALUE, CustomLimits.DECIMALS, signed = true)

private fun parseLimit(text: String) = parseCustomValue(text)

/** "2,550" → "2,55": a stored value as the user would type it. */
fun BigDecimal.toInputText(decimalSeparator: Char): String =
    stripTrailingZeros().toPlainString().replace('.', decimalSeparator)
