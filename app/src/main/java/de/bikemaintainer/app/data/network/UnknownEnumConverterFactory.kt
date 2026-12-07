package de.bikemaintainer.app.data.network

import de.bikemaintainer.app.api.models.Currency
import de.bikemaintainer.app.api.models.Language
import de.bikemaintainer.app.api.models.MaintenanceLogResponse
import de.bikemaintainer.app.api.models.MaterialUnit
import de.bikemaintainer.app.api.models.MeasurementStatus
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.descriptors.getContextualDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import okhttp3.ResponseBody
import retrofit2.Converter
import retrofit2.Retrofit

/**
 * A newer server may send enum values this app does not know yet, and the generated client fails the whole response
 * on them (app#149). For maintenance logs – single or as the log book – this factory replaces unknown values of the
 * enums below before decoding, so the log book stays readable. The replacements are only safe because the app neither
 * shows currency and material units nor sends them back from a decoded log: changing a log passes the server's own
 * JSON through ([RawLogsApi]). Other enums (e.g. the valve kind, which the app shows) are left alone on purpose.
 * Registered before the kotlinx converter; every other type passes through to it.
 */
class UnknownEnumConverterFactory(private val json: Json) : Converter.Factory() {
    override fun responseBodyConverter(
        type: Type,
        annotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<ResponseBody, *>? {
        if (!isLogs(type)) return null
        val serializer = json.serializersModule.serializer(type)
        return Converter<ResponseBody, Any?> { body ->
            body.use {
                val element = json.parseToJsonElement(it.string())
                json.decodeFromJsonElement(serializer, withKnownEnums(element, serializer.descriptor, json.serializersModule))
            }
        }
    }

    private fun isLogs(type: Type): Boolean = type == MaintenanceLogResponse::class.java ||
        (type is ParameterizedType && type.rawType == List::class.java &&
            type.actualTypeArguments.singleOrNull() == MaintenanceLogResponse::class.java)
}

/**
 * What an unknown value of each handled enum becomes, by the enum's serial name. Only enums the app neither shows
 * nor sends back from a decoded answer (the status: UNKNOWN is the honest one); role and access status are not here.
 */
private val FALLBACKS: Map<String, String> = mapOf(
    Currency.serializer().descriptor.serialName to Currency.EUR.value,
    Language.serializer().descriptor.serialName to Language.DE.value,
    MaterialUnit.serializer().descriptor.serialName to MaterialUnit.PIECE.value,
    MeasurementStatus.serializer().descriptor.serialName to MeasurementStatus.UNKNOWN.value,
)

/** [element] with every unknown value of a handled enum replaced, walking it along [descriptor]. */
@OptIn(ExperimentalSerializationApi::class)
internal fun withKnownEnums(element: JsonElement, descriptor: SerialDescriptor, module: SerializersModule): JsonElement {
    val actual = resolved(descriptor, module)
    return when {
        actual.kind == SerialKind.ENUM && element is JsonPrimitive && element.isString -> {
            val fallback = FALLBACKS[actual.serialName]
            val known = (0 until actual.elementsCount).any { actual.getElementName(it) == element.content }
            if (fallback != null && !known) JsonPrimitive(fallback) else element
        }
        actual.kind == StructureKind.LIST && element is JsonArray ->
            JsonArray(element.map { withKnownEnums(it, actual.getElementDescriptor(0), module) })
        actual.kind == StructureKind.CLASS && element is JsonObject -> JsonObject(
            element.mapValues { (name, value) ->
                val index = actual.getElementIndex(name)
                if (index < 0) value else withKnownEnums(value, actual.getElementDescriptor(index), module)
            },
        )
        else -> element
    }
}

/** The descriptor behind a `@Contextual` property (the generated models mark enum references so). */
@OptIn(ExperimentalSerializationApi::class)
private fun resolved(descriptor: SerialDescriptor, module: SerializersModule): SerialDescriptor {
    if (descriptor.kind != SerialKind.CONTEXTUAL) return descriptor
    module.getContextualDescriptor(descriptor)?.let { return it }
    val kClass = descriptor.capturedKClass ?: return descriptor
    return runCatching { module.serializer(kClass.java).descriptor }.getOrDefault(descriptor)
}
