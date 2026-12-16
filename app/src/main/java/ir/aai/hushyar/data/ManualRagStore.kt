package ir.aai.hushyar.data

import android.content.Context
import ir.aai.hushyar.core.Ids
import ir.aai.hushyar.domain.ManualRag
import ir.aai.hushyar.domain.ManualRagCodec
import ir.aai.hushyar.domain.ManualRagItem

/**
 * Read-only, manually-supplied knowledge store.
 *
 * Entries live in their own preferences blob (never in the knowledge table, never in backups
 * or the HF sync). The app reads and ranks them at answer time; only the user adds/removes.
 */
class ManualRagStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(): List<ManualRagItem> = runCatching {
        ManualRagCodec.decode(prefs.getString(KEY_ITEMS, null).orEmpty())
    }.getOrDefault(emptyList())

    fun add(title: String, text: String, now: Long = System.currentTimeMillis()): ManualRagItem {
        val cleanTitle = title.trim().take(ManualRag.MAX_TITLE)
        val cleanText = text.trim()
        require(cleanText.length >= ManualRag.MIN_TEXT) { "دانش دستی باید حداقل ${ManualRag.MIN_TEXT} نویسه باشد" }
        require(cleanText.length <= ManualRag.MAX_TEXT) { "دانش دستی نباید از ${ManualRag.MAX_TEXT} نویسه بیشتر باشد" }
        val items = this.list()
        check(items.size < ManualRag.MAX_ITEMS) { "حداکثر ${ManualRag.MAX_ITEMS} نکتهٔ دستی؛ قدیمی‌ترین‌ها را حذف کن" }
        val item = ManualRagItem(Ids.new("manual"), cleanTitle, cleanText, now)
        val updated = items + item
        check(prefs.edit().putString(KEY_ITEMS, ManualRagCodec.encode(updated)).commit()) { "ذخیرهٔ دانش دستی ناموفق بود" }
        return item
    }

    fun delete(id: String): Boolean {
        val items = this.list()
        val filtered = items.filterNot { it.id == id }
        if (filtered.size == items.size) return false
        check(prefs.edit().putString(KEY_ITEMS, ManualRagCodec.encode(filtered)).commit()) { "حذف دانش دستی ناموفق بود" }
        return true
    }

    fun clear(): Int {
        val size = list().size
        check(prefs.edit().remove(KEY_ITEMS).commit()) { "پاک‌سازی دانش دستی ناموفق بود" }
        return size
    }

    companion object {
        private const val PREFS = "hushyar.manual_rag.v1"
        private const val KEY_ITEMS = "items"
    }
}
