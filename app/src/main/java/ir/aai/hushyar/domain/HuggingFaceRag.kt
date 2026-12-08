package ir.aai.hushyar.domain

import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpTransport
import ir.aai.hushyar.core.Json
import ir.aai.hushyar.core.MiniJson
import ir.aai.hushyar.data.Repos
import java.net.URI
import java.net.URLEncoder
import java.time.Instant

/** Imports JSONL chunks from a Hugging Face *dataset* into the same local knowledge table used by Qwen. */
object HuggingFaceRag {
    const val DEFAULT_DATASET = "https://huggingface.co/datasets/AliErfun/aaip"
    private const val MAX_FILES = 500
    private const val MAX_TOTAL_BYTES = 100_000_000L

    data class DatasetRef(val repoId: String, val revision: String = "main")
    data class ImportResult(val repoId: String, val files: Int, val records: Int, val imported: Int, val refreshed: Int, val ignored: Int)

    /** Accepts `owner/repo`, a dataset URL, or a tree/resolve URL; never accepts arbitrary hosts. */
    fun parseDatasetRef(input: String): DatasetRef {
        val value = input.trim().removeSuffix("/")
        require(value.isNotBlank()) { "آدرس دیتاست Hugging Face خالی است" }
        val uri = runCatching { URI(if (value.startsWith("http://") || value.startsWith("https://")) value else "https://huggingface.co/datasets/$value") }
            .getOrElse { throw IllegalArgumentException("آدرس Hugging Face معتبر نیست") }
        require(uri.scheme == "https" && uri.host.equals("huggingface.co", ignoreCase = true) && uri.userInfo == null) {
            "فقط آدرس امن huggingface.co پذیرفته می‌شود"
        }
        val seg = uri.path.split('/').filter(String::isNotBlank)
        require(seg.size >= 3 && seg[0] == "datasets") { "آدرس باید به یک مخزن Dataset در Hugging Face اشاره کند" }
        val repo = "${seg[1]}/${seg[2]}"
        val revision = if (seg.size >= 5 && (seg[3] == "tree" || seg[3] == "resolve")) seg[4] else "main"
        require(repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "شناسهٔ دیتاست معتبر نیست" }
        require(revision.matches(Regex("[A-Za-z0-9_.-]+"))) { "نام شاخه/نسخه معتبر نیست" }
        return DatasetRef(repo, revision)
    }

    /** Map the uploader's data/rag JSONL record to a grounded local KnowledgeItem. */
    fun toKnowledgeItem(raw: Json, repoId: String, path: String, lineNumber: Int, now: Long = System.currentTimeMillis()): KnowledgeItem? {
        val f = raw.fieldsOrEmpty
        if (f["record_type"]?.asStringOrNull() != "rag") return null
        val text = f["text"]?.asStringOrNull()?.trim().orEmpty()
        if (text.length < 30) return null
        val meta = f["meta"]?.fieldsOrEmpty.orEmpty()
        val title = f["title"]?.asStringOrNull().orEmpty()
        val category = f["category"]?.asStringOrNull()?.takeIf(String::isNotBlank) ?: "rag"
        val topic = title.ifBlank { meta["topic"]?.asStringOrNull().orEmpty() }.ifBlank { category }
        val sourceUrl = f["url"]?.asStringOrNull().orEmpty()
        val host = f["host"]?.asStringOrNull().orEmpty().ifBlank { ir.aai.hushyar.core.Html.domainOf(sourceUrl).orEmpty() }
        val rawId = f["id"]?.asStringOrNull().orEmpty()
        val stableId = "hf:${repoId}:${rawId.ifBlank { "$path:$lineNumber" }}".take(240)
        val timestamp = parseTimestamp(f["updated_at"]?.asStringOrNull() ?: f["scanned_at"]?.asStringOrNull()) ?: now
        val quality = f["quality"]?.asIntOrNull()?.coerceIn(0, 100)
        val confidence = quality?.div(100.0) ?: 0.72
        val numeric = KnowledgeBank.numeric(text)
        val hfFileUrl = "https://huggingface.co/datasets/$repoId/blob/main/$path"
        return KnowledgeItem(
            id = stableId,
            topic = KnowledgeBank.topicKey(topic.ifBlank { text.take(120) }),
            question = meta["question"]?.asStringOrNull()?.take(300) ?: topic.take(300),
            // Keep the whole normal RAG chunk (the scanner emits ~900 characters); the Qwen
            // lexical retriever needs context beyond a short title/excerpt.
            claim = text.take(4_000),
            category = category,
            attribute = f["subcategory"]?.asStringOrNull()?.takeIf(String::isNotBlank),
            numericValue = numeric?.first,
            unit = numeric?.second,
            url = sourceUrl.ifBlank { hfFileUrl },
            domain = host.ifBlank { "huggingface.co" },
            confidence = confidence,
            createdAt = timestamp,
            lastVerifiedAt = timestamp,
            ttlDays = if (category.contains("price", true)) 7 else KnowledgeBank.DEFAULT_TTL_DAYS,
            sourceCount = 1,
            layer = "rag",
            tags = listOf("huggingface", "dataset:$repoId", "file:${path.substringAfterLast('/')}", "chunk:${f["idx"]?.asIntOrNull() ?: lineNumber}", "lang:${f["lang"]?.asStringOrNull().orEmpty()}").take(16)
        )
    }

