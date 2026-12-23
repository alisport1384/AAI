package ir.aai.hushyar.domain

import ir.aai.hushyar.core.Html
import ir.aai.hushyar.core.HttpDefaults
import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpTransport
import ir.aai.hushyar.core.MiniJson
import java.net.URLEncoder

/**
 * v0.19 — the chain a search is routed through, from the user's point of view:
 *
 *   1. EdgeSearch   — the user's own Cloudflare Worker (`/api/v1/search`), the default;
 *   2. SEARXNG_URL  — their SearXNG instance, when EdgeSearch gave nothing;
 *   3. Tavily       — their Bearer-token keyed API;
 *   4. the built-in multi-engine sweep — the system that has always been here.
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
data class CustomSearchResult(
    val hits: List<WebHit>,
    val error: String? = null,
    /** The engines behind the route, when it names them (EdgeSearch does). */
    val engines: List<String> = emptyList()
) {
    val ok: Boolean get() = hits.isNotEmpty()
}

/** What one search route is doing right now. The answer screen shows exactly this, live. */
enum class SearchRouteState { TRYING, ANSWERED, FAILED }

data class SearchRouteEvent(
    val route: String,
    val state: SearchRouteState,
    val hits: Int = 0,
    /** Which engines stand behind the route, or the reason it gave nothing. */
    val detail: String = ""
) {
    fun line(): String = when (state) {
        SearchRouteState.TRYING -> "در حال جستجو با $route…"
        SearchRouteState.ANSWERED -> "$route پاسخ داد: ${ir.aai.hushyar.core.Text.num(hits.toLong())} نتیجه" +
            if (detail.isBlank()) "" else " ($detail)"
        SearchRouteState.FAILED -> "$route پاسخ نداد" + if (detail.isBlank()) "" else " ($detail)"
    }
}

/**
 * EdgeSearch route: `GET {base}/api/v1/search?q=…`, no key.
 *
 * It is *not* SearXNG-compatible: `/search?format=json` answers 404 there and the text lives in
 * `snippets[]`, not `content`. That is why it has its own client instead of reusing [Searxng].
 * `partial: true` only means that some of its engines failed; when results exist it is a success.
 */
object EdgeSearch {
    const val ENGINE_ID = "edgesearch"
    const val NAME = "EdgeSearch"
    const val PATH = "/api/v1/search"
    const val DEFAULT_URL = "https://edgesearch-test-23568913.qwen-rag.workers.dev/"

    /** The worker returns about 25 results in one call; keep enough of them to compare sources. */
    private const val MIN_RESULTS = 12

    /** Accepts the home page or the full API address, so either can be pasted into settings. */
    fun endpoint(baseUrl: String): String {
        val base = baseUrl.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        return if (base.endsWith(PATH)) base else base + PATH
    }

