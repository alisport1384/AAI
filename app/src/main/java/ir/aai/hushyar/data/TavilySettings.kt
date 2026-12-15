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

/**
 * Tavily API token — same pattern as the Hugging Face read token: AES-GCM encrypted with an
 * Android Keystore key, stored in private prefs, and never included in any backup file.
 * The token only ever leaves the phone as a Bearer header to the Tavily API.
 */
class TavilySettings(context: Context) {
    private val prefs = context.getSharedPreferences("hushyar.tavily.v1", Context.MODE_PRIVATE)

    fun hasToken(): Boolean = !prefs.getString(KEY_TOKEN, null).isNullOrBlank()

    fun readToken(): String = prefs.getString(KEY_TOKEN, null)?.let(::decrypt).orEmpty()

    fun save(token: String) {
        val clean = token.trim()
        require(clean.isNotBlank() && clean.length <= 400 && clean.none { it.code < 32 }) {
            "توکن Tavily معتبر نیست"
        }
        check(prefs.edit().putString(KEY_TOKEN, encrypt(clean)).commit()) {
            "توکن Tavily روی دستگاه ذخیره نشد"
        }
    }

    fun clear() {
        check(prefs.edit().remove(KEY_TOKEN).commit()) { "پاک‌کردن توکن Tavily ناموفق بود" }
    }

    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "کلید امن Tavily یافت نشد؛ توکن را دوباره وارد کن" }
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
        private const val ALIAS = "hushyar_tavily_api_token_v1"
        private const val KEY_TOKEN = "sealed_token"
    }
}