    fun fetchAndImport(
        repos: Repos,
        transport: HttpTransport,
        datasetUrl: String,
        token: String,
        now: Long = System.currentTimeMillis()
    ): Result<ImportResult> = runCatching {
        val ref = parseDatasetRef(datasetUrl)
        val headers = buildMap {
            put("Accept", "application/json")
            put("User-Agent", "Hushyar-AI/0.17 (+on-device HF RAG import)")
            if (token.isNotBlank()) put("Authorization", "Bearer ${token.trim()}")
        }
        val treeUrl = "https://huggingface.co/api/datasets/${ref.repoId}/tree/${ref.revision}?recursive=true&expand=false&limit=1000"
        val treeResp = transport.get(HttpRequest(treeUrl, headers))
        check(treeResp.ok) { httpMessage(treeResp.status, "فهرست دیتاست") }
        val tree = MiniJson.parse(treeResp.body).itemsOrEmpty
        val files = tree.mapNotNull { node ->
            val f = node.fieldsOrEmpty
            val path = f["path"]?.asStringOrNull() ?: return@mapNotNull null
            val size = f["size"]?.asLongOrNull() ?: 0L
            if (f["type"]?.asStringOrNull() == "file" && path.startsWith("data/rag/") && path.endsWith(".jsonl")) path to size else null
        }.sortedBy { it.first }
        check(files.isNotEmpty()) { "در دیتاست ${ref.repoId} فایل JSONL در data/rag پیدا نشد" }
        check(files.size <= MAX_FILES) { "تعداد فایل‌های RAG از حد ایمن ($MAX_FILES) بیشتر است" }
        check(files.sumOf { it.second } <= MAX_TOTAL_BYTES) { "حجم داده‌های RAG از ۱۰۰ مگابایت بیشتر است" }

        var recordCount = 0; var imported = 0; var refreshed = 0; var ignored = 0
        for ((path, _) in files) {
            val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
            val fileUrl = "https://huggingface.co/datasets/${ref.repoId}/resolve/${ref.revision}/$encodedPath?download=true"
            val response = transport.get(HttpRequest(fileUrl, headers + ("Accept" to "application/octet-stream")))
            check(response.ok) { httpMessage(response.status, "دریافت $path") }
            response.body.lineSequence().forEachIndexed { index, line ->
                if (line.isBlank()) return@forEachIndexed
                val parsed = runCatching { MiniJson.parse(line) }.getOrElse { throw IllegalArgumentException("JSON نامعتبر در $path، خط ${index + 1}") }
                val item = toKnowledgeItem(parsed, ref.repoId, path, index + 1, now) ?: return@forEachIndexed
                recordCount++
                when (repos.knowledgeUpsert(item).decision) {
                    KnowledgeDecision.NEW -> imported++
                    KnowledgeDecision.REFRESH, KnowledgeDecision.CORRECT, KnowledgeDecision.CONFLICT -> refreshed++
                    KnowledgeDecision.IGNORE -> ignored++
                }
            }
        }
        check(recordCount > 0) { "فایل‌های RAG بودند ولی هیچ چانک قابل‌واردکردنی پیدا نشد" }
        repos.putPreference(PREF_LAST_REPO, ref.repoId)
        repos.putPreference(PREF_LAST_SYNC, now.toString())
        repos.putPreference(PREF_LAST_COUNT, recordCount.toString())
        repos.log("hf-rag", "user", "واردکردن دیتاست Hugging Face", "repo=${ref.repoId} files=${files.size} records=$recordCount new=$imported refreshed=$refreshed")
        ImportResult(ref.repoId, files.size, recordCount, imported, refreshed, ignored)
    }

    fun statusLine(repos: Repos): String {
        val repo = repos.preference(PREF_LAST_REPO) ?: "—"
        val count = repos.preference(PREF_LAST_COUNT) ?: "0"
        val at = repos.preference(PREF_LAST_SYNC)?.toLongOrNull() ?: 0L
        val age = if (at <= 0) "هرگز" else "${((System.currentTimeMillis() - at).coerceAtLeast(0) / 3_600_000)} ساعت پیش"
        return "آخرین دیتاست: $repo · $count چانک · $age"
    }

    private fun parseTimestamp(value: String?): Long? = value?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    private fun httpMessage(code: Int, action: String): String = when (code) {
        401, 403 -> "$action: دسترسی رد شد (برای دیتاست خصوصی، توکن HF با مجوز خواندن لازم است؛ HTTP $code)"
        404 -> "$action: دیتاست/مسیر پیدا نشد (HTTP 404)"
        else -> "$action ناموفق بود (HTTP $code)"
    }

    private const val PREF_LAST_REPO = "hf.rag.last_repo"
    private const val PREF_LAST_SYNC = "hf.rag.last_sync"
    private const val PREF_LAST_COUNT = "hf.rag.last_count"
}
