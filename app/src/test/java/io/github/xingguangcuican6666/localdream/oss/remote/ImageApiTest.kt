package io.github.xingguangcuican6666.localdream.oss.remote

import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageApiTest {
    @Test
    fun acceptsRootVersionAndFullEndpoint() {
        for (path in listOf("", "/", "/v1/", "/v1/images/generations/")) {
            assertEquals("/v1/images/generations", imageEndpoint("https://example.com$path").encodedPath)
        }
    }

    @Test
    fun preservesProxyPrefixPortAndQuery() {
        assertEquals(
            "http://localhost:8000/proxy/v1/images/generations?x=1",
            imageEndpoint("http://localhost:8000/proxy/v1?x=1").toString(),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmbeddedCredentials() {
        imageEndpoint("https://user:pwd@example.com")
    }

    @Test
    fun sendsPromptAndKeepsTokenOffImageDownload() = runBlocking {
        val requests = mutableListOf<okhttp3.Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (requests.size == 1) 200 else 404).message("test")
                .body("""{"data":[{"url":"https://cdn.example.com/image"}]}""".toResponseBody())
                .build()
        }.build()
        val failure = runCatching {
            ImageApi(client).generate("https://example.com", "token", "model", "雨夜", "")
        }.exceptionOrNull()
        assertEquals(404, (failure as ImageApi.HttpFailure).status)
        assertEquals("Bearer token", requests.first().header("Authorization"))
        val body = Buffer().also { requests.first().body!!.writeTo(it) }
        val json = JSONObject(body.readUtf8())
        assertEquals("雨夜", json.getString("prompt"))
        assertEquals("model", json.getString("model"))
        assertEquals(false, json.has("size"))
        assertEquals(null, requests.last().header("Authorization"))
    }

    @Test
    fun sendsReferenceAsMultipartEdit() = runBlocking {
        val file = File.createTempFile("reference", ".png")
        try {
            file.writeText("reference pixels")
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                assertEquals("/proxy/v1/images/edits", request.url.encodedPath)
                val form = request.body as okhttp3.MultipartBody
                val parts = form.parts.associate { part ->
                    part.headers!!["Content-Disposition"] to Buffer().also { part.body.writeTo(it) }.readUtf8()
                }
                assertEquals("reference pixels", parts["form-data; name=\"image\"; filename=\"image.png\""])
                assertEquals("make it blue", parts["form-data; name=\"prompt\""])
                assertEquals("1024x1024", parts["form-data; name=\"size\""])
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(422).message("test").body("".toResponseBody()).build()
            }.build()
            val failure = runCatching {
                ImageApi(client).generate("https://example.com/proxy/v1/images/generations", "", "model", "make it blue", "1024x1024", file)
            }.exceptionOrNull()
            assertEquals(422, (failure as ImageApi.HttpFailure).status)
        } finally {
            file.delete()
        }
    }

    @Test
    fun listsProviderModelsWithoutDroppingCustomNames() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/proxy/v1/models", request.url.encodedPath)
            assertEquals("Bearer key", request.header("Authorization"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("""{"data":[{"id":"custom"},{"id":"gpt-image-1"},{"id":"custom"},{}]}""".toResponseBody())
                .build()
        }.build()
        assertEquals(listOf("gpt-image-1", "custom"), ImageApi(client).models("https://example.com/proxy/v1/images/edits", "key"))
    }
}
