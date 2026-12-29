package io.github.xingguangcuican6666.localdream.oss.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import io.github.xingguangcuican6666.localdream.oss.utils.Http
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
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

    suspend fun generate(base: String, key: String, model: String, prompt: String, size: String): Bitmap = runInterruptible(Dispatchers.IO) {
        val endpoint = imageEndpoint(base)
        val payload = JSONObject().put("model", model).put("prompt", prompt).apply {
            if (size.isNotEmpty()) put("size", size)
        }
        val request = Request.Builder().url(endpoint).apply {
            if (key.isNotEmpty()) header("Authorization", "Bearer $key")
        }.post(payload.toString().toRequestBody("application/json".toMediaType())).build()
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

internal fun imageEndpoint(base: String): okhttp3.HttpUrl {
    val url = base.trim().toHttpUrl()
    require(url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
    val path = url.encodedPath.trimEnd('/')
    return url.newBuilder().encodedPath(
        when {
            path.endsWith("/images/generations") -> path
            path.isEmpty() -> "/v1/images/generations"
            else -> "$path/images/generations"
        },
    ).build()
}
