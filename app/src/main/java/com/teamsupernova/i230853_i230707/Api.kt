package com.teamsupernova.i230853_i230707

import android.content.Context
import android.util.Log
import com.android.volley.DefaultRetryPolicy
import com.android.volley.NetworkResponse
import com.android.volley.ParseError
import com.android.volley.Request
import com.android.volley.RequestQueue
import com.android.volley.Response
import com.android.volley.VolleyError
import com.android.volley.toolbox.HttpHeaderParser
import com.android.volley.toolbox.Volley
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/*
  Talks to our PHP web services with Volley. Every request carries the session token (X-Auth-Token header).
  Answers come back on the main thread as an Api.Result; the *Sync versions wait for the answer and are
  only used by the background sync.
 */
object Api {

    private const val TIMEOUT_MS = 15_000
    private const val UPLOAD_TIMEOUT_MS = 60_000

    /*
      ok → json is the server's reply. Otherwise status is the HTTP code (0 = no connection)
      and error is the server's error code, e.g. "username_taken".
     */
    class Result(val status: Int, val json: JSONObject?, val error: String?, val detail: String? = null) {
        val ok: Boolean get() = error == null && json != null

        // Couldn't reach the server (or it crashed): worth trying again later
        val isNetworkError: Boolean get() = status == 0 || status >= 500

        companion object {
            fun parse(status: Int, text: String): Result = try {
                val json = JSONObject(text)
                if (json.optBoolean("ok")) Result(status, json, null)
                else Result(status, json, json.optString("error", "server_error"))
            } catch (e: Exception) {
                Result(status, null, if (status >= 500) "server_error" else "bad_response")
            }

            fun from(error: VolleyError, url: String): Result {
                val response = error.networkResponse
                if (response == null) {
                    // No answer at all: no connection, wrong server address, firewall, or HTTP blocked
                    val detail = error.javaClass.simpleName + ": " + (error.cause?.message ?: error.message ?: "")
                    Log.w("KinnectApi", "No answer from $url ($detail)", error)
                    return Result(0, null, "network", detail)
                }
                return parse(response.statusCode, String(response.data ?: ByteArray(0), Charsets.UTF_8))
            }
        }
    }

    // A file sent with multipart/form-data, e.g. FilePart("images[]", photoFile, "image/jpeg")
    class FilePart(val field: String, val file: File, val mime: String = mimeOf(file))

    private lateinit var queue: RequestQueue

    fun init(context: Context) {
        queue = Volley.newRequestQueue(context.applicationContext)
    }

    // Message for a request that got no answer: no internet, or the phone can't reach the server
    fun connectionError(context: Context, result: Result): String =
        if (Net.isOnline) context.getString(R.string.error_server_unreachable, baseUrl, result.detail ?: "")
        else context.getString(R.string.error_no_internet)

    // From local.properties (api.baseUrl), always ending in "/"
    val baseUrl: String
        get() = BuildConfig.API_BASE_URL.let { if (it.endsWith("/")) it else "$it/" }

    // "uploads/posts/x.jpg" → full address. Files on the phone (not uploaded yet) and full URLs stay as they are.
    fun mediaUrl(path: String?): String? = when {
        path.isNullOrEmpty() -> null
        path.startsWith("http") || path.startsWith("/") || path.startsWith("file:") || path.startsWith("content:") -> path
        else -> baseUrl + path
    }

    // ---------------------------------------------------------------- calls (answer on the main thread)

    fun get(path: String, params: Map<String, Any?> = emptyMap(), tag: Any? = null, onDone: (Result) -> Unit) {
        add(ApiRequest(Request.Method.GET, url(path, params), null, null, TIMEOUT_MS, onDone), tag)
    }

