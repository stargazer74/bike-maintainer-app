package de.bikemaintainer.app.data.repository

import de.bikemaintainer.app.api.models.BrakeMeasurementRequest
import de.bikemaintainer.app.api.models.BrakeMeasurementResponse
import de.bikemaintainer.app.api.models.ChainMeasurementRequest
import de.bikemaintainer.app.api.models.ChainMeasurementResponse
import de.bikemaintainer.app.api.models.CustomMeasurementRequest
import de.bikemaintainer.app.api.models.CustomMeasurementResponse
import de.bikemaintainer.app.api.models.CustomSpecificationRequest
import de.bikemaintainer.app.api.models.CustomSpecificationResponse
import de.bikemaintainer.app.api.models.LatestMeasurementsResponse
import de.bikemaintainer.app.api.models.MaintenanceMeasurementsRequest
import de.bikemaintainer.app.api.models.MaintenanceMeasurementsResponse
import de.bikemaintainer.app.api.models.ShimCalculationInput
import de.bikemaintainer.app.api.models.ShimCalculationResult
import de.bikemaintainer.app.api.models.TireMeasurementRequest
import de.bikemaintainer.app.api.models.TireMeasurementResponse
import de.bikemaintainer.app.api.models.ValveClearanceMeasurementRequest
import de.bikemaintainer.app.api.models.ValveMeasurementRequest
import de.bikemaintainer.app.api.models.ValveMeasurementResponse
import de.bikemaintainer.app.api.models.VehicleSpecifications
import de.bikemaintainer.app.domain.BrakeMeasurement
import de.bikemaintainer.app.domain.ChainMeasurement
import de.bikemaintainer.app.domain.CustomMeasurement
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationInput
import de.bikemaintainer.app.domain.LatestMeasurements
import de.bikemaintainer.app.domain.Measured
import de.bikemaintainer.app.domain.MeasurementSource
import de.bikemaintainer.app.domain.MeasurementStatus
import de.bikemaintainer.app.domain.MeasurementTemplate
import de.bikemaintainer.app.domain.Measurements
import de.bikemaintainer.app.domain.ShimHint
import de.bikemaintainer.app.domain.ShimInput
import de.bikemaintainer.app.domain.ShimSuggestion
import de.bikemaintainer.app.domain.Specification
import de.bikemaintainer.app.domain.TireMeasurement
import de.bikemaintainer.app.domain.ValveAdjustment
import de.bikemaintainer.app.domain.ValveKind
import de.bikemaintainer.app.domain.ValveMeasurement
import de.bikemaintainer.app.api.models.MeasurementSource as ApiMeasurementSource
import de.bikemaintainer.app.api.models.MeasurementStatus as ApiMeasurementStatus
import de.bikemaintainer.app.api.models.ValveKind as ApiValveKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The domain enums use the same constant names as the API.

/**
 * The templates of a `worksheets` answer the app records with fixed fields, in the server's order. `CUSTOM` (own
 * target values, loaded separately) and templates of a newer server the app does not know are skipped.
 */
internal fun JsonArray.templateNames(): List<MeasurementTemplate> = mapNotNull { element ->
    val name = ((element as? JsonObject)?.get("template") as? JsonPrimitive)?.takeIf { it.isString }?.content
    MeasurementTemplate.entries.firstOrNull { it.name == name }
}

internal fun CustomSpecificationResponse.toDomain() = CustomSpecification(id, name, unit, min, max, taskId, archived)

internal fun CustomSpecificationInput.toRequest() = CustomSpecificationRequest(name, unit, min, max, taskId)

private fun CustomMeasurementResponse.toDomain() =
    CustomMeasurement(customSpecificationId, value, name, unit, min, max, archived, status.toDomain())

internal fun ApiMeasurementStatus.toDomain() = MeasurementStatus.valueOf(name)

internal fun ApiValveKind.toDomain() = ValveKind.valueOf(name)

internal fun ValveKind.toApi() = ApiValveKind.valueOf(name)

