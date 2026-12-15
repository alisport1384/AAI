package ir.aai.hushyar

import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpResponse
import ir.aai.hushyar.core.HttpTransport
import ir.aai.hushyar.domain.EngineSpec
import ir.aai.hushyar.domain.SearchChain
import ir.aai.hushyar.domain.SearchCore
import ir.aai.hushyar.domain.Searxng
import ir.aai.hushyar.domain.Tavily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deterministic transport with recording: URL/prefix-based GET and recorded POST bodies. */
private class SearchChainTransport(
    val getResult: (HttpRequest) -> HttpResponse,
    val postResult: (HttpRequest, String) -> HttpResponse = { request, _ ->
        HttpResponse(request.url, 0, "", error = "no post route")
    }
) : HttpTransport {

    /** Convenience for the common case: only GET routing. */
    constructor(getResult: (HttpRequest) -> HttpResponse) : this(getResult = getResult)
    val requested: MutableList<Pair<String, String>> = mutableListOf() // (method, url)
    override fun get(request: HttpRequest): HttpResponse {
        requested.add("GET" to request.url)
        return getResult(request)
    }
    override fun post(request: HttpRequest, body: String): HttpResponse {
        requested.add("POST" to request.url)
        return postResult(request, body)
    }
}

class CustomSearchTest {

    private val stubEngine = EngineSpec(
        id = "stub",
        name = "Stub",
        template = "https://stub.example/search?q={q}",
        hosts = listOf("stub.example"),
        friction = 1
    )

    private val stubHtml = """
        <html><body>
        <a href="https://example.com/article-one">بررسی جامع گوشی سامسونگ با قیمت و گارانتی</a>
        <a href="https://example.com/article-two">خبر: گوشی سامسونگ S24 رونمایی شد</a>
        </body></html>
    """.trimIndent()

    private fun fallbackWithStub(transport: HttpTransport): SearchCore =
        SearchCore(transport, listOf(stubEngine), pacing = 0L)

    private fun stubTransport(): SearchChainTransport = SearchChainTransport { request ->
        if (request.url.startsWith("https://stub.example/")) {
            HttpResponse(request.url, 200, stubHtml, contentType = "text/html; charset=utf-8")
        } else {
            HttpResponse(request.url, 404, "", error = "no route")
        }
    }

    private fun searxngTransport(): SearchChainTransport = SearchChainTransport { request ->
        when {
            request.url.startsWith("https://searxng.test/") ->
                HttpResponse(request.url, 200, searxngJson, contentType = "application/json")
            request.url.startsWith("https://stub.example/") ->
                HttpResponse(request.url, 200, stubHtml, contentType = "text/html; charset=utf-8")
            else -> HttpResponse(request.url, 404, "", error = "no route")
        }
    }

    private val searxngJson = """
        {"query":"هدفون","number_of_results":2,"results":[
          {"url":"https://example.com/alpha","title":"بررسی هدفون بی‌سیم","content":"محتوای الف"},
          {"url":"https://example.com/beta","title":"نقد کاربران هدفون","content":"محتوای بتا"}
        ],"answers":[],"suggestions":[],"corrections":[],"unresponsive_engines":[]}
    """.trimIndent()

    private val tavilyJson = """
        {"query":"هدفون","results":[
          {"title":"نتیجه یک","url":"https://example.com/one","content":"محتوای یک","score":0.8}
        ],"response_time":1.2}
    """.trimIndent()

    @Test
    fun searxngAnswersFirstWhenHitsAreReturned() {
        val transport = searxngTransport()
        val chain = SearchChain(
            transport, fallbackWithStub(stubTransport()),
            { "https://searxng.test/" }, { "" }
        )
        val report = chain.search("هدفون", "fa", 8, 8, 12, true)
        assertTrue(report.hits.isNotEmpty())
        assertTrue(report.hits.all { it.engine == Searxng.ENGINE_ID })
        assertTrue(transport.requested.any { it.first == "GET" && it.second.startsWith("https://searxng.test/") })
    }

    @Test
    fun searxngResultsParseIntoWebHits() {
        val hits = Searxng.parse(searxngJson, 8)
        assertEquals(2, hits.size)
        assertEquals("https://example.com/alpha", hits[0].url)
        assertEquals(Searxng.ENGINE_ID, hits[0].engine)
        assertTrue(hits[1].snippet.isNotBlank())
    }

    @Test
    fun searxngFailureFallsThroughToTavily() {
        val transport = SearchChainTransport(
            { request ->
                if (request.url.startsWith("https://searxng.test/")) {
                    HttpResponse(request.url, 500, "", error = "HTTP 500")
                } else {
                    HttpResponse(request.url, 404, "", error = "no route")
                }
            },
            { request, body ->
                assertTrue(request.url.startsWith(Tavily.ENDPOINT))
                assertTrue(request.headers["Authorization"]?.startsWith("Bearer ") == true)
                assertTrue(body.contains("\"query\""))
                HttpResponse(request.url, 200, tavilyJson, contentType = "application/json")
            }
        )
        val chain = SearchChain(
            transport, fallbackWithStub(stubTransport()),
            { "https://searxng.test/" }, { "tvly-test-token" }
        )
        val report = chain.search("هدفون", "fa", 8, 8, 12, true)
        assertEquals(1, report.hits.size)
        assertEquals(Tavily.ENGINE_ID, report.hits.first().engine)
        // Neither the built-in sweep nor any other engine was consulted.
        assertFalse(transport.requested.any { it.second.startsWith("https://stub.example/") })
    }

