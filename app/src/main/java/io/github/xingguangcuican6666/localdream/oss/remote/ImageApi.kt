package io.github.xingguangcuican6666.localdream.oss.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import io.github.xingguangcuican6666.localdream.oss.utils.Http
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal class ImageApi(baseClient: okhttp3.OkHttpClient = Http.client) {
    private val client = baseClient.newBuilder()
        .followRedirects(false)
        .readTimeout(5, TimeUnit.MINUTES)
        .callTimeout(6, TimeUnit.MINUTES)
        .build()

    @Volatile private var cancelled = false

    @Volatile private var active: okhttp3.Call? = null

    fun cancel() {
        cancelled = true
        active?.cancel()
    }

    private fun fetch(request: Request, limit: Long): ByteArray {
        val call = client.newCall(request)
        active = call
        if (cancelled) throw IOException()
        return call.execute().use { response ->
            if (!response.isSuccessful) throw HttpFailure(response.code)
            val source = response.body?.source() ?: throw IOException()
            if (source.request(limit + 1)) throw IOException()
            source.readByteArray()
        }
    }

    class HttpFailure(val status: Int) : IOException()

    suspend fun models(base: String, key: String): List<String> = runInterruptible(Dispatchers.IO) {
        val endpoint = imageEndpoint(base)
        val url = endpoint.newBuilder().encodedPath(endpoint.encodedPath.removeSuffix("/images/generations") + "/models").build()
        val request = Request.Builder().url(url).apply {
            if (key.isNotBlank()) header("Authorization", "Bearer ${key.trim()}")
        }.build()
        val data = JSONObject(fetch(request, 4L shl 20).decodeToString()).getJSONArray("data")
        List(data.length()) { data.optJSONObject(it)?.optString("id").orEmpty() }
            .filter { it.isNotBlank() }.distinct().sortedByDescending { it.contains("image", ignoreCase = true) }
    }

    suspend fun generate(base: String, key: String, model: String, prompt: String, size: String, reference: File? = null): Bitmap = runInterruptible(Dispatchers.IO) {
        val endpoint = imageEndpoint(base, reference != null)
        val body = if (reference == null) {
            JSONObject().put("model", model).put("prompt", prompt).apply {
                if (size.isNotEmpty()) put("size", size)
            }.toString().toRequestBody("application/json".toMediaType())
        } else {
            val jpeg = reference.extension.equals("jpg", true)
            val mime = if (jpeg) "image/jpeg" else "image/png"
            MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", model)
                .addFormDataPart("prompt", prompt)
                .addFormDataPart("image", if (jpeg) "image.jpg" else "image.png", reference.asRequestBody(mime.toMediaType()))
                .apply { if (size.isNotEmpty()) addFormDataPart("size", size) }
                .build()
        }
        val request = Request.Builder().url(endpoint).apply {
            if (key.isNotEmpty()) header("Authorization", "Bearer $key")
        }.post(body).build()
        val result = JSONObject(fetch(request, 32L shl 20).decodeToString())
            .getJSONArray("data").getJSONObject(0)
        val bytes = if (!result.isNull("b64_json")) {
            Base64.decode(result.getString("b64_json").substringAfter("base64,"), Base64.DEFAULT)
        } else {
            val url = result.getString("url").toHttpUrl()
            require(url.isHttps || (!endpoint.isHttps && url.host == endpoint.host && url.port == endpoint.port))
            // Signed image URLs must never receive the provider's bearer token.
            fetch(Request.Builder().url(url).build(), 24L shl 20)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth.toLong() * bounds.outHeight !in 1L..16777216L) throw IOException()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException()
    }
}

internal fun imageEndpoint(base: String, editing: Boolean = false): okhttp3.HttpUrl {
    val url = base.trim().toHttpUrl()
    require(url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
    val prefix = url.encodedPath.trimEnd('/').removeSuffix("/images/generations").removeSuffix("/images/edits").ifEmpty { "/v1" }
    val operation = if (editing) "edits" else "generations"
    return url.newBuilder().encodedPath("$prefix/images/$operation").build()
}
