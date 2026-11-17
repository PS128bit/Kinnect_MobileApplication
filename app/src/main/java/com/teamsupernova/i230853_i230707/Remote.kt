package com.teamsupernova.i230853_i230707

import org.json.JSONObject

/*
  "Show what's saved, then refresh": gives the screen the last saved answer from SQLite straight away
  (works offline), then asks the server and gives the fresh answer too.
 */
object Remote {

    fun load(
        cacheKey: String,
        path: String,
        params: Map<String, Any?> = emptyMap(),
        tag: Any? = null,
        onData: (json: JSONObject, fresh: Boolean) -> Unit
    ) {
        LocalDb.cache(cacheKey)?.let { saved -> runCatching { JSONObject(saved) }.getOrNull()?.let { onData(it, false) } }
        Api.get(path, params, tag) { result ->
            val json = result.json
            if (result.ok && json != null) {
                LocalDb.putCache(cacheKey, json.toString())
                onData(json, true)
            }
        }
    }
}
