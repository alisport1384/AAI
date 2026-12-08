package ir.aai.hushyar.data

import android.net.Uri
import ir.aai.hushyar.BuildConfig
import ir.aai.hushyar.core.Jalali
import ir.aai.hushyar.core.Text
import ir.aai.hushyar.domain.AgentTools
import ir.aai.hushyar.domain.Backup
import ir.aai.hushyar.domain.Catalog
import ir.aai.hushyar.domain.CaseStore
import ir.aai.hushyar.domain.EngineProbe
import ir.aai.hushyar.domain.DomainStat
import ir.aai.hushyar.domain.DomainTrust
import ir.aai.hushyar.domain.Evidence
import ir.aai.hushyar.domain.DeepStudy
import ir.aai.hushyar.domain.LocalBrain
import ir.aai.hushyar.domain.PlanBuilder
import ir.aai.hushyar.domain.StudyBudget
import ir.aai.hushyar.domain.StudyOutcome
import ir.aai.hushyar.domain.PlanProgress
import ir.aai.hushyar.domain.PlayEntry
import ir.aai.hushyar.domain.Playbook
import ir.aai.hushyar.domain.ProactiveBudget
import ir.aai.hushyar.domain.QaCase
import ir.aai.hushyar.domain.QuestionModel
import ir.aai.hushyar.domain.ResearchPlan
import ir.aai.hushyar.domain.ExtractedPage
import ir.aai.hushyar.domain.KnowledgeItem
import ir.aai.hushyar.domain.KnowledgeResult
import ir.aai.hushyar.domain.Listing
import ir.aai.hushyar.domain.LogEvent
import ir.aai.hushyar.domain.MarketPack
import ir.aai.hushyar.domain.Markdown
import ir.aai.hushyar.domain.MemoryBank
import ir.aai.hushyar.domain.MemoryHit
import ir.aai.hushyar.domain.MemoryItem
import ir.aai.hushyar.domain.ResearchBudget
import ir.aai.hushyar.domain.Resolver
import ir.aai.hushyar.domain.SearchCore
import ir.aai.hushyar.domain.SearchReport
import java.io.File

/**
 * Concrete wiring of the agent's tool port onto SQLite + files + HTTP. Kept thin on purpose:
 * all policy lives in `domain/`, so the app layer stays replaceable and testable.
 */
