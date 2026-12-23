package ir.aai.hushyar

import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpResponse
import ir.aai.hushyar.core.HttpTransport
import ir.aai.hushyar.domain.EdgeSearch
import ir.aai.hushyar.domain.EngineSpec
import ir.aai.hushyar.domain.SearchChain
import ir.aai.hushyar.domain.SearchCore
import ir.aai.hushyar.domain.SearchRouteEvent
import ir.aai.hushyar.domain.SearchRouteState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.19 — the default route, checked against two responses recorded from the live worker. */
class EdgeSearchTest {

    private fun fixture(name: String): String =
        javaClass.getResourceAsStream("/serp/$name")!!.readBytes().toString(Charsets.UTF_8)

    private class Recorder(val answer: (String) -> HttpResponse) : HttpTransport {
        val urls = mutableListOf<String>()
        override fun get(request: HttpRequest): HttpResponse {
            urls += request.url
            return answer(request.url)
        }
        override fun post(request: HttpRequest, body: String) = HttpResponse(request.url, 0, "", error = "no post")
    }

    private val stub = EngineSpec("stub", "Stub", "https://stub.example/search?q={q}", listOf("stub.example"), friction = 1)
    private val stubHtml = """<html><body>
        <a href="https://example.com/article-one">بررسی جامع گوشی سامسونگ با قیمت و گارانتی</a>
        </body></html>"""

    private fun chain(http: HttpTransport, edge: String, searx: String = "") =
        SearchChain(http, SearchCore(http, listOf(stub), pacing = 0L), { searx }, { "" }, { edge })

    @Test
    fun theRealResponseIsReadAlthoughItIsMarkedPartial() {
        val body = fixture("edgesearch-capital-fa.json")
        assertTrue("the recorded response is a partial one", body.contains("\"partial\":true"))
        val hits = EdgeSearch.parse(body, 12)
        assertEquals(12, hits.size)
        assertTrue(hits.all { it.url.startsWith("http") && it.title.isNotBlank() && it.engine == EdgeSearch.ENGINE_ID })
        assertTrue(hits.any { it.snippet.contains("هلسینکی") || it.title.contains("هلسینکی") })
    }

    @Test
    fun homePageAndFullApiAddressAreTheSameEndpoint() {
        val api = "https://edgesearch-test-23568913.qwen-rag.workers.dev/api/v1/search"
        assertEquals(api, EdgeSearch.endpoint(EdgeSearch.DEFAULT_URL))
        assertEquals(api, EdgeSearch.endpoint("$api?q=iran"))
    }

    @Test
    fun edgeSearchIsAskedFirstAndNothingElseWhenItAnswers() {
        val http = Recorder { HttpResponse(it, 200, fixture("edgesearch-price-fa.json"), contentType = "application/json") }
        val events = mutableListOf<SearchRouteEvent>()
        val chain = chain(http, EdgeSearch.DEFAULT_URL, searx = "https://searxng.test").also { it.onRoute = events::add }

        val report = chain.search("قیمت میلگرد ۱۴")

        assertEquals(1, http.urls.size)
        assertTrue(http.urls[0].contains("/api/v1/search?q=%D9%82"))
        assertFalse("a space must not travel as +", http.urls[0].contains("+"))
        assertEquals(setOf(EdgeSearch.ENGINE_ID), report.perEngine.keys)
        assertEquals(listOf(SearchRouteState.TRYING, SearchRouteState.ANSWERED), events.map { it.state })
        assertTrue(events.all { it.route == "EdgeSearch" })
    }

    @Test
    fun aDeadWorkerFallsThroughAndTheReasonIsKept() {
        val http = Recorder {
            if (it.contains("stub.example")) HttpResponse(it, 200, stubHtml, contentType = "text/html")
            else HttpResponse(it, 502, "")
        }
        val events = mutableListOf<SearchRouteEvent>()
        val chain = chain(http, EdgeSearch.DEFAULT_URL).also { it.onRoute = events::add }

        val report = chain.search("گوشی سامسونگ")

        assertTrue(report.hits.isNotEmpty())
        assertEquals("HTTP 502", report.failures[EdgeSearch.ENGINE_ID])
        assertTrue(events.any { it.route == "EdgeSearch" && it.state == SearchRouteState.FAILED })
        assertTrue(events.any { it.route.startsWith(SearchChain.BUILT_IN) })
    }

    @Test
    fun anEmptyAddressSwitchesTheRouteOff() {
        val http = Recorder { HttpResponse(it, 200, stubHtml, contentType = "text/html") }
        chain(http, "").search("گوشی سامسونگ")
        assertTrue(http.urls.none { it.contains("/api/v1/search") })
    }

    /** Before the fix a source added by the user was silently skipped once route 1 answered. */
    @Test
    fun theUsersOwnSourceIsStillAskedWhenEdgeSearchAnswers() {
        val http = Recorder {
            if (it.contains("mine.example")) HttpResponse(it, 200, stubHtml, contentType = "text/html")
            else HttpResponse(it, 200, fixture("edgesearch-price-fa.json"), contentType = "application/json")
        }
        val chain = chain(http, EdgeSearch.DEFAULT_URL)
        chain.extraEngines = listOf(EngineSpec("mine", "Mine", "https://mine.example/?q={q}", listOf("mine.example"), friction = 0))
        chain.search("گوشی سامسونگ")
        assertTrue(http.urls.any { it.contains("mine.example") })
    }
}
