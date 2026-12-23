package ir.aai.hushyar.domain

import ir.aai.hushyar.core.Lang
import ir.aai.hushyar.core.LangDetect
import ir.aai.hushyar.core.Text
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * v0.19 — the order the user made mandatory: **search → find the answer → answer with analysis**.
 *
 * Until v0.18 the web was the *last* resort: listings, stored prices, memory, the case file and
 * stored knowledge could each answer before a single request was made, and the direct-model switch
 * skipped the web completely. Here the search is the first step of every question, and what was
 * stored earlier is demoted to two roles: extra evidence, and the fallback when the web is silent.
 *
 * Not questions, so not searched: a pure greeting ([isSmallTalk]), an order about the app's own
 * data ("save this", "make a backup"), arithmetic, and links the user handed over to be read.
 */
enum class AnswerStage(val fa: String) {
    SEARCH("۱ از ۳ — جستجو"),
    FIND("۲ از ۳ — پیدا کردن جواب در نتیجه‌ها"),
    ANALYSE("۳ از ۳ — تحلیل و نوشتن جواب")
}

class SearchFirst(
    private val tools: AgentTools,
    private val customDomain: DomainPack? = null,
    private val generator: LocalGenerator? = null,
    private val modelSpec: ModelSpec? = null,
    /** The user's own goal/environment text; it leads the analysis prompt, never the evidence. */
    private val directive: String = "",
    /** Answer from the result snippets of the one mandatory search, without opening pages. */
    private val quick: Boolean = false,
    private val onStage: (AnswerStage) -> Unit = {}
) {

    fun answer(question: String, forceFresh: Boolean = false): AgentOutcome {
        val langTag = if (LangDetect.detect(question) == Lang.EN) "en" else "fa"
        val command = CommandParser.parse(question)
        val ownData = command != null && command.kind != CommandKind.RESEARCH
        val handedLinks = UrlIngest.hasLinks(question) && UrlIngest.asksPrice(question)
        if (ownData || handedLinks) return agent(tools).run(question, allowWeb = true, forceFresh = forceFresh)

        val target = command?.payload?.takeIf { it.isNotBlank() } ?: question

        // ---- 1. search, always and first ----
        onStage(AnswerStage.SEARCH)
        val memo = SearchFirstTools(tools, prefetch = !quick)
        val report = runCatching { memo.webSearch(target, langTag) }.getOrElse { error ->
            SearchReport(target, emptyList(), failures = mapOf("transport" to (error.message ?: "?")))
        }
        val steps = mutableListOf(
            AgentStep(
                1, "اول جستجو؛ پیش از نگاه‌کردن به هر دادهٔ ذخیره‌شده", "search.first",
                mapOf("q" to target.take(120)),
                if (report.hits.isEmpty()) "بی‌نتیجه: " + failuresOf(report)
                else "${report.hits.size} نتیجه از ${routeOf(report.hits, langTag)}"
            )
        )

        // ---- 2. find the answer in what came back ----
        onStage(AnswerStage.FIND)
        val model = QuestionReader.read(target, langTag)
        val searched = report.hits.isNotEmpty()
        // Read before the finder runs: it stores what it learns, and that is not "known already".
        val before = if (searched) runCatching { tools.knowledgeAnswerable(target, 1) }.getOrDefault(emptyList()) else emptyList()
        val snippet = if (searched) SnippetAnswer.read(model, report.hits) else null
        var fromSnippet = false
        val found: AgentOutcome = if (quick && snippet != null) {
            fromSnippet = true
            AgentOutcome(snippet.toAnswer(langTag), emptyList(), emptyList())
        } else {
            memo.hideStored = searched
            var outcome = agent(memo).run(question, allowWeb = true, forceFresh = forceFresh && searched)
            // The web has no usable price today, but one was read earlier: say it, with its age.
            if (searched && !forceFresh && memo.hiddenRows > 0 && outcome.answer.missing.isNotEmpty() && !outcome.answer.refused) {
                memo.hideStored = false
                val older = agent(memo).run(question, allowWeb = true)
                if (!older.answer.refused && older.answer.missing.isEmpty()) outcome = older
            }
            if (outcome.answer.refused && snippet != null) {
                fromSnippet = true
                outcome.copy(answer = snippet.toAnswer(langTag))
            } else outcome
        }
        steps += found.steps.mapIndexed { i, s -> s.copy(index = i + 2) }

        // ---- 3. answer, with an analysis of the evidence ----
        val hits = report.hits.ifEmpty { memo.lastHits }
        if (found.answer.refused) {
            return found.copy(
                answer = found.answer.copy(trace = header(hits, langTag) + found.answer.trace), steps = steps
            )
        }
        onStage(AnswerStage.ANALYSE)
        val stored = if (memo.hideStored || fromSnippet) before else emptyList()
        val summary = SourceSummary.of(model, hits, snippet?.direct, langTag)
        val written = writeAnalysis(target, langTag, model, hits, found.answer, stored)
        steps += AgentStep(
            steps.size + 1, "تحلیل شاهدها و نوشتن جواب",
            if (written.text != null) "brain/local-model" else "brain/rules",
            mapOf("evidence" to hits.size.toString()), written.note
        )
        return found.copy(
            answer = compose(found.answer, written.text, summary, hits, model, stored, langTag, written.note, fromSnippet),
            steps = steps
        )
    }

    private fun agent(over: AgentTools) =
        Agent(over, { TemplatePhraser(it) }, customDomain = customDomain, generator = generator, modelSpec = modelSpec)

    private data class Written(val text: String?, val note: String)

    private fun writeAnalysis(
        target: String,
        langTag: String,
        model: QuestionModel,
        hits: List<WebHit>,
        found: Answer,
        stored: List<KnowledgeItem>
    ): Written {
        val engine = generator?.takeIf { it.ready } ?: return Written(null, "تحلیل: قاعده‌ای (مدل محلی روشن نیست)")
        val evidence = AnalysisPrompt.evidence(model, hits, stored)
        if (evidence.isBlank()) return Written(null, "تحلیل: قاعده‌ای (نتیجهٔ مرتبطی برای مدل نبود)")
        val spec = modelSpec ?: ModelCatalog.recommended
        val run = runCatching {
            engine.generate(AnalysisPrompt.build(spec.family, target, evidence, langTag, directive), AnalysisPrompt.MAX_TOKENS)
        }.getOrElse { LocalGeneration(error = it.message ?: "خطای مدل") }
        val raw = run.text ?: return Written(null, "تحلیل: قاعده‌ای (${run.error ?: "مدل خروجی نداد"})")
        val clean = AnalysisGuard.clean(raw, evidence, model, langTag, verified = "${found.text}\n${found.bullets.joinToString("\n")}")
        return if (clean == null) Written(null, "تحلیل: قاعده‌ای (نوشتهٔ مدل با شاهدها نمی‌خواند و کنار رفت)")
        else Written(clean, "تحلیل: مدل محلی «${spec.title}» در ${run.millis}ms")
    }

    private fun compose(
        found: Answer,
        written: String?,
        summary: String,
        hits: List<WebHit>,
        model: QuestionModel,
        stored: List<KnowledgeItem>,
        langTag: String,
        note: String,
        fromSnippet: Boolean
    ): Answer {
        val fa = langTag != "en"
        val label = if (fa) LABEL_FA else LABEL_EN
        val analysis = listOfNotNull(written, summary.takeIf { it.isNotBlank() }).joinToString(" ")
        // With a snippet-only finding the model's sentence *is* the answer; the quoted snippet stays
        // below it as the evidence. A verified finding always keeps the first line.
        val text = if (fromSnippet && written != null) "$written\n\n$label$summary".trim()
        else "${found.text}\n\n$label$analysis".trim()
        val bullets = buildList {
            if (fromSnippet && written != null) add(found.text)
            addAll(found.bullets)
            stored.firstOrNull()?.let {
                add((if (fa) "از قبل در دانش داشتم: " else "Already stored: ") + it.claim.take(200) + " (${it.domain.ifBlank { "دانش" }})")
            }
        }
        val used = AnalysisPrompt.pick(model, hits)
        return found.copy(
            text = text,
            bullets = bullets,
            citations = if (found.citations.isNotEmpty() && !fromSnippet) found.citations
            else (found.citations + used.map { Citation("", KnowledgeBank.draftHost(it.url).ifBlank { it.title }, it.url) })
                .distinctBy { it.label }.mapIndexed { i, c -> c.copy(ref = "S${i + 1}") },
            trace = header(hits, langTag) + note + found.trace
        )
    }

    private fun header(hits: List<WebHit>, langTag: String): List<String> = listOf(
        ENGINE_LINE + routeOf(hits, langTag),
        "روال این جواب: ۱. جستجو ← ۲. پیدا کردن جواب ← ۳. تحلیل"
    )

    private fun routeOf(hits: List<WebHit>, langTag: String): String {
        val engines = hits.map { it.engine }.filter { it.isNotBlank() }.distinct()
        if (engines.isEmpty()) return if (langTag == "en") "none answered" else "هیچ‌کدام پاسخ نداد"
        return SearchChain.routeName(engines) ?: "${SearchChain.BUILT_IN} (${engines.take(3).joinToString("، ")})"
    }

    private fun failuresOf(report: SearchReport): String =
        report.failures.entries.take(3).joinToString("؛ ") { "${it.key}: ${it.value}" }.ifBlank { "هیچ موتوری نتیجه نداد" }

    companion object {
        const val LABEL_FA = "تحلیل: "
        const val LABEL_EN = "Analysis: "

        /** Trace line the answer card reads to name the engine; saved with the answer. */
        const val ENGINE_LINE = "موتور جستجوی این جواب: "

        fun engineOf(answer: Answer): String? =
            answer.trace.firstOrNull { it.startsWith(ENGINE_LINE) }?.removePrefix(ENGINE_LINE)

        /** The analysis part of a composed answer, for callers that replace its first line. */
        fun analysisOf(answer: Answer): String? = listOf(LABEL_FA, LABEL_EN)
            .firstNotNullOfOrNull { label ->
                answer.text.substringAfter("\n\n$label", "").takeIf { it.isNotBlank() }?.let { label + it }
            }

        private val SMALL_TALK = setOf(
            "سلام", "درود", "خوبی", "خوبید", "خوب", "هستی", "چطوری", "چطورید", "چطوره", "حالت", "حال", "شما",
            "وقت", "بخیر", "صبح", "ظهر", "عصر", "شب", "روز", "ممنون", "ممنونم", "مرسی", "تشکر", "متشکرم", "سپاس",
            "خسته", "نباشی", "نباشید", "دستت", "درد", "نکنه", "خداحافظ", "خدانگهدار", "بای", "فعلا", "خیلی", "عزیز",
            "هوشیار", "جان", "hello", "hi", "hey", "thanks", "thank", "you", "good", "morning", "evening", "night", "bye"
        )
        private val SMALL_TALK_CORE = setOf(
            "سلام", "درود", "خوبی", "خوبید", "چطوری", "چطورید", "بخیر", "ممنون", "ممنونم", "مرسی", "تشکر", "متشکرم",
            "سپاس", "نباشی", "نباشید", "نکنه", "خداحافظ", "خدانگهدار", "بای", "hello", "hi", "hey", "thanks", "thank", "bye"
        )

        /**
         * Only words of courtesy, nothing asked. The older rule — starts with "سلام" and is short —
         * also swallowed «سلام پایتخت ایران کجاست», which is a question and must be searched.
         */
        fun isSmallTalk(text: String): Boolean {
            val tokens = Text.tokens(text)
            return tokens.isNotEmpty() && tokens.size <= 7 &&
                tokens.all { it in SMALL_TALK } && tokens.any { it in SMALL_TALK_CORE }
        }
    }
}

