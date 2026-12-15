package ir.aai.hushyar.domain

import ir.aai.hushyar.core.Html
import ir.aai.hushyar.core.HttpDefaults
import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpTransport
import ir.aai.hushyar.core.MiniJson
import java.net.URLEncoder

/**
 * v0.18 — the chain a search is routed through, from the user's point of view:
 *
 *   1. SEARXNG_URL  — their own SearXNG instance (or the default public one), JSON API;
 *   2. Tavily       — their Bearer-token keyed API, when SEARXNG gave nothing;
 *   3. the built-in multi-engine sweep — the system that has always been here.
 *
 * A route answers only when it actually returned hits; a 403, an empty result set or a network
 * failure all fall through honestly, never a retry storm.
 */
interface WebSearch {

    var extraEngines: List<EngineSpec>

    fun search(
        query: String,
        langTag: String = "fa",
        limitPerEngine: Int = 8,
        maxEngines: Int = 8,
        enoughHits: Int = 12,
        allowReflection: Boolean = true
    ): SearchReport

    fun searchAll(query: String, langTag: String = "fa", limitPerEngine: Int = 10): SearchReport

    fun probe(query: String, langTag: String = "fa", limitPerEngine: Int = 5): List<EngineProbe>

    fun fetchRaw(url: String, langTag: String = "fa"): String?

    fun fetchPage(url: String, langTag: String = "fa", maxChars: Int = 6_000): ExtractedPage?
}

/** One route's outcome: the hits it produced and the reason it gave none (when there was one). */
data class CustomSearchResult(val hits: List<WebHit>, val error: String? = null) {
    val ok: Boolean get() = hits.isNotEmpty()
}

/** SEARXNG JSON route: `{base}/search?q=..&format=json`. */
object Searxng {
    const val ENGINE_ID = "searxng"
    const val NAME = "SEARXNG (سفارشی)"

    fun search(
        http: HttpTransport,
        baseUrl: String,
        query: String,
        limit: Int = 8,
        langTag: String = "fa"
    ): CustomSearchResult {
        val base = baseUrl.trim().removeSuffix("/")
        val encoded = URLEncoder.encode(query.trim().ifBlank { "test" }, "UTF-8").replace("+", "%20")
        val url = "$base/search?q=$encoded&format=json&language=${if (langTag == "fa") "fa" else "en"}"
        val response = http.get(
            HttpRequest(
                url,
                mapOf(
                    "User-Agent" to HttpDefaults.USER_AGENT,
                    "Accept" to "application/json",
                    "Accept-Language" to if (langTag == "fa") "fa-IR,fa;q=0.9,en;q=0.6" else "en-US,en;q=0.9,fa;q=0.6"
                )
            )
        )
        if (!response.ok) {
            return CustomSearchResult(emptyList(), response.error ?: "HTTP ${response.status}")
        }
        val hits = parse(response.body, limit)
        return CustomSearchResult(hits, if (hits.isEmpty()) "بدون نتیجه" else null)
    }

    /** `{"results":[{"url","title","content"}]}` — tolerant of every reasonable SearXNG shape. */
    fun parse(body: String, limit: Int): List<WebHit> = runCatching {
        val root = MiniJson.parse(body)
        val results = root.fieldsOrEmpty["results"]?.asObjects().orEmpty()
        val out = ArrayList<WebHit>(limit)
        for ((i, row) in results.withIndex()) {
            if (out.size >= limit) break
            val url = row["url"]?.asStringOrNull()?.trim().orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = row["title"]?.asStringOrNull()?.trim().orEmpty()
            val snippet = row["content"]?.asStringOrNull()?.trim().orEmpty()
            out += WebHit(
                url = url,
                title = title.ifBlank { Html.domainOf(url) ?: url }.take(200),
                snippet = snippet.replace(Regex("\\s+"), " ").trim().take(240),
                engine = ENGINE_ID,
                rank = i + 1
            )
        }
        return out
    }.getOrDefault(emptyList())
}

/** Tavily route: POST https://api.tavily.com/search with a Bearer token. */
object Tavily {
    const val ENGINE_ID = "tavily"
    const val NAME = "Tavily"
    const val ENDPOINT = "https://api.tavily.com/search"

    fun search(http: HttpTransport, apiKey: String, query: String, limit: Int = 8): CustomSearchResult {
        val body = MiniJson.write(
            MiniJson.obj(
                "query" to MiniJson.str(query.trim().ifBlank { "test" }),
                "max_results" to MiniJson.num(limit.toDouble()),
                "search_depth" to MiniJson.str("basic"),
                "include_answer" to MiniJson.bool(false),
                "include_raw_content" to MiniJson.bool(false),
                "include_images" to MiniJson.bool(false)
            )
        )
        val response = http.post(
            HttpRequest(
                ENDPOINT,
                mapOf(
                    "Authorization" to "Bearer ${apiKey.trim()}",
                    "Content-Type" to "application/json",
                    "Accept" to "application/json",
                    "User-Agent" to HttpDefaults.USER_AGENT
                )
            ),
            body
        )
        if (!response.ok) {
            return CustomSearchResult(emptyList(), response.error ?: "HTTP ${response.status}")
        }
        val hits = parse(response.body, limit)
        return CustomSearchResult(hits, if (hits.isEmpty()) "بدون نتیجه" else null)
    }

