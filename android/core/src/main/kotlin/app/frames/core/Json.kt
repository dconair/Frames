package app.frames.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// Addons liefern Felder mal als Text, mal als Zahl, mal als Liste, mal gar nicht.
// Diese Helfer lesen tolerant, damit ein schiefes Feld nicht den ganzen Titel kostet.

val FramesJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

fun parseJson(text: String): JsonElement = try {
    FramesJson.parseToJsonElement(text)
} catch (error: Exception) {
    throw FramesError.Decoding("Kein gültiges JSON")
}

fun parseObject(text: String): JsonObject =
    parseJson(text) as? JsonObject ?: throw FramesError.Decoding("Antwort ist kein Objekt")

val JsonElement?.asObject: JsonObject? get() = this as? JsonObject
val JsonElement?.asArray: JsonArray? get() = this as? JsonArray

private val JsonElement?.primitive: JsonPrimitive? get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }

/** Text eines einzelnen Werts. Zahlen werden zu Text, leere Texte und Wahrheitswerte gelten als nicht vorhanden. */
val JsonElement?.asText: String?
    get() {
        val value = primitive ?: return null
        if (value.isString) return value.content.ifEmpty { null }
        if (value.booleanOrNull != null) return null
        value.content.toLongOrNull()?.let { return it.toString() }
        val number = value.content.toDoubleOrNull() ?: return null
        return if (number % 1.0 == 0.0 && number in -9e15..9e15) number.toLong().toString() else number.toString()
    }

fun JsonObject.string(key: String): String? = this[key].asText

fun JsonObject.int(key: String): Int? {
    val value = this[key].primitive ?: return null
    if (!value.isString && value.booleanOrNull != null) return null
    return value.content.toIntOrNull() ?: if (value.isString) null else value.content.toDoubleOrNull()?.toInt()
}

fun JsonObject.double(key: String): Double? {
    val value = this[key].primitive ?: return null
    if (!value.isString && value.booleanOrNull != null) return null
    return value.content.toDoubleOrNull()
}

fun JsonObject.long(key: String): Long? = this[key].primitive?.content?.toLongOrNull() ?: double(key)?.toLong()

fun JsonObject.bool(key: String): Boolean? {
    val value = this[key].primitive ?: return null
    return if (value.isString) null else value.booleanOrNull
}

fun JsonObject.obj(key: String): JsonObject? = this[key].asObject

/** Liest eine Liste von Texten, auch wenn nur ein einzelner Text geliefert wird. */
fun JsonObject.strings(key: String): List<String> = when (val value = this[key]) {
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    is JsonPrimitive -> if (value.isString && value.content.isNotEmpty()) listOf(value.content) else emptyList()
    else -> emptyList()
}

/** Liest eine Liste. Einträge, die sich nicht lesen lassen, fallen einzeln weg. */
fun <T : Any> JsonObject.list(key: String, read: (JsonElement) -> T?): List<T> =
    this[key].asArray.orEmpty().mapNotNull { runCatching { read(it) }.getOrNull() }

fun <T : Any> JsonObject.objects(key: String, read: (JsonObject) -> T?): List<T> =
    list(key) { element -> element.asObject?.let(read) }

/** Texte aus einem Objekt mit lauter Texten, etwa Kopfzeilen. Passt ein Wert nicht, gilt das Ganze als leer. */
fun JsonObject.stringMap(key: String): Map<String, String> {
    val source = obj(key) ?: return emptyMap()
    val result = LinkedHashMap<String, String>()
    for ((name, value) in source) {
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return emptyMap()
        result[name] = text
    }
    return result
}

fun JsonObject.date(key: String): Instant? = string(key)?.let(StremioDate::parse)

object StremioDate {
    private val output = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun parse(text: String): Instant? = runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()

    fun format(instant: Instant): String = output.format(instant)
}

/** Kürzt nur für Vergleiche und Anzeige: leere Texte gelten als nicht vorhanden. */
internal val String.nilIfBlank: String? get() = trim().ifEmpty { null }