class AndroidTools(
    private val repos: Repos,
    private val store: Store,
    private val search: SearchCore,
    private val appVersion: String = BuildConfig.VERSION_NAME
) : AgentTools {

    private var lastBackup: File? = null

    /**
     * v0.8 — the deep-study loop wired to the real world: every engine (not the cheap eight),
     * real pages, real knowledge store. The local model, when installed, plans facets and labels
     * layers; without it the deterministic planner does the same job more plainly.
     */
    fun deepStudy(
        topic: String,
        langTag: String,
        budget: StudyBudget = StudyBudget(),
        brain: LocalBrain? = null
    ): StudyOutcome {
        val study = DeepStudy(
            search = { query, lang -> search.searchAll(query, lang) },
            fetch = { url, lang -> fetchPage(url, lang) },
            store = { item -> knowledgeStore(item) },
            existing = { t -> repos.knowledgeAll(500).filter { it.topic == t } },
            brain = brain
        )
        val outcome = study.study(topic, langTag, budget)
        repos.log("study", "agent", "یادگیری عمیق: ${outcome.learned.size} نکته", outcome.summary)
        repos.audit("agent", "study.run", topic.take(120), "coverage=${outcome.coverage} stop=${outcome.stop}")
        return outcome
    }

    override fun now(): Long = System.currentTimeMillis()

    override fun catalog(): Catalog {
        val pack = repos.activePack() ?: EMPTY_PACK
        val listings = repos.listings()
        val products = if (pack.id == EMPTY_PACK.id) emptyList() else Resolver.group(listings, pack.priceRules)
        return Catalog(pack, listings, products)
    }

    override fun memoryWrite(kind: String, text: String, source: String): MemoryItem {
        val pack = repos.activePack()
        // An explicitly stated goal is a goal even when it names a budget ("زیر ۲۰ میلیون"), which
        // the classifier would otherwise file under «بودجه». The plan is built from goals, so the
        // category must not depend on which keyword the sentence happens to contain.
        val category = if (kind == "goal") MemoryBank.CAT_GOAL else MemoryBank.classify(text, pack)
        val tags = MemoryBank.tags(text, pack)
        val importance = MemoryBank.importance(text, explicit = source == "user", pack = pack)
        val probe = MemoryItem(
            id = "probe",
            kind = kind,
            text = text,
            createdAt = now(),
            category = category,
            tags = tags,
            importance = importance,
            source = source
        )
        val twin = MemoryBank.duplicateOf(probe, repos.memoryAll(600))
        if (twin != null) {
            val merged = twin.copy(
                importance = maxOf(twin.importance, importance),
                tags = (twin.tags + tags).distinct().take(14),
                useCount = twin.useCount + 1,
                lastUsedAt = now()
            )
            repos.updateMemory(merged)
            repos.log("memory", "agent", "ادغام با یادسپاری موجود", merged.id)
            return merged
        }
        val written = repos.addMemory(kind, text, category, tags, importance, source)
        repos.log("memory", "agent", "یادسپاری جدید: $category", text.take(200))
        return written
    }

    override fun memorySearch(query: String, limit: Int): List<MemoryHit> =
        MemoryBank.rank(query, repos.memoryAll(800), now(), limit)

    override fun memoryAll(limit: Int): List<MemoryItem> = repos.memoryAll(limit)

    override fun memoryDelete(id: String): Boolean {
        val removed = repos.deleteMemory(id)
        if (removed) repos.log("memory", "agent", "حذف یادسپاری", id)
        return removed
    }

    override fun memoryTouch(ids: List<String>) = repos.touchMemory(ids)

    // ---------- knowledge store ----------

    override fun knowledgeAnswerable(question: String, limit: Int): List<KnowledgeItem> =
        repos.knowledgeAnswerable(question, now(), limit)

    override fun knowledgeAll(limit: Int): List<KnowledgeItem> = repos.knowledgeAll(limit)

    override fun knowledgeStale(limit: Int): List<KnowledgeItem> = repos.knowledgeStale(now(), limit)

    override fun knowledgeStore(item: KnowledgeItem): KnowledgeResult = repos.knowledgeUpsert(item)

    override fun knowledgeDelete(id: String): Boolean = repos.deleteKnowledge(id)

    override fun insertListings(listings: List<Listing>): Int = repos.insertListings(listings)

    override fun researchBudget(): ResearchBudget = repos.researchBudget()

    // ---- v0.5: learning from answered questions ----

    override fun caseFind(model: QuestionModel, question: String): QaCase? =
        repos.caseFind(model, question, now())

    override fun caseLearn(model: QuestionModel, question: String, answer: String, source: Evidence?) {
        val existing = repos.casesAll(400)
        val updated = CaseStore.learn(existing, model, question, answer, source, now())
        repos.caseUpsert(updated)
        repos.log("learn", "agent", "پروندهٔ پاسخ ذخیره شد", question.take(160))
    }

    override fun caseTouch(id: String) {
        val existing = repos.casesAll(400)
        repos.caseUpsert(CaseStore.touch(existing, id, now()))
    }

    override fun casesAll(limit: Int): List<QaCase> = repos.casesAll(limit)

    override fun playbookRecord(topicKey: String, query: String, won: Boolean) {
        repos.playbookUpsert(Playbook.record(repos.playbookAll(), topicKey, query, won, now()))
    }

    override fun playbookBest(topicKey: String, limit: Int): List<PlayEntry> =
        Playbook.best(topicKey, repos.playbookAll(), limit)

    override fun playbookRefusals(topicKey: String): Int = Playbook.refusals(topicKey, repos.playbookAll())

    override fun domainFactor(domain: String): Double = DomainTrust.factor(repos.domainsAll(), domain)

    override fun domainRecord(domain: String, won: Boolean) {
        repos.domainsUpsert(DomainTrust.record(repos.domainsAll(), domain, won))
    }

    // ---- v0.5: the plan that runs without a question ----

    override fun researchPlan(): ResearchPlan {
        val pack = repos.activePack() ?: EMPTY_PACK
        val catalog = catalog()
        val questions = repos.events(300)
            .filter { event -> event.kind == "answer" }
            .map { event -> event.detail.substringAfter("q=").substringBefore(" |") }
            .filter { it.isNotBlank() }
        // Autonomy: a stated goal is enough. Without a market pack the app used to have an empty
        // plan (one "بازار" layer) and therefore never explored on its own.
        val goals = goalsNow()
        val packEmpty = pack.id == EMPTY_PACK.id
        val packPlan = if (packEmpty) {
            ResearchPlan("", emptyList(), now())
        } else {
            PlanBuilder.build(pack, catalog.products, questions, "fa", now())
        }
        val goalPlan = PlanBuilder.buildFromGoal(
            goals = goals,
            attributes = pack.attributes.map { it.label },
            langTag = "fa",
            now = now()
        )
        return PlanBuilder.merge(packPlan, goalPlan).let { plan ->
            if (plan.layers.isEmpty() && questions.isNotEmpty()) {
                // Last resort: explore the questions the user actually asked.
                PlanBuilder.buildFromGoal(questions.take(3), emptyList(), "fa", now())
            } else {
                plan
            }
        }
    }

    /** Goals the user stated: saved in memory, in their own words. */
    fun goalsNow(): List<String> =
        repos.memoryAll(300)
            .filter { it.category == ir.aai.hushyar.domain.MemoryBank.CAT_GOAL }
            .sortedByDescending { it.importance }
            .map { it.text.trim() }
            .filter { it.length >= 3 }
            .distinct()
            .take(3)

    /** Register a goal explicitly (UI or the «هدف من …» command). Returns the plan it produced. */
    fun setGoal(text: String): ResearchPlan {
        val clean = text.trim()
        if (clean.isNotEmpty()) {
            repos.addMemory(
                kind = "goal",
                body = clean,
                category = ir.aai.hushyar.domain.MemoryBank.CAT_GOAL,
                tags = ir.aai.hushyar.domain.MemoryBank.tags(clean, null),
                importance = 0.95,
                source = "user"
            )
            repos.log("memory", "user", "هدف ثبت شد", clean.take(200))
        }
        return researchPlan()
    }

    /** Ask every known engine the same question and keep the result, so the UI can show the truth. */
    fun probeEngines(query: String, langTag: String = "fa"): List<EngineProbe> =
        search.probe(query, langTag).also { probes ->
            repos.putPreference(
                "engine_probe",
                probes.joinToString("|") { "${it.id}~${if (it.ok) 1 else 0}~${it.hits}~${it.millis}" }
            )
            repos.log(
                "web", "user", "آزمون موتورهای جستجو",
                probes.joinToString("، ") { "${it.id}=${if (it.ok) it.hits else "×"}" }.take(900)
            )
        }

    /** The last probe as (engineId, ok, hits, millis). Empty when it was never run. */
    fun lastProbe(): List<Triple<String, Boolean, Int>> =
        (repos.preference("engine_probe") ?: "")
            .split("|")
            .filter { it.isNotBlank() }
            .mapNotNull { row ->
                val parts = row.split("~")
                if (parts.size < 4) null
                else Triple(parts[0], parts[1] == "1", parts[2].toIntOrNull() ?: 0)
            }

    override fun planProgress(): PlanProgress {
        val plan = researchPlan()
        val saved = repos.planProgress(plan.goal)
        val merged = plan.layers.associate { layer -> layer.id to (saved.states[layer.id] ?: ir.aai.hushyar.domain.LayerState(layer.id)) }
        return PlanProgress(plan.goal, merged)
    }

    override fun planProgressSave(progress: PlanProgress) = repos.planProgressSave(progress)

    override fun proactiveBudget(): ProactiveBudget =
        when (repos.researchDepth()) {
            "quick" -> ProactiveBudget.LIGHT
            "deep" -> ProactiveBudget.DEEP
            else -> ProactiveBudget.NORMAL
        }

    override fun webSearch(query: String, langTag: String): SearchReport {
        val report = search.search(query, langTag)
        repos.log(
            "web", "agent", "جستجو: $query",
            "نتیجه=${report.hits.size} موتور=${report.perEngine.size} خطا=${report.failures.size}"
        )
        return report
    }

    override fun fetchRawPage(url: String, langTag: String): String? =
        runCatching { search.fetchRaw(url, langTag) }.getOrNull()

    override fun fetchPage(url: String, langTag: String): ExtractedPage? {
        val page = search.fetchPage(url, langTag)
        if (page != null) {
            runCatching { ir.aai.hushyar.domain.IronPinScanner.scanAndStore(page, repos) }
        }
        repos.log(
            "web", "agent",
            if (page == null) "واکشی ناموفق" else "واکشی صفحه (${page.trust})",
            url
        )
        return page
    }

    override fun logAppend(kind: String, actor: String, message: String, detail: String) =
        repos.log(kind, actor, message, detail)

    override fun logRecent(limit: Int): List<LogEvent> = repos.events(limit)

    override fun backupNow(): String = BackupService.create(repos, store, appVersion).first.absolutePath

    override fun exportLogMarkdown(): String {
        val md = Markdown.log(repos.events(500))
        val file = store.writeLog("hushyar-log-${store.stamp()}", md)
        repos.log("log", "user", "خروجی Markdown لاگ", file.absolutePath)
        return md
    }

    fun lastBackupFile(): File? = lastBackup

    companion object {
        private val EMPTY_PACK = MarketPack(id = "__none__", name = "بازار تعریف نشده", version = 0)
    }
}

