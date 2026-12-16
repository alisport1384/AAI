package ir.aai.hushyar.domain

import ir.aai.hushyar.core.MiniJson

/**
 * v0.19 — manual RAG. A second, *read-only* knowledge doorway next to the (unchanged) HF
 * dataset section.
 *
 * The user types knowledge in directly; it lives on the phone in a dedicated prefs blob and is
 * never written back to any remote. It is consumed only through [answerable] (the same scorer the
 * regular knowledge store uses), so a manual entry behaves like an extra, long-lived knowledge row
 * for answering — while staying physically separate: no merge, no conflict resolution, no auto-refresh,
 * no export with the knowledge table, no backups beyond what the user already exports.
 *
 * The entries are user-managed: the app never edits or re-scores them; only the user adds/removes.
 */

data class ManualRagItem(
    val id: String,
    val title: String,
    val text: String,
    val createdAt: Long
) {
    val claim: String get() = text.trim()
}

/** Serialization (MiniJson) of an ordered list of manual knowledge entries. Pure Kotlin. */
object ManualRagCodec {
    fun encode(items: List<ManualRagItem>): String =
        MiniJson.write(MiniJson.obj("items" to MiniJson.arr(items.map { item ->
            MiniJson.obj(
                "id" to MiniJson.str(item.id),
                "title" to MiniJson.str(item.title),
                "text" to MiniJson.str(item.text),
                "createdAt" to MiniJson.num(item.createdAt.toDouble())
            )
        })), pretty = false)

    fun decode(raw: String): List<ManualRagItem> {
        if (raw.isBlank()) return emptyList()
        val root = MiniJson.parse(raw)
        val items = root.fieldsOrEmpty["items"]?.asObjects().orEmpty()
        return items.mapNotNull { row ->
            val id = row["id"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = row["title"]?.asStringOrNull().orEmpty().trim().take(200)
            val text = row["text"]?.asStringOrNull()?.trim()?.take(4000).orEmpty()
            if (text.length < 30) return@mapNotNull null
            val createdAt = row["createdAt"]?.asLongOrNull() ?: 0L
            ManualRagItem(id, title, text, createdAt)
        }.take(100)
    }
}

object ManualRag {
    const val MAX_ITEMS = 100
    const val MAX_TITLE = 200
    const val MAX_TEXT = 4000
    const val MIN_TEXT = 30

    fun toKnowledgeItem(item: ManualRagItem): KnowledgeItem {
        val now = System.currentTimeMillis()
        return KnowledgeItem(
            id = "manual:${item.id}",
            topic = KnowledgeBank.topicKey(item.title.ifBlank { "دانش دستی" }),
            question = item.title.ifBlank { "دانش دستی" }.take(300),
            claim = item.text.take(MAX_TEXT),
            category = "manual",
            attribute = "manual-rag",
            url = "",
            domain = "manual",
            confidence = 0.85,
            createdAt = item.createdAt.takeIf { it > 0 } ?: now,
            lastVerifiedAt = item.createdAt.takeIf { it > 0 } ?: now,
            ttlDays = 5 * 365,
            sourceCount = 1,
            layer = "manual",
            tags = listOf("manual", "manual-rag")
        )
    }

    /**
     * The one merge seam between the regular knowledge store and the manual store. Pure — safe to
     * call on the IO thread and on every ask.
     *
     * Priority contract (required by the task): manual entries NEVER override or displace stored
     * knowledge. The stored ranked list is served first; manual entries only fill slots the store
     * leaves empty (and only with the same scoring) — a manual entry can never outrank a stored one.
     */
    fun answerable(
        question: String,
        stored: List<KnowledgeItem>,
        manual: List<ManualRagItem>,
        now: Long,
        limit: Int
    ): List<KnowledgeItem> {
        val storedRanked = KnowledgeBank.answerable(question, stored, now, limit)
        if (manual.isEmpty()) return storedRanked.take(limit)
        if (storedRanked.size >= limit) return storedRanked.take(limit)
        val manualRanked = KnowledgeBank.answerable(
            question, manual.map { toKnowledgeItem(it) }, now, limit - storedRanked.size
        )
        return (storedRanked + manualRanked).take(limit)
    }
}