/**
 * The agent's tools during one search-first answer.
 *
 * Two jobs. A search or page already fetched for this question is not fetched twice. And while
 * [hideStored] is on, old answers are invisible, so the finder can only use what the web said now;
 * a value stored *during* this run (its topic is in [touched]) is visible, because the brains save
 * a price and then read it back.
 */
internal class SearchFirstTools(
    private val real: AgentTools,
    /** Open the best results at once, so a site that never answers does not delay the others. */
    private val prefetch: Boolean = true,
    private val pageWaitMillis: Long = 10_000L
) : AgentTools by real {


    var hideStored = false
    var hiddenRows = 0
        private set
    var lastHits: List<WebHit> = emptyList()
        private set

    private val touched = mutableSetOf<String>()
    private val reports = HashMap<String, SearchReport>()
    private val pages = HashMap<String, Future<ExtractedPage?>>()
    private val gaveUp = mutableSetOf<String>()

    /** Waiting time left for pages in this whole answer, whichever brain asks for them. */
    private var waitLeft = runCatching { real.researchBudget().maxMillis }.getOrDefault(55_000L)

    private fun key(query: String, langTag: String) =
        langTag + "|" + Text.normalize(query).trim().trimEnd('?', '؟', '.')

    override fun webSearch(query: String, langTag: String): SearchReport {
        reports[key(query, langTag)]?.let { return it }
        val report = real.webSearch(query, langTag)
        if (report.hits.isNotEmpty()) {
            reports[key(query, langTag)] = report
            lastHits = report.hits
            if (prefetch) report.hits.take(PREFETCH).forEach { open(it.url, langTag) }
        }
        return report
    }

    private fun open(url: String, langTag: String): Future<ExtractedPage?> = pages.getOrPut(url) {
        POOL.submit(Callable { runCatching { real.fetchPage(url, langTag) }.getOrNull() })
    }

    /**
     * Measured: from outside Iran several shops accept the connection and never answer. One after
     * another, at 18 s each, they made a single answer take 160 s.
     */
    override fun fetchPage(url: String, langTag: String): ExtractedPage? {
        val known = pages[url]
        if (known == null && waitLeft <= 0) return null
        val page = known ?: open(url, langTag)
        if (!page.isDone && (url in gaveUp || waitLeft <= 0)) return null
        val started = System.nanoTime()
        return try {
            page.get(minOf(pageWaitMillis, waitLeft.coerceAtLeast(1L)), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            gaveUp += url
            null
        } finally {
            waitLeft -= (System.nanoTime() - started) / 1_000_000
        }
    }

    override fun catalog(): Catalog {
        val catalog = real.catalog()
        if (!hideStored) return catalog
        // Listings harvested from earlier searches are yesterday's web, not the user's own data.
        val own = catalog.listings.filterNot { it.source.startsWith("وب:") }
        if (own.size == catalog.listings.size) return catalog
        return Catalog(catalog.pack, own, if (own.isEmpty()) emptyList() else Resolver.group(own, catalog.pack.priceRules))
    }

    override fun knowledgeAnswerable(question: String, limit: Int): List<KnowledgeItem> =
        if (hideStored) emptyList() else real.knowledgeAnswerable(question, limit)

    override fun knowledgeAll(limit: Int): List<KnowledgeItem> {
        val all = real.knowledgeAll(limit)
        if (!hideStored) return all
        // The row stays (its topic is how a user-defined product is recognised); only its role as a
        // stored *price* is taken away.
        return all.map { item ->
            val price = item.attribute == MaterialBrain.PRICE_ATTRIBUTE || item.attribute == Facts.ATTRIBUTE_PREFIX + "price"
            if (price && item.topic !in touched) {
                hiddenRows++
                item.copy(attribute = "")
            } else item
        }
    }

    override fun knowledgeStore(item: KnowledgeItem): KnowledgeResult {
        touched += item.topic
        return real.knowledgeStore(item)
    }

    override fun caseFind(model: QuestionModel, question: String): QaCase? =
        if (hideStored) null else real.caseFind(model, question)

    /** What the user told us about *themselves* is not on the web; everything else must come from it. */
    override fun memorySearch(query: String, limit: Int): List<MemoryHit> =
        if (hideStored && Text.tokens(query).none { it in PERSONAL }) emptyList() else real.memorySearch(query, limit)

    private companion object {
        const val PREFETCH = 3
        val POOL: ExecutorService = Executors.newCachedThreadPool { work ->
            Thread(work, "page-reader").apply { isDaemon = true }
        }
        val PERSONAL = setOf(
            "من", "خودم", "منو", "یادت", "یادته", "گفتم", "گفته", "بودم", "دارم", "اسمم", "بودجهام", "بودجه‌ام",
            "ترجیح", "my", "me", "mine", "i", "remember"
        )
    }
}

/** The nearest answer inside the result snippets, when no opened page gave one. */
internal data class SnippetAnswer(val sentence: String, val direct: String?, val hit: WebHit) {

    fun toAnswer(langTag: String): Answer {
        val host = KnowledgeBank.draftHost(hit.url)
        val short = direct?.takeIf { it.length <= 60 && it.length < sentence.length }
        return Answer(
            intent = "web.snippet",
            text = if (langTag == "en") {
                (if (short != null) "$short — " else "") + "from the search results: “$sentence” ($host)"
            } else {
                (if (short != null) "پاسخ: $short — " else "") + "در نتیجه‌های جستجو: «$sentence» ($host)"
            },
            citations = listOf(Citation("S1", host.ifBlank { hit.title }, hit.url)),
            confidence = if (direct != null) 0.55 else 0.42,
            lang = langTag
        )
    }

    companion object {
        fun read(model: QuestionModel, hits: List<WebHit>): SnippetAnswer? {
            val usable = hits.filter { it.snippet.isNotBlank() && !InjectionGuard.isHostile(it.title + " " + it.snippet) }
            val pages = usable.map { ExtractedPage(it.url, it.title, it.snippet) }
            val ranked = AnswerFocus.rank(model, pages)
            val best = ranked.firstOrNull() ?: return null
            // "About the subject" is generous for one-word overlap; a quoted answer needs more.
            if (best.subjectCoverage < 0.5) return null
            val hit = usable.first { it.url == best.evidence.page.url }
            return SnippetAnswer(best.evidence.sentence.trim().take(280), best.slot?.text?.trim(), hit)
        }
    }
}

/**
 * The part of the analysis that needs no model: how many sources, do they agree, how far apart are
 * the prices, and what follows from that. Every number in it is read from the results.
 */
internal object SourceSummary {

    private const val NUM = "[0-9\u06F0-\u06F9\u0660-\u0669][0-9\u06F0-\u06F9\u0660-\u0669.,\u066B\u066C\u060C]*"
    private val PRICE = Regex("($NUM)(?:\\s*(?:تا|الی|-|–)\\s*($NUM))?\\s*(هزار|میلیون|میلیارد)?\\s*(تومان|تومن|ریال)")

    fun prices(text: String): List<Long> = PRICE.findAll(text).flatMap { m ->
        val scale = when (m.groupValues[3]) { "هزار" -> 1e3; "میلیون" -> 1e6; "میلیارد" -> 1e9; else -> 1.0 }
        val unit = if (m.groupValues[4] == "ریال") 0.1 else 1.0
        listOf(m.groupValues[1], m.groupValues[2]).filter { it.isNotBlank() }
            .mapNotNull { amount(it) }.map { (it * scale * unit).toLong() }.asSequence()
    }.filter { it >= 100 }.toList()

    /** "37.350" on an Iranian price page is thirty-seven thousand, not thirty-seven. */
    private fun amount(raw: String): Double? {
        val canonical = Text.asciiDigits(raw).trim('.', ',', '،', '٬', '٫').replace(Regex("[,،٬]"), "").replace('٫', '.')
        val plain = if (Regex("\\d{1,3}(\\.\\d{3})+").matches(canonical)) canonical.replace(".", "") else canonical
        return plain.toDoubleOrNull()
    }

    fun of(model: QuestionModel, hits: List<WebHit>, direct: String?, langTag: String): String {
        val fa = langTag != "en"
        val related = hits.filter { model.aboutSubject(it.title + " " + it.snippet) }
        fun host(hit: WebHit) = KnowledgeBank.draftHost(hit.url)
        val hosts = related.map(::host).filter { it.isNotBlank() }.distinct()
        if (hosts.isEmpty()) {
            return if (fa) "نتیجهٔ تازه‌ای از وب برای مقایسه نبود، پس به‌روز بودن این جواب تأیید نشده است."
            else "No fresh web result was available to compare with, so this answer is not confirmed as current."
        }
        val n = Text.num(hosts.size.toLong())
        if (model.ask == AskType.PRICE) {
            val byHost = related.map { host(it) to prices(it.title + " " + it.snippet) }.filter { it.second.isNotEmpty() }
            val all = byHost.flatMap { it.second }
            val sites = byHost.map { it.first }.distinct()
            if (all.isEmpty()) {
                return if (fa) "$n سایت مرتبط بررسی شد ولی در خلاصهٔ هیچ‌کدام قیمت همراه با واحد نبود؛ برای عدد دقیق باید صفحهٔ فروشنده دیده شود."
                else "${hosts.size} related sites were checked but none states a price with its unit."
            }
            val low = all.min()
            val high = all.max()
            if (sites.size == 1) {
                return if (fa) "از $n سایت مرتبط فقط ${sites[0]} قیمت با واحد نوشته (${range(low, high)})؛ با یک منبع نمی‌شود مطمئن بود، پیش از خرید قیمت را از فروشنده بپرس."
                else "Only ${sites[0]} states a price with its unit; one source is not enough to be sure."
            }
            if (!fa) return "${sites.size} sites state prices from $low to $high toman" +
                if (high > low * 1.5) "; the gap is large, so unit, brand or date probably differ." else "; they are close to each other."
            val spread = "${Text.num(sites.size.toLong())} سایت قیمت نوشته‌اند: ${range(low, high)}. "
            val middle = byHost.groupBy({ it.first }, { it.second }).values.map { it.flatten().sorted() }
                .map { it[it.size / 2] }.sorted().let { it[it.size / 2] }
            // With two sites "the middle" is just one of them; it says something from three on.
            val centre = if (sites.size >= 3) "عدد میانه نزدیک ${Text.num(middle)} تومان است. " else ""
            return spread + if (high > low * 1.5) {
                centre + "فاصله زیاد است، پس به احتمال زیاد واحد، برند، اندازه یا تاریخ قیمت‌ها یکی نیست؛ پیش از خرید همین چهار مورد را روشن کن."
            } else {
                "قیمت‌ها به هم نزدیک‌اند، پس این بازه برای تصمیم قابل اتکاست."
            }
        }
        val short = direct?.takeIf { it.length <= 60 }?.let(Text::normalize)
        val same = if (short.isNullOrBlank()) 0 else
            related.filter { Text.normalize(it.title + " " + it.snippet).contains(short) }.map(::host).distinct().size
        return when {
            same >= 2 && fa -> "${Text.num(same.toLong())} سایت از $n سایت مرتبط همین جواب را نوشته‌اند، پس قابل اتکاست."
            same >= 2 -> "$same of ${hosts.size} related sites state the same answer."
            hosts.size >= 3 && fa -> "$n سایت مستقل دربارهٔ همین موضوع بررسی شد (${hosts.take(3).joinToString("، ")})."
            hosts.size >= 3 -> "${hosts.size} independent sites cover this topic (${hosts.take(3).joinToString(", ")})."
            fa -> "فقط $n سایت مرتبط پیدا شد (${hosts.joinToString("، ")})؛ با این تعداد، جواب را قطعی نگیر."
            else -> "Only ${hosts.size} related site(s) were found; do not treat this as final."
        }
    }

    private fun range(low: Long, high: Long): String =
        if (low == high) "${Text.num(low)} تومان" else "از ${Text.num(low)} تا ${Text.num(high)} تومان"
}

/**
 * The prompt of the analysis step.
 *
 * Measured on the real Qwen3-0.6B Q4_K_M with live EdgeSearch results: a worked example made it
 * *copy the example* (a question about Finland was answered with the price of cement), and a long
 * instruction made it repeat the instruction. This short, example-free form was the one that
 * answered from the results on every test question.
 */
internal object AnalysisPrompt {

    const val MAX_TOKENS = 200
    private const val MAX_SOURCES = 4
    private const val MAX_CHARS = 240
    private const val MAX_DIRECTIVE = 300

    /** The results that are really about the question, best first, one per site. */
    fun pick(model: QuestionModel, hits: List<WebHit>): List<WebHit> = hits
        .filter { !InjectionGuard.isHostile(it.title + " " + it.snippet) }
        .map { it to model.subjectCoverage(it.title + " " + it.snippet) }
        .filter { it.second >= 0.5 }
        .sortedWith(
            compareByDescending<Pair<WebHit, Double>> { it.first.snippet.isNotBlank() }
                .thenByDescending { model.ask == AskType.PRICE && SourceSummary.prices(it.first.snippet).isNotEmpty() }
                .thenByDescending { it.second }
                .thenBy { it.first.rank }
        )
        .map { it.first }
        .distinctBy { KnowledgeBank.draftHost(it.url) }
        .take(MAX_SOURCES)

    fun evidence(model: QuestionModel, hits: List<WebHit>, stored: List<KnowledgeItem>): String = buildList {
        pick(model, hits).forEachIndexed { i, hit ->
            add("[${i + 1}] ${hit.title.take(90)} — ${hit.snippet.take(MAX_CHARS)}")
        }
        stored.firstOrNull()?.let { add("[${size + 1}] ${it.claim.take(MAX_CHARS)}") }
    }.joinToString("\n")

    fun build(family: String, question: String, evidence: String, langTag: String, directive: String): String {
        val q = question.trim().take(300)
        val system: String
        val user: String
        if (langTag == "en") {
            system = "You are an analyst. You answer the user's question only from the search results. You write short and plain."
            user = "Question: $q\n\nSearch results:\n$evidence\n\n" +
                "From these results, answer \"$q\" in three short sentences and state your own conclusion. Plain text only."
        } else {
            system = "تو یک تحلیل‌گر فارسی‌زبان هستی. پرسش کاربر را فقط با نتیجه‌های جستجو جواب می‌دهی. کوتاه و ساده می‌نویسی."
            user = "پرسش: $q\n\nنتیجه‌های جستجو:\n$evidence\n\n" +
                "با توجه به این نتیجه‌ها، جواب پرسش «$q» را در سه جملهٔ کوتاه فارسی بنویس و نتیجه‌گیری خودت را بگو. فقط متن ساده."
        }
        val lead = directive.trim().take(MAX_DIRECTIVE)
        return LocalPrompt.chat(family, if (lead.isEmpty()) system else "$lead\n\n$system", user)
    }
}

/**
 * Reads the model's analysis sentence by sentence and keeps only what the evidence can carry.
 *
 * [Grounding.check] judges a one-line rewrite as a whole; an analysis has several sentences, and
 * one invented number should cost that sentence, not the other two.
 */
internal object AnalysisGuard {

    private const val MAX_CHARS = 700
    private val LABEL = Regex(
        "^(?:جواب و تحلیل|جواب مستقیم|جواب در یک بند|جواب|پاسخ|نتیجه‌?\\s?گیری|جمع‌?\\s?بندی|نتیجه|تحلیل|دلیل|توضیح|منابع|" +
            "answer|conclusion|analysis|sources)\\s*[:：]\\s*", RegexOption.IGNORE_CASE
    )
    private val ENUMERATOR = Regex("^\\s*(?:[-*•–]+|[0-9\u06F0-\u06F9]{1,2}[.)\\-])\\s+")
    private val REFERENCE = Regex("\\[\\s*[0-9\u06F0-\u06F9]+\\s*]")
    private val URL = Regex("(?i)https?://|www\\.")
    private val SPLIT = Regex("(?<=[.!؟?])\\s+")
    private val APOLOGY = Regex("(?i)به عنوان (?:یک )?(?:مدل|هوش)|as an ai|متأسفم|متاسفم|i'm sorry")

    /** Words an analysis may use although no source printed them. */
    private val ANALYST_WORDS = setOf(
        "نتیجه", "نتیجهها", "منبع", "منابع", "سایت", "بنابراین", "پس", "اختلاف", "دارند", "دارد", "یکسان", "نشان", "میدهد",
        "میدهند", "گفته", "نوشته", "احتمالا", "بیشتر", "کمتر", "مختلف", "جستجو", "اساس", "توجه", "بهتر", "مهم", "همه", "برخی"
    )

    /** The usable analysis, or null when nothing the model wrote survives. */
    fun clean(raw: String, evidence: String, model: QuestionModel, langTag: String, verified: String = ""): String? {
        val question = model.text
        val body = LocalPrompt.stripThinking(raw).replace("**", "").replace("`", "").replace(Regex("(?m)^#+\\s*"), "")
        val allowed = supportedNumbers(evidence, model) + Grounding.numbers(verified) + Grounding.numbers(question)
        val known = Text.contentTokens("$evidence $verified $question").toSet()
        val asked = Text.normalize(question).trim().trimEnd('?', '؟', '.', ':')
        val kept = mutableListOf<String>()
        for (line in body.lines()) {
            var rest = ENUMERATOR.replace(line.trim(), "")
            rest = LABEL.replace(rest, "")
            rest = REFERENCE.replace(rest, "").replace(Regex("\\s+"), " ").trim()
            if (rest.isEmpty()) continue
            for (piece in rest.split(SPLIT)) {
                val sentence = piece.trim().trim('"', '«', '»', ' ')
                if (acceptable(sentence, asked, allowed, known, langTag) && !repeats(sentence, kept)) kept += sentence
            }
        }
        // A budget that ran out leaves half a sentence at the end; half a thought is not analysis.
        if (kept.size > 1 && raw.length > 300 && kept.last().last() !in ".!") kept.removeAt(kept.lastIndex)
        val text = kept.joinToString(" ") { if (it.last() in ".!") it else "$it." }
        if (text.isBlank()) return null
        if (langTag != "en" && !Text.isPersian(text)) return null
        if (text.length <= MAX_CHARS) return text
        return text.take(MAX_CHARS).substringBeforeLast('.', "").takeIf { it.isNotBlank() }?.plus(".")
    }

    /**
     * Numbers an analysis may repeat: those from a source sentence that is about the question.
     *
     * "The number exists in the results" was not enough. Asked for the highest mountain of Iran, the
     * real 0.6B model gave Damavand the heights of K2 and Everest — both present in one snippet, in
     * a sentence about other mountains. A price often stands in a sentence that does not repeat the
     * product, so there the result's title may name it.
     */
    private fun supportedNumbers(evidence: String, model: QuestionModel): Set<String> =
        evidence.lines().flatMap { line ->
            val byTitle = model.ask == AskType.PRICE && model.subjectCoverage(line) > 0.99
            // The title is its own piece: "highest mountains of Iran — Everest is 8848 m" is not about Iran.
            line.split(" — ").flatMap { it.split(SPLIT) }.filter { byTitle || model.subjectCoverage(it) > 0.99 }.flatMap { Grounding.numbers(it) }
        }.toSet()

    private fun acceptable(
        sentence: String, asked: String, allowed: Set<String>, known: Set<String>, langTag: String
    ): Boolean {
        if (sentence.length < 3 || sentence.endsWith('؟') || sentence.endsWith('?')) return false
        if (sentence.endsWith(':') || URL.containsMatchIn(sentence) || APOLOGY.containsMatchIn(sentence)) return false
        if (Text.normalize(sentence).trimEnd('.', ':') == asked) return false
        if (Grounding.numbers(sentence).any { it !in allowed }) return false
        val words = Text.contentTokens(sentence)
        if (words.isEmpty()) return false
        val carried = words.count { word ->
            word in known || word in ANALYST_WORDS ||
                (word.length >= 5 && known.any { it.length >= 4 && (it.startsWith(word.take(4)) || word.startsWith(it)) })
        }
        return carried >= words.size * (if (langTag == "en") 0.45 else 0.5)
    }

    private fun repeats(sentence: String, kept: List<String>): Boolean {
        val words = Text.contentTokens(sentence).toSet()
        return kept.any { other ->
            val seen = Text.contentTokens(other).toSet()
            words.isNotEmpty() && words.count { it in seen } >= words.size * 0.9
        }
    }
}