/**
 * Backup + restore as app-level operations. The snapshot format itself is pure domain code
 * ([Backup]); this object only knows about files and the database.
 */
object BackupService {

    data class Result(val file: File, val info: Backup.Info, val markdown: String)
    data class KnowledgeImportResult(val info: Backup.Info, val stats: Repos.KnowledgeImportStats)
    data class SettingsImportResult(val info: Backup.Info, val preferenceCount: Int, val replaced: Boolean)

    fun createKnowledgeJson(
        repos: Repos,
        appVersion: String,
        now: Long = System.currentTimeMillis()
    ): Pair<String, Backup.Info> {
        val json = Backup.encodeKnowledge(repos.knowledgeAllComplete(), appVersion, now)
        return json to Backup.inspectKnowledge(json)
    }

    fun restoreKnowledge(
        repos: Repos,
        json: String,
        replaceExisting: Boolean
    ): KnowledgeImportResult {
        val info = Backup.inspectKnowledge(json)
        val items = Backup.decodeKnowledge(json)
        val stats = repos.importKnowledge(items, replaceExisting)
        return KnowledgeImportResult(info, stats)
    }

    fun createSettingsJson(
        repos: Repos,
        store: Store,
        appVersion: String,
        now: Long = System.currentTimeMillis()
    ): Pair<String, Backup.Info> {
        val (backendUrl, backendPin) = store.personalBackend.location()
        val snapshot = Backup.SettingsSnapshot(
            preferences = repos.settingsPreferences(),
            huggingFaceDatasetUrl = store.huggingFace.datasetUrl(),
            huggingFaceConfigured = store.huggingFace.isConfigured(),
            personalBackendUrl = backendUrl,
            personalBackendPin = backendPin
        )
        val json = Backup.encodeSettings(snapshot, appVersion, now)
        return json to Backup.inspectSettings(json)
    }