    fun post(path: String, body: JSONObject = JSONObject(), tag: Any? = null, onDone: (Result) -> Unit = {}) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        add(ApiRequest(Request.Method.POST, url(path), bytes, "application/json; charset=utf-8", TIMEOUT_MS, onDone), tag)
    }

    // multipart/form-data: text fields + files (photos, videos, documents)
    fun upload(path: String, fields: Map<String, String>, files: List<FilePart>, tag: Any? = null, onDone: (Result) -> Unit) {
        val boundary = "kinnect-" + UUID.randomUUID()
        val body = multipartBody(boundary, fields, files)
        add(ApiRequest(Request.Method.POST, url(path), body, "multipart/form-data; boundary=$boundary", UPLOAD_TIMEOUT_MS, onDone), tag)
    }

    // Stops the answers of requests made with this tag (e.g. a screen that is closing)
    fun cancel(tag: Any) {
        if (::queue.isInitialized) queue.cancelAll(tag)
    }

    // ---------------------------------------------------------------- waiting versions (background threads only)

    fun getSync(path: String, params: Map<String, Any?> = emptyMap()): Result = await { done -> get(path, params, null, done) }

    fun postSync(path: String, body: JSONObject): Result = await { done -> post(path, body, null, done) }

    fun uploadSync(path: String, fields: Map<String, String>, files: List<FilePart>): Result =
        await { done -> upload(path, fields, files, null, done) }

    private fun await(start: ((Result) -> Unit) -> Unit): Result {
        val latch = CountDownLatch(1)
        var answer: Result? = null
        start { result ->
            answer = result
            latch.countDown()
        }
        val finished = latch.await(UPLOAD_TIMEOUT_MS + 5_000L, TimeUnit.MILLISECONDS)
        return if (finished) answer ?: Result(0, null, "network") else Result(0, null, "network")
    }

    // ---------------------------------------------------------------- helpers

    private fun add(request: ApiRequest, tag: Any?) {
        if (tag != null) request.setTag(tag)
        queue.add(request)
    }

    private fun url(path: String, params: Map<String, Any?> = emptyMap()): String {
        val query = params.filterValues { it != null }.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value.toString(), "UTF-8")
        }
        return baseUrl + path + if (query.isEmpty()) "" else "?$query"
    }

    private fun multipartBody(boundary: String, fields: Map<String, String>, files: List<FilePart>): ByteArray {
        val out = ByteArrayOutputStream()
        fun write(text: String) = out.write(text.toByteArray(Charsets.UTF_8))
        for ((name, value) in fields) {
            write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
        }
        for (part in files) {
            write("--$boundary\r\nContent-Disposition: form-data; name=\"${part.field}\"; filename=\"${part.file.name}\"\r\n")
            write("Content-Type: ${part.mime}\r\n\r\n")
            part.file.inputStream().use { it.copyTo(out) }
            write("\r\n")
        }
        write("--$boundary--\r\n")
        return out.toByteArray()
    }

    fun mimeOf(file: File): String = when (file.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "3gp" -> "video/3gpp"
        "webm" -> "video/webm"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }

    /*
      One Volley request whose answer (or error) is turned into a Result.
      No automatic retries: the sync decides when to try again.
     */
    private class ApiRequest(
        method: Int,
        url: String,
        private val body: ByteArray?,
        private val contentType: String?,
        timeoutMs: Int,
        private val onDone: (Result) -> Unit
    ) : Request<Result>(method, url, Response.ErrorListener { error -> onDone(Result.from(error, url)) }) {

        init {
            setShouldCache(false)
            setRetryPolicy(DefaultRetryPolicy(timeoutMs, 0, 1f))
        }

        override fun getHeaders(): MutableMap<String, String> {
            val headers = HashMap<String, String>()
            headers["Accept"] = "application/json"
            Account.token?.let { headers["X-Auth-Token"] = it }
            return headers
        }

        override fun getBodyContentType(): String = contentType ?: super.getBodyContentType()

        override fun getBody(): ByteArray? = body ?: super.getBody()

        override fun parseNetworkResponse(response: NetworkResponse): Response<Result> = try {
            val text = String(response.data ?: ByteArray(0), Charsets.UTF_8)
            Response.success(Result.parse(response.statusCode, text), HttpHeaderParser.parseCacheHeaders(response))
        } catch (e: Exception) {
            Response.error(ParseError(e))
        }

        override fun deliverResponse(response: Result) = onDone(response)
    }
}
