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

internal data class StudioTurn(val result: HistoryItem, val source: File?)
internal data class StudioChat(val id: String, val turns: List<StudioTurn>)

// Store links to history, never duplicate generated bitmaps or prompts.
internal class StudioChats(private val context: Context) {
    private val prefs = context.getSharedPreferences("studio_chats", Context.MODE_PRIVATE)
    private val uploads = File(context.filesDir, "studio_uploads")
    var current: String
        get() = prefs.getString("current", null) ?: UUID.randomUUID().toString()
        set(value) {
            prefs.edit().putString("current", value).apply()
        }

    fun append(chat: String, result: HistoryItem, source: File?) {
        val turns = JSONArray(prefs.getString("chat:$chat", "[]"))
        turns.put(JSONObject().put("id", result.id).put("source", source?.relativeTo(context.filesDir)?.path))
        prefs.edit().putString("chat:$chat", turns.toString()).apply()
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
                StudioTurn(item, source)
            }
            if (turns.isEmpty()) null else StudioChat(key.removePrefix("chat:"), turns)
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
        for (i in 0 until links.length()) {
            val file = File(context.filesDir, links.getJSONObject(i).optString("source"))
            if (file.parentFile == uploads) file.delete()
        }
        prefs.edit().remove("chat:$chat").apply()
    }
}
