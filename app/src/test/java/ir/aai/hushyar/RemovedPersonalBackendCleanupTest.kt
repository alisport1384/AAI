package ir.aai.hushyar

import android.content.Context
import ir.aai.hushyar.data.RemovedPersonalBackendCleanup
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemovedPersonalBackendCleanupTest {
    @Test
    fun clearsLegacyEndpointPinAndSealedTokenPreferences() {
        val context = RuntimeEnvironment.getApplication<android.app.Application>()
        context.getSharedPreferences("hushyar.migrations.v1", Context.MODE_PRIVATE).edit().clear().commit()
        val preferences = context.getSharedPreferences("hushyar.personal.backend.v1", Context.MODE_PRIVATE)
        preferences.edit()
            .putString("url", "https://old.example")
            .putString("pin", "a".repeat(64))
            .putString("sealed-token", "old-sealed-value")
            .putBoolean("enabled", true)
            .commit()

        RemovedPersonalBackendCleanup.clear(context)

        assertTrue(preferences.all.isEmpty())
    }
}
