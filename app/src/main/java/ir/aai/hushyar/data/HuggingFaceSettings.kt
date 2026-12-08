package ir.aai.hushyar.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Dataset URL + optional read token. The token is AES-GCM encrypted with Android Keystore and never backed up. */
class HuggingFaceSettings(context: Context) {
    private val prefs = context.getSharedPreferences("hushyar.huggingface.v1", Context.MODE_PRIVATE)

    fun datasetUrl(): String = prefs.getString(KEY_URL, ir.aai.hushyar.domain.HuggingFaceRag.DEFAULT_DATASET).orEmpty()
    fun hasToken(): Boolean = !prefs.getString(KEY_TOKEN, null).isNullOrBlank()
    fun isConfigured(): Boolean = prefs.getBoolean(KEY_CONFIGURED, false)
    fun shouldAutoSync(): Boolean = isConfigured() && (hasToken() || datasetUrl() != ir.aai.hushyar.domain.HuggingFaceRag.DEFAULT_DATASET)
    fun readToken(): String = prefs.getString(KEY_TOKEN, null)?.let(::decrypt).orEmpty()

    fun save(datasetUrl: String, token: String?) {
        require(datasetUrl.isNotBlank()) { "آدرس دیتاست را وارد کن" }
        val editor = prefs.edit().putString(KEY_URL, datasetUrl.trim()).putBoolean(KEY_CONFIGURED, true)
        if (!token.isNullOrBlank()) editor.putString(KEY_TOKEN, encrypt(token.trim()))
        check(editor.commit()) { "تنظیمات Hugging Face روی دستگاه ذخیره نشد" }
    }

    fun clearToken() {
        check(prefs.edit().remove(KEY_TOKEN).commit()) { "توکن ذخیره‌شده پاک نشد" }
    }

    /** Restore only non-secret connection settings. A token is kept only for the same dataset URL. */
    fun restoreConfig(datasetUrl: String, configured: Boolean) {
        val clean = datasetUrl.trim()
        require(clean.isNotBlank() && clean.length <= 2000 && clean.none { it.code < 32 }) {
            "آدرس دیتاست معتبر نیست"
        }
        val editor = prefs.edit().putString(KEY_URL, clean).putBoolean(KEY_CONFIGURED, configured)
        if (clean != datasetUrl()) editor.remove(KEY_TOKEN)
        check(editor.commit()) { "تنظیمات Hugging Face بازیابی نشد" }
    }

    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "کلید امن Hugging Face یافت نشد؛ توکن را دوباره وارد کن" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun encrypt(value: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(true)) }
        return Base64.encodeToString(c.iv + c.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        require(bytes.size > 28) { "دادهٔ توکن ناقص است" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return String(c.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }

    companion object {
        private const val ALIAS = "hushyar_huggingface_read_token_v1"
        private const val KEY_URL = "dataset_url"
        private const val KEY_TOKEN = "sealed_read_token"
        private const val KEY_CONFIGURED = "configured"
    }
}
