package io.github.xingguangcuican6666.localdream.oss.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class StudioTurn(
    val result: HistoryItem,
    val source: File?,
    val profileId: String? = null,
    val apiSize: String? = null,
    val remote: Boolean? = null,
    val aspect: String? = null,
)

internal data class StudioChat(val id: String, val turns: List<StudioTurn>, val name: String? = null) {
    val title get() = name ?: turns.first().result.params.prompt
}

// Store links to history, never duplicate generated bitmaps or prompts.
internal class StudioChats(private val context: Context) {
    private val prefs = context.getSharedPreferences("studio_chats", Context.MODE_PRIVATE)
    private val uploads = File(context.filesDir, "studio_uploads")
    var current: String
        get() = prefs.getString("current", null) ?: UUID.randomUUID().toString()
        set(value) {
            prefs.edit().putString("current", value).apply()
        }

    fun append(chat: String, turn: StudioTurn) {
        val turns = JSONArray(prefs.getString("chat:$chat", "[]"))
        val link = JSONObject()
            .put("id", turn.result.id)
            .put("source", turn.source?.relativeTo(context.filesDir)?.path)
            .put("profile", turn.profileId)
            .put("size", turn.apiSize)
            .put("remote", turn.remote)
            .put("aspect", turn.aspect)
        turns.put(link)
        prefs.edit().putString("chat:$chat", turns.toString()).apply()
    }

    fun rename(id: String, name: String) {
        prefs.edit().putString("name:$id", name).apply()
    }

    fun fork(chat: String, through: Long, name: String): String {
        val old = JSONArray(prefs.getString("chat:$chat", "[]"))
        val end = (0 until old.length()).first { old.getJSONObject(it).getLong("id") == through }
        val copy = JSONArray()
        for (i in 0..end) copy.put(old.getJSONObject(i))
        val id = UUID.randomUUID().toString()
        prefs.edit().putString("chat:$id", copy.toString()).putString("name:$id", name).apply()
        return id
    }

    suspend fun read(): List<StudioChat> = withContext(Dispatchers.IO) {
        val entries = prefs.all.filterKeys { it.startsWith("chat:") }.mapValues { (_, value) ->
            val array = JSONArray(value.toString())
            List(array.length()) { array.getJSONObject(it) }
        }
        val ids = entries.values.flatten().map { it.getLong("id") }
        if (ids.isEmpty()) return@withContext emptyList()
        val results = HistoryManager(context).getItems(ids).associateBy { it.id }
        entries.mapNotNull { (key, links) ->
            val turns = links.mapNotNull { link ->
                val item = results[link.getLong("id")] ?: return@mapNotNull null
                val source = File(context.filesDir, link.optString("source")).takeIf { it.isFile }
                StudioTurn(
                    item,
                    source,
                    profileId = link.optString("profile").ifBlank { null },
                    apiSize = if (link.has("size")) link.getString("size") else null,
                    remote = if (link.has("remote")) link.getBoolean("remote") else null,
                    aspect = link.optString("aspect").ifBlank { null },
                )
            }
            val id = key.removePrefix("chat:")
            if (turns.isEmpty()) null else StudioChat(id, turns, prefs.getString("name:$id", null))
        }.sortedByDescending { it.turns.last().result.timestamp }
    }

    suspend fun importImage(uri: Uri): File = withContext(Dispatchers.IO) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 2048) {
                decoder.setTargetSize(
                    (info.size.width * 2048L / longest).toInt().coerceAtLeast(1),
                    (info.size.height * 2048L / longest).toInt().coerceAtLeast(1),
                )
            }
        }
        uploads.mkdirs()
        val file = File(uploads, "${UUID.randomUUID()}.png")
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            file
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            bitmap.recycle()
        }
    }

    fun remove(chat: String) {
        val links = JSONArray(prefs.getString("chat:$chat", "[]"))
        // A branch can still use the original uploads. Only the last owner removes a file.
        val retained = mutableSetOf<String>()
        for ((key, value) in prefs.all) {
            if (!key.startsWith("chat:") || key == "chat:$chat") continue
            val other = JSONArray(value.toString())
            for (index in 0 until other.length()) retained += other.getJSONObject(index).optString("source")
        }
        prefs.edit().remove("chat:$chat").remove("name:$chat").apply()
        for (i in 0 until links.length()) {
            val path = links.getJSONObject(i).optString("source")
            val file = File(context.filesDir, path)
            if (file.parentFile == uploads && path !in retained) file.delete()
        }
    }
}
