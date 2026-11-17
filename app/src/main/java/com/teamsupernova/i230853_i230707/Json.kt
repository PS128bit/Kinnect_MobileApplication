package com.teamsupernova.i230853_i230707

import org.json.JSONArray
import org.json.JSONObject

/*
  Small helpers for the server's JSON: org.json turns a JSON null into the text "null", so these return real nulls.
 */
fun JSONObject.stringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

fun JSONObject.intOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else optInt(key)

fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { if (isNull(it)) null else optString(it) }
}

fun List<String>.toJsonArray(): JSONArray = JSONArray().also { array -> forEach { array.put(it) } }