    fun search(
        http: HttpTransport,
        baseUrl: String,
        query: String,
        limit: Int = 8,
        langTag: String = "fa"
    ): CustomSearchResult {
        val encoded = URLEncoder.encode(query.trim().ifBlank { "test" }, "UTF-8").replace("+", "%20")
        val response = http.get(
            HttpRequest(
                "${endpoint(baseUrl)}?q=$encoded",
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
        val hits = parse(response.body, limit.coerceAtLeast(MIN_RESULTS))
        return CustomSearchResult(
            hits,
            if (hits.isEmpty()) "بدون نتیجه" else null,
            engines = engines(response.body, hits.size)
        )
    }

    /** `{"results":[{"title","url","snippets":[…],"engines":[…]}],"partial":…}`. */
    fun parse(body: String, limit: Int): List<WebHit> = runCatching {
        val results = MiniJson.parse(body).fieldsOrEmpty["results"]?.asObjects().orEmpty()
        val out = ArrayList<WebHit>(limit)
        for ((i, row) in results.withIndex()) {
            if (out.size >= limit) break
            val url = row["url"]?.asStringOrNull()?.trim().orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = clean(row["title"]?.asStringOrNull().orEmpty())
            val snippet = row["snippets"]?.asStrings().orEmpty().map(::clean).filter { it.isNotBlank() }
                .distinct().joinToString(" ")
            out += WebHit(
                url = url,
                title = title.ifBlank { Html.domainOf(url) ?: url }.take(200),
                snippet = snippet.take(MAX_SNIPPET),
                engine = ENGINE_ID,
                rank = i + 1
            )
        }
        out.toList()
    }.getOrDefault(emptyList())

    /** The engines behind the first [limit] results, in the words the user knows them by. */
    fun engines(body: String, limit: Int): List<String> = runCatching {
        MiniJson.parse(body).fieldsOrEmpty["results"]?.asObjects().orEmpty().take(limit.coerceAtLeast(1))
            .flatMap { it["engines"]?.asStrings().orEmpty() }
            .map(::engineName).distinct()
    }.getOrDefault(emptyList())

    fun engineName(id: String): String = when (id.trim().lowercase()) {
        "google_cse", "google" -> "Google"
        "bing" -> "Bing"
        "brave" -> "Brave"
        "yep" -> "Yep"
        "yandex" -> "Yandex"
        else -> id.trim()
    }

    private fun clean(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    private const val MAX_SNIPPET = 400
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
 * The router the app actually searches through. EdgeSearch — the address the user provided — is
 * asked first; setting its field empty disables it. The built-in sweep always answers last.
 */
class SearchChain(
    private val http: HttpTransport,
    private val fallback: SearchCore,
    private val searxngBaseUrl: () -> String,
    private val tavilyToken: () -> String,
    private val edgeBaseUrl: () -> String = { "" }
) : WebSearch {

    /** Hears about every route as it is tried. Called on the searching thread. */
    @Volatile
    var onRoute: ((SearchRouteEvent) -> Unit)? = null

    init {
        fallback.onEngine = { engine -> tell(SearchRouteEvent("$BUILT_IN · ${engine.name}", SearchRouteState.TRYING)) }
    }

    /** Only the sources the user added by hand; they must be heard even when route 1 answered. */
    private val userSources = SearchCore(http, engines = emptyList(), maxCallMillis = 8_000L)

    override var extraEngines: List<EngineSpec>
        get() = fallback.extraEngines
        set(value) {
            fallback.extraEngines = value
            userSources.extraEngines = value
        }

    private class Route(
        val id: String,
        val name: String,
        val shortName: String,
        val ask: (String, String, Int) -> CustomSearchResult
    )

    /** The configured keyless/keyed routes, in the order they are asked. */
    private fun routes(): List<Route> = buildList {
        val edge = edgeBaseUrl().trim()
        if (edge.isNotBlank()) add(
            Route(EdgeSearch.ENGINE_ID, EdgeSearch.NAME, EdgeSearch.NAME) { q, lang, n ->
                EdgeSearch.search(http, edge, q, n, lang)
            }
        )
        val searx = searxngBaseUrl().trim()
        if (searx.isNotBlank()) add(
            Route(Searxng.ENGINE_ID, Searxng.NAME, "SEARXNG") { q, lang, n -> Searxng.search(http, searx, q, n, lang) }
        )
        val token = tavilyToken().trim()
        if (token.isNotBlank()) add(
            Route(Tavily.ENGINE_ID, Tavily.NAME, "Tavily") { q, _, n -> Tavily.search(http, token, q, n) }
        )
    }

    private fun Route.run(query: String, langTag: String, limit: Int): CustomSearchResult =
        runCatching { ask(query, langTag, limit) }
            .getOrElse { CustomSearchResult(emptyList(), "خطای $shortName") }

    override fun search(
        query: String,
        langTag: String,
        limitPerEngine: Int,
        maxEngines: Int,
        enoughHits: Int,
        allowReflection: Boolean
    ): SearchReport {
        val failed = LinkedHashMap<String, String>()
        val custom = tryCustom(query, langTag, limitPerEngine, failed)
        if (custom != null) return withUserSources(custom, query, langTag, limitPerEngine)
        return builtIn(failed) { fallback.search(query, langTag, limitPerEngine, maxEngines, enoughHits, allowReflection) }
    }

    override fun searchAll(query: String, langTag: String, limitPerEngine: Int): SearchReport {
        val failed = LinkedHashMap<String, String>()
        val custom = tryCustom(query, langTag, limitPerEngine, failed)
        if (custom != null) return withUserSources(custom, query, langTag, limitPerEngine)
        return builtIn(failed) { fallback.searchAll(query, langTag, limitPerEngine) }
    }

    override fun probe(query: String, langTag: String, limitPerEngine: Int): List<EngineProbe> {
        val out = mutableListOf<EngineProbe>()
        for (route in routes()) {
            val started = System.currentTimeMillis()
            val result = route.run(query, langTag, limitPerEngine)
            out += EngineProbe(
                id = route.id,
                name = route.name,
                friction = 0,
                ok = result.ok,
                hits = result.hits.size,
                detail = if (result.ok) "${result.hits.size} نتیجه از ${route.shortName}"
                else "${route.shortName} پاسخ نداد — ${result.error ?: "بدون نتیجه"}",
                millis = System.currentTimeMillis() - started,
                outcome = if (result.ok) SerpOutcome.RESULTS else SerpOutcome.EMPTY,
                endpoint = "json"
            )
        }
        out += fallback.probe(query, langTag, limitPerEngine)
        return out
    }

    override fun fetchRaw(url: String, langTag: String): String? = fallback.fetchRaw(url, langTag)

    override fun fetchPage(url: String, langTag: String, maxChars: Int): ExtractedPage? =
        fallback.fetchPage(url, langTag, maxChars)

    /** EdgeSearch, then SEARXNG, then Tavily; null when none is configured or none had hits. */
    private fun tryCustom(
        query: String,
        langTag: String,
        limit: Int,
        failures: MutableMap<String, String>
    ): SearchReport? {
        for (route in routes()) {
            tell(SearchRouteEvent(route.shortName, SearchRouteState.TRYING))
            val result = route.run(query, langTag, limit)
            if (result.ok) {
                val behind = result.engines.joinToString("، ")
                tell(SearchRouteEvent(route.shortName, SearchRouteState.ANSWERED, result.hits.size, behind))
                return SearchReport(
                    query = query,
                    hits = result.hits,
                    perEngine = mapOf(route.id to result.hits.size),
                    failures = failures.toMap(),
                    notes = mapOf(route.id to "پاسخ از ${route.shortName}" + if (behind.isBlank()) "" else " ($behind)")
                )
            }
            val why = result.error ?: "بدون نتیجه"
            failures[route.id] = why
            tell(SearchRouteEvent(route.shortName, SearchRouteState.FAILED, detail = why))
        }
        return null
    }

    /**
     * Before v0.19 the user's own sources were asked because the first route never answered. Now it
     * does, so without this step a source added in settings would silently stop being searched.
     */
    private fun withUserSources(report: SearchReport, query: String, langTag: String, limit: Int): SearchReport {
        val extra = extraEngines
        if (extra.isEmpty()) return report
        tell(SearchRouteEvent("منبع‌های خودت", SearchRouteState.TRYING))
        val own = runCatching {
            userSources.search(query, langTag, limit, maxEngines = extra.size, allowReflection = false)
        }.getOrNull() ?: return report
        if (own.hits.isEmpty()) return report.copy(failures = report.failures + own.failures)
        tell(SearchRouteEvent("منبع‌های خودت", SearchRouteState.ANSWERED, own.hits.size))
        return report.copy(
            hits = (own.hits + report.hits).distinctBy { it.url },
            perEngine = own.perEngine + report.perEngine,
            failures = report.failures + own.failures,
            notes = report.notes + own.notes
        )
    }

    private fun builtIn(failed: Map<String, String>, run: () -> SearchReport): SearchReport {
        tell(SearchRouteEvent(BUILT_IN, SearchRouteState.TRYING))
        val report = run().let { it.copy(failures = failed + it.failures) }
        tell(
            if (report.hits.isNotEmpty()) SearchRouteEvent(
                BUILT_IN, SearchRouteState.ANSWERED, report.hits.size, report.perEngine.keys.take(4).joinToString("، ")
            ) else SearchRouteEvent(BUILT_IN, SearchRouteState.FAILED, detail = "بدون نتیجه")
        )
        return report
    }

    private fun tell(event: SearchRouteEvent) {
        runCatching { onRoute?.invoke(event) }
    }

    companion object {
        const val BUILT_IN = "موتورهای داخلی"

        /** The SearXNG address used while the user has not chosen one; an empty setting disables it. */
        const val DEFAULT_SEARXNG_URL = "https://searx.space/"

        /** Which route produced a set of engine ids, in the words the user sees everywhere. */
        fun routeName(engines: Collection<String>): String? = when {
            engines.isEmpty() -> null
            EdgeSearch.ENGINE_ID in engines -> EdgeSearch.NAME
            Searxng.ENGINE_ID in engines -> "SEARXNG"
            Tavily.ENGINE_ID in engines -> "Tavily"
            else -> null
        }
    }
}