    /** `{"results":[{"url","title","content"}]}` — defensive parsing; an unexpected shape is an empty list. */
    fun parse(body: String, limit: Int): List<WebHit> = runCatching {
        val root = MiniJson.parse(body)
        val results = root.fieldsOrEmpty["results"]?.asObjects().orEmpty()
        val out = ArrayList<WebHit>(limit)
        for ((i, row) in results.withIndex()) {
            if (out.size >= limit) break
            val url = row["url"]?.asStringOrNull()?.trim().orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = row["title"]?.asStringOrNull()?.trim().orEmpty()
            val snippet = row["content"]?.asStringOrNull()?.trim().orEmpty()
            out += WebHit(
                url = url,
                title = title.ifBlank { Html.domainOf(url) ?: url }.take(200),
                snippet = snippet.replace(Regex("\\s+"), " ").trim().take(240),
                engine = ENGINE_ID,
                rank = i + 1
            )
        }
        return out
    }.getOrDefault(emptyList())
}

/**
 * The router the app actually searches through. The default SEARXNG instance is the URL the
 * user provided — setting the field empty disables it — and the built-in sweep always answers
 * last.
 */
class SearchChain(
    private val http: HttpTransport,
    private val fallback: SearchCore,
    private val searxngBaseUrl: () -> String,
    private val tavilyToken: () -> String
) : WebSearch {

    override var extraEngines: List<EngineSpec>
        get() = fallback.extraEngines
        set(value) { fallback.extraEngines = value }

    override fun search(
        query: String,
        langTag: String = "fa",
        limitPerEngine: Int = 8,
        maxEngines: Int = 8,
        enoughHits: Int = 12,
        allowReflection: Boolean = true
    ): SearchReport {
        val custom = tryCustom(query, langTag, limitPerEngine)
        if (custom != null) return custom
        return fallback.search(query, langTag, limitPerEngine, maxEngines, enoughHits, allowReflection)
    }

    override fun searchAll(query: String, langTag: String = "fa", limitPerEngine: Int = 10): SearchReport {
        val custom = tryCustom(query, langTag, limitPerEngine)
        if (custom != null) return custom
        return fallback.searchAll(query, langTag, limitPerEngine)
    }

    override fun probe(query: String, langTag: String = "fa", limitPerEngine: Int = 5): List<EngineProbe> {
        val out = mutableListOf<EngineProbe>()
        val searx = searxngBaseUrl().trim()
        if (searx.isNotBlank()) {
            val started = System.currentTimeMillis()
            val result = runCatching { Searxng.search(http, searx, query, limitPerEngine, langTag) }
                .getOrDefault(CustomSearchResult(emptyList(), "خطای SEARXNG"))
            out += EngineProbe(
                id = Searxng.ENGINE_ID,
                name = Searxng.NAME,
                friction = 0,
                ok = result.ok,
                hits = result.hits.size,
                detail = if (result.ok) "${result.hits.size} نتیجه از SEARXNG" else "SEARXNG پاسخ نداد — ${result.error ?: "بدون نتیجه"}",
                millis = System.currentTimeMillis() - started,
                outcome = if (result.ok) SerpOutcome.RESULTS else SerpOutcome.EMPTY,
                endpoint = "json"
            )
        }
        val token = tavilyToken().trim()
        if (token.isNotBlank()) {
            val started = System.currentTimeMillis()
            val result = runCatching { Tavily.search(http, token, query, limitPerEngine) }
                .getOrDefault(CustomSearchResult(emptyList(), "خطای Tavily"))
            out += EngineProbe(
                id = Tavily.ENGINE_ID,
                name = Tavily.NAME,
                friction = 0,
                ok = result.ok,
                hits = result.hits.size,
                detail = if (result.ok) "${result.hits.size} نتیجه از Tavily" else "Tavily پاسخ نداد — ${result.error ?: "بدون نتیجه"}",
                millis = System.currentTimeMillis() - started,
                outcome = if (result.ok) SerpOutcome.RESULTS else SerpOutcome.EMPTY,
                endpoint = "json"
            )
        }
        out += fallback.probe(query, langTag, limitPerEngine)
        return out
    }

    override fun fetchRaw(url: String, langTag: String = "fa"): String? = fallback.fetchRaw(url, langTag)

    override fun fetchPage(url: String, langTag: String = "fa", maxChars: Int = 6_000): ExtractedPage? =
        fallback.fetchPage(url, langTag, maxChars)

    /** SEARXNG first, then Tavily; null when neither produced hits (or neither is configured). */
    private fun tryCustom(query: String, langTag: String, limit: Int): SearchReport? {
        val searx = searxngBaseUrl().trim()
        if (searx.isNotBlank()) {
            val result = runCatching { Searxng.search(http, searx, query, limit, langTag) }
                .getOrDefault(CustomSearchResult(emptyList(), "خطای SEARXNG"))
            if (result.ok) return customReport(query, result.hits)
        }
        val token = tavilyToken().trim()
        if (token.isNotBlank()) {
            val result = runCatching { Tavily.search(http, token, query, limit) }
                .getOrDefault(CustomSearchResult(emptyList(), "خطای Tavily"))
            if (result.ok) return customReport(query, result.hits)
        }
        return null
    }

    private fun customReport(query: String, hits: List<WebHit>): SearchReport {
        val engine = hits.firstOrNull()?.engine ?: "searxng"
        return SearchReport(
            query = query,
            hits = hits,
            perEngine = mapOf(engine to hits.size),
            failures = emptyMap(),
            notes = mapOf(engine to "پاسخ از ${if (engine == Tavily.ENGINE_ID) "Tavily" else "SEARXNG"}")
        )
    }

    companion object {
        /** The URL the user provided for their SearXNG instance; emptying the setting disables it. */
        const val DEFAULT_SEARXNG_URL = "https://searx.space/"
    }
}
