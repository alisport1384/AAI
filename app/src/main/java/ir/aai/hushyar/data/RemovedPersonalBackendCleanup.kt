package ir.aai.hushyar.data

import android.content.Context
import java.security.KeyStore

/** One-time migration removing the URL, certificate pin and sealed token left by older releases. */
object RemovedPersonalBackendCleanup {
    private const val PREFS_NAME = "hushyar.personal.backend.v1"
    private const val KEYSTORE_ALIAS = "hushyar_personal_backend_token_v1"
    private const val MIGRATIONS_PREFS = "hushyar.migrations.v1"
    private const val MIGRATION_KEY = "private_backend_removed"

    fun clear(context: Context) {
        val migrations = context.getSharedPreferences(MIGRATIONS_PREFS, Context.MODE_PRIVATE)
        if (migrations.getBoolean(MIGRATION_KEY, false)) return

        val preferencesCleared = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        }.getOrDefault(false)
        val keyRemoved = runCatching {
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keys.containsAlias(KEYSTORE_ALIAS)) keys.deleteEntry(KEYSTORE_ALIAS)
            true
        }.getOrDefault(false)

        if (preferencesCleared && keyRemoved) {
            migrations.edit().putBoolean(MIGRATION_KEY, true).commit()
        }
    }
}