    fun restoreSettings(
        repos: Repos,
        store: Store,
        json: String,
        replaceExisting: Boolean
    ): SettingsImportResult {
        val info = Backup.inspectSettings(json)
        val settings = Backup.decodeSettings(json)
        // Validate and commit the non-secret external settings first; SQLite preferences are
        // applied transactionally. Keystore-protected tokens are intentionally never imported.
        store.huggingFace.restoreConfig(settings.huggingFaceDatasetUrl, settings.huggingFaceConfigured)
        store.personalBackend.restoreLocation(settings.personalBackendUrl, settings.personalBackendPin)
        repos.restoreSettingsPreferences(settings.preferences, replaceExisting)
        return SettingsImportResult(info, settings.preferences.size, replaceExisting)
    }

    fun create(repos: Repos, store: Store, appVersion: String, now: Long = System.currentTimeMillis()): Pair<File, Backup.Info> {
        val result = createDetailed(repos, store, appVersion, now)
        return result.file to result.info
    }

    fun createDetailed(repos: Repos, store: Store, appVersion: String, now: Long = System.currentTimeMillis()): Result {
        val snapshot = repos.snapshot()
        val json = Backup.encode(snapshot, appVersion, now)
        val info = Backup.inspect(json)
        val stamp = store.stamp(now)
        val logMd = Markdown.log(snapshot.logs)
        val memoryMd = Markdown.memory(snapshot.memory)
        val brain = Markdown.fullBrain(
            items = snapshot.memory,
            events = snapshot.logs,
            audits = snapshot.audits,
            packs = snapshot.packs.map { Triple(it.id, it.name, it.version) },
            listingCount = snapshot.listings.size,
            generatedAt = now,
            knowledge = snapshot.knowledge
        )
        val file = store.writeBundle(stamp, json, brain, logMd, memoryMd)
        repos.log(
            "backup", "user", "بک‌آپ کامل ساخته شد",
            "${file.name} | پک=${snapshot.packs.size} آگهی=${snapshot.listings.size} حافظه=${snapshot.memory.size} دانش=${snapshot.knowledge.size} گفتگو=${snapshot.threads.size} پیام=${snapshot.turns.size} | ${Jalali.format(now)}"
        )
        repos.audit("user", "backup.create", file.name, "sha256=${info.sha256.take(16)}")
        return Result(file, info, brain)
    }

