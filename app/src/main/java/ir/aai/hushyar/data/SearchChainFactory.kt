package ir.aai.hushyar.data

import ir.aai.hushyar.domain.Engines
import ir.aai.hushyar.domain.SearchChain
import ir.aai.hushyar.domain.SearchCore

/**
 * The one place a search is wired. The chain reads the user's SEARXNG URL live from the
 * preferences (null = never chosen → the default public instance; "" = disabled) and the
 * Tavily token from the Keystore-sealed store. The built-in sweep always remains as the
 * final fallback.
 */
object SearchChainFactory {

    const val KEY_SEARXNG_URL = "search.searxng_url"

    fun of(repos: Repos, store: Store): SearchChain {
        val fallback = SearchCore(HttpUrlTransport(), engines = Engines.all)
        val chain = SearchChain(
            HttpUrlTransport(),
            fallback,
            {
                when (val stored = repos.preference(KEY_SEARXNG_URL)) {
                    null -> SearchChain.DEFAULT_SEARXNG_URL
                    else -> stored
                }
            },
            { store.tavily.readToken() }
        )
        return chain
    }

    /** The same routing for a background/proactive pass: user sources included. */
    fun ofWithSources(repos: Repos, store: Store): SearchChain {
        val chain = of(repos, store)
        val sources = runCatching { Engines.SourcesCodec.decode(repos.preference("search.sources")) }
            .getOrDefault(emptyList())
        chain.extraEngines = sources.filter { it.valid() }.map { it.asEngine() }
        return chain
    }
}
