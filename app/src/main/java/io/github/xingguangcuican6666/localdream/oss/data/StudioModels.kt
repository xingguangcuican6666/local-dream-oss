package io.github.xingguangcuican6666.localdream.oss.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class ExternalModel(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "",
    val base: String = "https://api.openai.com/v1",
    val model: String = "",
    val key: String = "",
    val rememberKey: Boolean = false,
    val needsKey: Boolean = false,
) {
    val title get() = label.ifBlank { model }
}

internal class StudioModels(context: Context) {
    private val preferences = context.getSharedPreferences("studio_models", Context.MODE_PRIVATE)
    var selected: String
        get() = preferences.getString("selected", "").orEmpty()
        set(value) {
            preferences.edit().putString("selected", value).apply()
        }

    suspend fun read(): List<ExternalModel> = withContext(Dispatchers.IO) {
        val array = JSONArray(preferences.getString("models", "[]"))
        List(array.length()) { index ->
            val json = array.getJSONObject(index)
            val entry = ExternalModel(
                id = json.getString("id"),
                label = json.getString("label"),
                base = json.getString("base"),
                model = json.getString("model"),
                rememberKey = json.has("secret"),
                needsKey = json.optBoolean("needsKey"),
            )
            if (!entry.rememberKey) {
                entry
            } else {
                val key = runCatching { decrypt(entry, json.getString("secret")) }.getOrDefault("")
                entry.copy(key = key, needsKey = key.isEmpty())
            }
        }
    }

    suspend fun write(models: List<ExternalModel>) = withContext(Dispatchers.IO) {
        val array = JSONArray()
        for (entry in models) {
            val json = JSONObject().put("id", entry.id).put("label", entry.label)
                .put("base", entry.base).put("model", entry.model)
                .put("needsKey", entry.key.isNotEmpty() || entry.needsKey)
            if (entry.rememberKey && entry.key.isNotEmpty()) json.put("secret", encrypt(entry))
            array.put(json)
        }
        check(preferences.edit().putString("models", array.toString()).commit())
    }

    private fun secretKey(): SecretKey {
        val alias = "studio-model-credentials"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(entry: ExternalModel): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD((entry.id + entry.base).toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(entry.key.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(entry: ExternalModel, value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD((entry.id + entry.base).toByteArray())
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
}