    @Test
    fun tavilyAnswersWhenSearxngIsDisabled() {
        val transport = SearchChainTransport(
            { request ->
                HttpResponse(request.url, 404, "", error = "no route")
            },
            { request, _ -> HttpResponse(request.url, 200, tavilyJson, contentType = "application/json") }
        )
        val chain = SearchChain(
            transport, fallbackWithStub(stubTransport()),
            { "" }, { "tvly-test-token" }
        )
        val report = chain.search("هدفون", "fa", 8, 8, 12, true)
        assertEquals(1, report.hits.size)
        assertEquals(Tavily.ENGINE_ID, report.hits.first().engine)
    }

    @Test
    fun bothRoutesEmptyFallsThroughToBuiltInSweep() {
        val transport = SearchChainTransport(
            { request ->
                when {
                    request.url.startsWith("https://searxng.test/") ->
                        HttpResponse(request.url, 200, """{"query":"q","number_of_results":0,"results":[]}""", contentType = "application/json")
                    request.url.startsWith("https://stub.example/") ->
                        HttpResponse(request.url, 200, stubHtml, contentType = "text/html; charset=utf-8")
                    else -> HttpResponse(request.url, 404, "", error = "no route")
                }
            },
            { request, _ ->
                HttpResponse(request.url, 200, """{"query":"q","results":[],"response_time":0.5}""", contentType = "application/json")
            }
        )
        val chain = SearchChain(
            transport, fallbackWithStub(transport),
            { "https://searxng.test/" }, { "tvly-test-token" }
        )
        val report = chain.search("هدفون", "fa", 8, 8, 12, true)
        assertTrue(report.hits.isNotEmpty())
        assertTrue(report.perEngine.containsKey("stub"))
    }

    @Test
    fun unconfiguredRoutesFallThroughToBuiltInSweep() {
        val transport = stubTransport()
        val chain = SearchChain(
            transport, fallbackWithStub(transport),
            { "" }, { "" }
        )
        val report = chain.search("هدفون", "fa", 8, 8, 12, true)
        assertTrue(report.hits.isNotEmpty())
        assertFalse(transport.requested.any { it.second.startsWith("https://searxng.test/") })
        assertFalse(transport.requested.any { it.second.startsWith("https://api.tavily.com/") })
    }

    @Test
    fun searchAllShortCircuitsThroughSearxng() {
        val transport = searxngTransport()
        val chain = SearchChain(
            transport, fallbackWithStub(transport),
            { "https://searxng.test/" }, { "" }
        )
        val report = chain.searchAll("هدفون", "fa", 10)
        assertTrue(report.hits.isNotEmpty())
        assertTrue(report.hits.all { it.engine == Searxng.ENGINE_ID })
    }

    @Test
    fun probeIncludesExternalRoutesBeforeTheSweep() {
        val transport = searxngTransport()
        val chain = SearchChain(
            transport, fallbackWithStub(transport),
            { "https://searxng.test/" }, { "tvly-test-token" }
        )
        // Return empty searxng/tavily so the stub engine also gets probed.
        val probes = chain.probe("هدفون", "fa", 3)
        assertTrue(probes.any { it.id == Searxng.ENGINE_ID })
        assertTrue(probes.any { it.id == Tavily.ENGINE_ID })
        assertTrue(probes.any { it.id == "stub" })
        assertEquals(Searxng.ENGINE_ID, probes.first().id)
    }

    @Test
    fun probeReportsUnconfiguredExternalsMissing() {
        val transport = stubTransport()
        val chain = SearchChain(
            transport, fallbackWithStub(transport),
            { "" }, { "" }
        )
        val probes = chain.probe("هدفون", "fa", 3)
        assertTrue(probes.none { it.id == Searxng.ENGINE_ID || it.id == Tavily.ENGINE_ID })
        assertTrue(probes.any { it.id == "stub" })
    }

    @Test
    fun searxngParseToleratesMissingResults() {
        assertTrue(Searxng.parse("""{"query":"q","number_of_results":0,"results":[]}""", 8).isEmpty())
        assertTrue(Searxng.parse("""{"unrelated":true}""", 8).isEmpty())
        assertTrue(Searxng.parse("""not json""", 8).isEmpty())
    }

    @Test
    fun tavilyParseToleratesMissingResults() {
        assertTrue(Tavily.parse("""{"query":"q","results":[]}""", 8).isEmpty())
        assertTrue(Tavily.parse("""{"results":[{"url":"not-a-url"}]}""", 8).isEmpty())
    }
}