internal fun VehicleSpecifications.toDomain() = Specification(
    cylinders = cylinders,
    valvesPerCylinder = valvesPerCylinder,
    valveAdjustment = valveAdjustment?.let { ValveAdjustment.valueOf(it.name) },
    intakeClearanceMin = intakeClearanceMin,
    intakeClearanceMax = intakeClearanceMax,
    exhaustClearanceMin = exhaustClearanceMin,
    exhaustClearanceMax = exhaustClearanceMax,
    shimStep = shimStep,
    shimMin = shimMin,
    shimMax = shimMax,
    brakePadMinFront = brakePadMinFront,
    brakePadMinRear = brakePadMinRear,
    brakeDiscMinFront = brakeDiscMinFront,
    brakeDiscMinRear = brakeDiscMinRear,
    chainSlackMin = chainSlackMin,
    chainSlackMax = chainSlackMax,
    chainWearLinks = chainWearLinks,
    chainWearMaxLength = chainWearMaxLength,
    tirePressureFront = tirePressureFront,
    tirePressureRear = tirePressureRear,
    treadDepthMin = treadDepthMin,
)

private fun ValveMeasurementResponse.toDomain() =
    ValveMeasurement(cylinder, valve.toDomain(), index, measured, shimOld, shimNew, measuredStatus.toDomain())

private fun BrakeMeasurementResponse.toDomain() = BrakeMeasurement(
    padFront = Measured(padFront, padFrontStatus.toDomain()),
    padRear = Measured(padRear, padRearStatus.toDomain()),
    discFront = Measured(discFront, discFrontStatus.toDomain()),
    discRear = Measured(discRear, discRearStatus.toDomain()),
    discConditionFront = discConditionFront,
    discConditionRear = discConditionRear,
    fluidCondition = fluidCondition,
)

private fun ChainMeasurementResponse.toDomain() = ChainMeasurement(
    slack = Measured(slack, slackStatus.toDomain()),
    wearLength = Measured(wearLength, wearLengthStatus.toDomain()),
    wearLinks = wearLinks,
    sprocketCondition = sprocketCondition,
    rearSprocketCondition = rearSprocketCondition,
    cleaned = cleaned,
    lubricated = lubricated,
)

private fun TireMeasurementResponse.toDomain() = TireMeasurement(
    pressureFront = Measured(pressureFront, pressureFrontStatus.toDomain()),
    pressureRear = Measured(pressureRear, pressureRearStatus.toDomain()),
    treadFront = Measured(treadFront, treadFrontStatus.toDomain()),
    treadRear = Measured(treadRear, treadRearStatus.toDomain()),
    dotFront = dotFront,
    dotRear = dotRear,
    conditionFront = conditionFront,
    conditionRear = conditionRear,
)

internal fun MaintenanceMeasurementsResponse.toDomain() = Measurements(
    valves = valveClearance?.valves?.map { it.toDomain() },
    brakes = brakes?.toDomain(),
    chain = chain?.toDomain(),
    tires = tires?.toDomain(),
    custom = customMeasurements.orEmpty().map { it.toDomain() },
)

private fun ApiMeasurementSource.toDomain() = MeasurementSource(logId, performedAt, mileageAtPerformed)

internal fun LatestMeasurementsResponse.toDomain() = LatestMeasurements(
    measurements = measurements.toDomain(),
    sources = buildMap {
        sources.valveClearance?.let { put(MeasurementTemplate.VALVE_CLEARANCE, it.toDomain()) }
        sources.brakes?.let { put(MeasurementTemplate.BRAKES, it.toDomain()) }
        sources.chain?.let { put(MeasurementTemplate.CHAIN, it.toDomain()) }
        sources.tires?.let { put(MeasurementTemplate.TIRES, it.toDomain()) }
    },
    customSources = sources.customMeasurements.orEmpty().associate {
        it.customSpecificationId to MeasurementSource(it.logId, it.performedAt, it.mileageAtPerformed)
    },
)