    fun inspect(json: String): Backup.Info = Backup.inspect(json)

    /** Verifies the checksum, then replaces the database in one transaction. */
    fun restore(repos: Repos, json: String): Backup.Info {
        val info = Backup.inspect(json)
        val snapshot = Backup.decode(json)
        repos.restore(snapshot)
        repos.log(
            "backup", "user", "بازیابی انجام شد",
            "پک=${snapshot.packs.size} آگهی=${snapshot.listings.size} حافظه=${snapshot.memory.size} دانش=${snapshot.knowledge.size} گفتگو=${snapshot.threads.size} پیام=${snapshot.turns.size} | نسخهٔ فایل=${info.appVersion}"
        )
        return info
    }

    fun restoreFromFile(repos: Repos, store: Store, file: File): Backup.Info = restore(repos, store.readBackup(file))

    fun restoreFromUri(repos: Repos, store: Store, uri: Uri): Backup.Info = restore(repos, store.readBackup(uri))

    fun summary(info: Backup.Info): String = buildString {
        append("پشتیبان نسخهٔ ").append(info.appVersion)
        append(" · ").append(Jalali.format(info.createdAt))
        append(" · ")
        val labels = mapOf(
            "packs" to "بسته", "listings" to "آگهی", "memory" to "یادسپاری",
            "knowledge" to "دانسته", "cases" to "پرونده", "playbook" to "مسیر",
            "plans" to "برنامه", "logs" to "رویداد", "audits" to "ممیزی",
            "threads" to "گفت‌وگو", "turns" to "پیام"
        )
        append(info.counts.entries.joinToString("، ") { "${labels[it.key] ?: it.key}=${Text.num(it.value.toLong())}" })
        append(" · شناسهٔ صحت=").append(info.sha256.take(12))
    }
}
