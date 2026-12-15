package com.openvibes.deskgeist

import org.json.JSONArray
import org.json.JSONObject

/** org.json answers "null" for a JSON null in optString; these helpers answer the fallback instead. */
fun JSONObject.str(key: String, fallback: String = ""): String = if (isNull(key)) fallback else optString(key, fallback)
fun JSONObject.strOrNull(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
fun JSONObject.long(key: String, fallback: Long = 0L): Long = if (isNull(key)) fallback else optLong(key, fallback)
fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else optLong(key)
fun JSONObject.int(key: String, fallback: Int = 0): Int = if (isNull(key)) fallback else optInt(key, fallback)
fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else optInt(key)
fun JSONObject.double(key: String): Double? = if (isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }
fun JSONObject.bool(key: String, fallback: Boolean = false): Boolean = if (isNull(key)) fallback else optBoolean(key, fallback)
fun JSONObject.obj(key: String): JSONObject? = optJSONObject(key)
fun JSONObject.list(key: String): List<JSONObject> = optJSONArray(key)?.objects().orEmpty()
fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()

fun JSONArray.objects(): List<JSONObject> = List(length()) { optJSONObject(it) }.filterNotNull()

fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { unwrap(opt(it)) }

private fun unwrap(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> v.toMap()
    is JSONArray -> List(v.length()) { unwrap(v.opt(it)) }
    is java.math.BigDecimal -> v.toDouble()
    else -> v
}

fun Map<String, Any?>.toJson(): JSONObject = JSONObject().also { o ->
    for ((k, v) in this) o.put(k, wrap(v))
}

private fun wrap(v: Any?): Any? = when (v) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put(k.toString(), wrap(x)) } }
    is Iterable<*> -> JSONArray().also { a -> v.forEach { a.put(wrap(it)) } }
    else -> v
}