/** Blank texts are left out (the spec requires at least one character). */
private fun String?.textOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

/**
 * The request lists every measured template; the statuses are the backend's and are not sent. Own target values are
 * always sent as a list, also an empty one: when a log is edited, values removed in the app are removed on the server.
 */
internal fun Measurements.toRequest() = MaintenanceMeasurementsRequest(
    valveClearance = valves?.let { list ->
        ValveClearanceMeasurementRequest(
            list.map { ValveMeasurementRequest(it.cylinder, it.kind.toApi(), it.index, it.measured, it.shimOld, it.shimNew) },
        )
    },
    brakes = brakes?.let {
        BrakeMeasurementRequest(
            padFront = it.padFront.value,
            padRear = it.padRear.value,
            discFront = it.discFront.value,
            discRear = it.discRear.value,
            discConditionFront = it.discConditionFront.textOrNull(),
            discConditionRear = it.discConditionRear.textOrNull(),
            fluidCondition = it.fluidCondition.textOrNull(),
        )
    },
    chain = chain?.let {
        ChainMeasurementRequest(
            slack = it.slack.value,
            wearLength = it.wearLength.value,
            wearLinks = it.wearLinks,
            sprocketCondition = it.sprocketCondition.textOrNull(),
            rearSprocketCondition = it.rearSprocketCondition.textOrNull(),
            cleaned = it.cleaned,
            lubricated = it.lubricated,
        )
    },
    tires = tires?.let {
        TireMeasurementRequest(
            pressureFront = it.pressureFront.value,
            pressureRear = it.pressureRear.value,
            treadFront = it.treadFront.value,
            treadRear = it.treadRear.value,
            dotFront = it.dotFront.textOrNull(),
            dotRear = it.dotRear.textOrNull(),
            conditionFront = it.conditionFront.textOrNull(),
            conditionRear = it.conditionRear.textOrNull(),
        )
    },
    customMeasurements = custom.map { CustomMeasurementRequest(it.specificationId, it.value) },
)

/** Back from a request kept in the queue, to edit it (app#70); statuses are unknown until the backend checks again. */
internal fun MaintenanceMeasurementsRequest.toDomain() = Measurements(
    valves = valveClearance?.valves?.map {
        ValveMeasurement(it.cylinder, it.valve.toDomain(), it.index, it.measured, it.shimOld, it.shimNew)
    },
    brakes = brakes?.let {
        BrakeMeasurement(
            padFront = Measured(it.padFront),
            padRear = Measured(it.padRear),
            discFront = Measured(it.discFront),
            discRear = Measured(it.discRear),
            discConditionFront = it.discConditionFront,
            discConditionRear = it.discConditionRear,
            fluidCondition = it.fluidCondition,
        )
    },
    chain = chain?.let {
        ChainMeasurement(
            slack = Measured(it.slack),
            wearLength = Measured(it.wearLength),
            wearLinks = it.wearLinks,
            sprocketCondition = it.sprocketCondition,
            rearSprocketCondition = it.rearSprocketCondition,
            cleaned = it.cleaned,
            lubricated = it.lubricated,
        )
    },
    tires = tires?.let {
        TireMeasurement(
            pressureFront = Measured(it.pressureFront),
            pressureRear = Measured(it.pressureRear),
            treadFront = Measured(it.treadFront),
            treadRear = Measured(it.treadRear),
            dotFront = it.dotFront,
            dotRear = it.dotRear,
            conditionFront = it.conditionFront,
            conditionRear = it.conditionRear,
        )
    },
    custom = customMeasurements.orEmpty().map { CustomMeasurement(it.customSpecificationId, it.`value`) },
)

internal fun ShimInput.toApi() = ShimCalculationInput(kind.toApi(), measured, shimOld)

internal fun ShimCalculationResult.toDomain() =
    ShimSuggestion(suggestedShim, resultingClearance, hint?.let { ShimHint.valueOf(it.name) })
