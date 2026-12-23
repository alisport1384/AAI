package ir.aai.hushyar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ir.aai.hushyar.core.Gguf
import ir.aai.hushyar.core.GgufHeader
import ir.aai.hushyar.core.GgufRead
import ir.aai.hushyar.core.Ids
import ir.aai.hushyar.core.MemInfo
import ir.aai.hushyar.core.PriceParser
import ir.aai.hushyar.core.Text
import ir.aai.hushyar.data.AndroidTools
import ir.aai.hushyar.data.BackupService
import ir.aai.hushyar.data.CsvImporter
import ir.aai.hushyar.data.HttpModelFetcher
import ir.aai.hushyar.data.HuggingFaceHttpTransport
import ir.aai.hushyar.data.InstallResult
import ir.aai.hushyar.data.LocalEngine
import ir.aai.hushyar.data.ExportResult
import ir.aai.hushyar.data.ImportResult
import ir.aai.hushyar.data.ModelInstaller
import ir.aai.hushyar.data.ModelTransfer
import ir.aai.hushyar.data.ModelStore
import ir.aai.hushyar.data.ProactiveRunner
import ir.aai.hushyar.data.Repos
import ir.aai.hushyar.data.Store
import ir.aai.hushyar.domain.AgentStep
import ir.aai.hushyar.domain.AnalysisResult
import ir.aai.hushyar.domain.Analyzer
import ir.aai.hushyar.domain.Answer
import ir.aai.hushyar.domain.Backup
import ir.aai.hushyar.domain.ChatThread
import ir.aai.hushyar.domain.ChatTurn
import ir.aai.hushyar.domain.ConversationContext
import ir.aai.hushyar.domain.ConversationResolution
import ir.aai.hushyar.domain.PurchaseComposer
import ir.aai.hushyar.domain.LocalCommandRoute
import ir.aai.hushyar.domain.SafeCalculator
import ir.aai.hushyar.domain.AgentOutcome
import ir.aai.hushyar.domain.AttributeExtractor
import ir.aai.hushyar.domain.Catalog
import ir.aai.hushyar.domain.DeviceMemory
import ir.aai.hushyar.domain.EngineDiagnosis
import ir.aai.hushyar.domain.FitVerdict
import ir.aai.hushyar.domain.ModelFit
import ir.aai.hushyar.domain.Interview
import ir.aai.hushyar.domain.Listing
import ir.aai.hushyar.domain.MarketPack
import ir.aai.hushyar.domain.Markdown
import ir.aai.hushyar.domain.MemoryBank
import ir.aai.hushyar.domain.MemoryItem
import ir.aai.hushyar.domain.KnowledgeBank
import ir.aai.hushyar.domain.KnowledgeItem
import ir.aai.hushyar.domain.AgentBriefing
import ir.aai.hushyar.domain.AgentDecision
import ir.aai.hushyar.domain.UrlIngest
import ir.aai.hushyar.domain.Growth
import ir.aai.hushyar.domain.LocalAction
import ir.aai.hushyar.domain.LocalBrain
import ir.aai.hushyar.domain.LocalPlanner
import ir.aai.hushyar.domain.LocalChatter
import ir.aai.hushyar.domain.LocalGeneration
import ir.aai.hushyar.domain.LocalModelUi
import ir.aai.hushyar.domain.LogEvent
import ir.aai.hushyar.domain.ModelCatalog
import ir.aai.hushyar.domain.ModelPhase
import ir.aai.hushyar.domain.StudyBudget
import ir.aai.hushyar.domain.StudyTrigger
import ir.aai.hushyar.domain.replyLine
import ir.aai.hushyar.domain.PackBuildResult
import ir.aai.hushyar.domain.PackCodec
import ir.aai.hushyar.domain.ProductGroup
import ir.aai.hushyar.domain.QaEngine
import ir.aai.hushyar.domain.QuestionReader
import ir.aai.hushyar.domain.AskType
import ir.aai.hushyar.data.SearchChainFactory
import ir.aai.hushyar.domain.SearchChain
import ir.aai.hushyar.domain.EngineProbe
import ir.aai.hushyar.domain.Engines
import ir.aai.hushyar.domain.Resolver
import ir.aai.hushyar.domain.SelfManifest
import ir.aai.hushyar.domain.SelfModel
import ir.aai.hushyar.domain.ValidationReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppViewModel(
    private val repos: Repos,
    private val store: Store
) : ViewModel() {

    var pack by mutableStateOf<MarketPack?>(null)
        private set
    var manifest by mutableStateOf<SelfManifest?>(null)
        private set
    var listings by mutableStateOf<List<Listing>>(emptyList())
        private set
    var products by mutableStateOf<List<ProductGroup>>(emptyList())
        private set
    var answers by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var packList by mutableStateOf<List<Triple<String, String, Int>>>(emptyList())
        private set
    var lastBuilt by mutableStateOf<PackBuildResult?>(null)
        private set
    var analysis by mutableStateOf<AnalysisResult?>(null)
        private set
    var lastAnswer by mutableStateOf<Answer?>(null)
        private set
    var chatThreads by mutableStateOf<List<ChatThread>>(emptyList())
        private set
    var chatTurns by mutableStateOf<List<ChatTurn>>(emptyList())
        private set
    var selectedChatId by mutableStateOf<String?>(null)
        private set
    var chatBusy by mutableStateOf(true)
        private set
    var huggingFaceDatasetUrl by mutableStateOf(store.huggingFace.datasetUrl())
        private set
    var huggingFaceTokenConfigured by mutableStateOf(store.huggingFace.hasToken())
        private set
    var huggingFaceStatus by mutableStateOf(ir.aai.hushyar.domain.HuggingFaceRag.statusLine(repos))
        private set
    /** v0.19: manual, read-only RAG (second doorway) — never synced, never auto-modified. */
    var manualRagItems by mutableStateOf(store.manualRag.list())
        private set
    var manualRagStatus by mutableStateOf("")
        private set
    /** v0.18: external search routing — SEARXNG URL (plain preference) + Tavily token (Keystore). */
    var searxngUrl by mutableStateOf(effectiveSearxngUrl())
        private set
    /** v0.19: EdgeSearch — the default first route. Empty = the user switched it off. */
    var edgeSearchUrl by mutableStateOf(effectiveEdgeUrl())
        private set
    /** v0.19: which search engine is being asked right now; null when no answer is in progress. */
    var searchRoute by mutableStateOf<String?>(null)
        private set
    /** v0.19: search → find → analyse, as it happens. */
    var answerStage by mutableStateOf<String?>(null)
        private set
    var tavilyTokenConfigured by mutableStateOf(store.tavily.hasToken())
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var steps by mutableStateOf<List<AgentStep>>(emptyList())
        private set
    var memories by mutableStateOf<List<MemoryItem>>(emptyList())
        private set
    var events by mutableStateOf<List<LogEvent>>(emptyList())
        private set
    var backupFiles by mutableStateOf<List<String>>(emptyList())
        private set
    var dataFiles by mutableStateOf<List<String>>(emptyList())
        private set
    var lastMarkdown by mutableStateOf<String?>(null)
        private set
    var knowledge by mutableStateOf<List<KnowledgeItem>>(emptyList())
        private set
    var totalKnowledgeCount by mutableStateOf(0)
        private set
    var researchDepth by mutableStateOf("balanced")
        private set

    /** The plan the assistant works through on its own (v0.5), and how far it got. */
    var planLines by mutableStateOf<List<String>>(emptyList())
        private set
    var planRatio by mutableStateOf(0.0)
        private set
    var planGoal by mutableStateOf("")
        private set
    var caseSummary by mutableStateOf("")
        private set
    var caseCount by mutableStateOf(0)
        private set
    var proactiveRunning by mutableStateOf(false)
        private set
    var lastProactive by mutableStateOf<String?>(null)
        private set

    /** v0.6: the goal the user stated, and what every search engine is doing right now. */
    var goals by mutableStateOf<List<String>>(emptyList())
        private set
    var probes by mutableStateOf<List<Triple<String, Boolean, Int>>>(emptyList())
        private set
    var probing by mutableStateOf(false)
        private set
    var engineCount by mutableStateOf(0)
        private set

    /** v0.7: the on-device core. Absent by default; the app is complete without it. */
    var localModel by mutableStateOf(LocalModelUi(
        specId = repos.preference(KEY_MODEL_ID) ?: ModelCatalog.recommended.id,
        usingForAnswers = repos.preference(KEY_MODEL_USE) == "1"
    ))
        private set
    /** The models the user can pick: their own files first, then the downloadable catalogue. */
    var modelOptions by mutableStateOf(ModelCatalog.selectable)
        private set
    /** v0.19: پاسخ سریع — یک جستجو و جواب از خلاصهٔ نتیجه‌ها، بدون بازکردن صفحه‌ها. جستجو حذف نمی‌شود. */
    var directModel by mutableStateOf(repos.preference(KEY_DIRECT_MODEL) == "1")
        private set
    var localProof by mutableStateOf<String?>(null)
        private set

    /** v0.9: what the brain decided before any work was done, and how much the app now knows. */
    var lastDecision by mutableStateOf<AgentDecision?>(null)
        private set
    var growth by mutableStateOf(Growth.Report())
        private set

    /** v0.8.1: the honest answer to "why did the engine not load on this device". */
    var engineReport by mutableStateOf<String?>(null)
        private set
    var engineVerdict by mutableStateOf(EngineDiagnosis.Verdict.UNKNOWN)
        private set

    /** v0.8: deep study state — what was asked, what came back, layer by layer. */
    var studyRunning by mutableStateOf(false)
        private set
    var studySummary by mutableStateOf<String?>(null)
        private set
    var studyLayers by mutableStateOf<List<Triple<String, Int, Int>>>(emptyList())
        private set
    var studyGaps by mutableStateOf<List<String>>(emptyList())
        private set
    var studyEngineLine by mutableStateOf<String?>(null)
        private set

    /** Copyable diagnosis of the last model load attempt (v0.11.2). */
    var modelReport by mutableStateOf<String?>(null)
        private set

    // ---------- v0.12: صفحهٔ بک‌اند — هدف، محیط، پرامپت کلی، منابع، لاگ ----------

    var goalText by mutableStateOf("")
        private set
    var environmentText by mutableStateOf("")
        private set
    var directiveText by mutableStateOf("")
        private set
    var sources by mutableStateOf<List<Engines.UserSource>>(emptyList())
        private set
    /** v0.12: one row per engine from the on-device sweep (the v0.6 `probes` triple stays as is). */
    var engineProbes by mutableStateOf<List<EngineProbe>>(emptyList())
        private set
    var sweeping by mutableStateOf(false)
        private set
    @Suppress("PropertyName")
    var logging by mutableStateOf(false)
        private set
    var logLines by mutableStateOf<List<ir.aai.hushyar.domain.AuditEntry>>(emptyList())
        private set

    private val modelStore = ModelStore(store.modelsDir())
    private val installer = ModelInstaller(modelStore, HttpModelFetcher())
    private val transfer = ModelTransfer(modelStore)
    // v0.11.2: when the native engine says "load failed", this hook adds the *measured* reason —
    // the real GGUF header and the real memory numbers of this phone.
    private val engine = LocalEngine().also { e -> e.diagnosisFor = { spec, file -> modelFailureReport(spec, file) } }
    @Volatile private var downloading = false
    @Volatile private var importing = false
    /** The background load after a start; a question asked meanwhile waits for it. */
    private var modelLoading: kotlinx.coroutines.Job? = null
    val isDownloading: Boolean get() = downloading

    private val qa = QaEngine()
    /**
     * v0.12 — منابع جستجو: پیش‌فرض‌های خودمان + هر منبعی که کاربر در بک‌اند اضافه کند.
     * منابع کاربر با اولویت پرسیده می‌شوند (خودش می‌داند کدام سایت برای کارش معتبر است).
     */
    private fun userSources(): List<Engines.UserSource> =
        runCatching { Engines.SourcesCodec.decode(repos.preference(KEY_SOURCES)) }.getOrDefault(emptyList())

    @Volatile private var sourceEpoch = 0

    private val search = SearchChainFactory.ofWithSources(repos, store).also { chain ->
        // Background passes share this chain; only what serves the answer in progress is shown.
        chain.onRoute = { event -> if (answerStage != null) searchRoute = event.line() }
    }
    private val tools = AndroidTools(repos, store, search)
    private val proactive = ProactiveRunner(repos, tools)

    init {
        refresh()
        reloadModels()
        refreshLocal()
        autoLoadModel()
        reloadBackend()
        reloadChats()
        // Auto-seed IronPin offline knowledge on first launch (idempotent)
        if (ir.aai.hushyar.domain.IronSeed.needsSeed(repos)) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { ir.aai.hushyar.domain.IronSeed.seed(repos) }
                withContext(Dispatchers.Main) { refreshSecondary() }
            }
        }
    }

    /** The SearXNG URL as the chain resolves it: never-configured → default, explicitly empty → disabled. */
    private fun effectiveSearxngUrl(): String =
        repos.preference(SearchChainFactory.KEY_SEARXNG_URL) ?: SearchChain.DEFAULT_SEARXNG_URL

    private fun effectiveEdgeUrl(): String =
        repos.preference(SearchChainFactory.KEY_EDGE_URL) ?: ir.aai.hushyar.domain.EdgeSearch.DEFAULT_URL

    /** Reads the backend page's settings (goal / environment / global prompt / sources / logging). */
    fun reloadBackend() {
        goalText = repos.preference(KEY_GOAL).orEmpty()
        environmentText = repos.preference(KEY_ENV).orEmpty()
        directiveText = repos.preference(KEY_DIRECTIVE).orEmpty()
        sources = userSources()
        repoSearch()
        logging = repos.loggingEnabled()
        logLines = if (logging) runCatching { repos.audits(120) }.getOrDefault(emptyList()) else emptyList()
        searxngUrl = effectiveSearxngUrl()
        edgeSearchUrl = effectiveEdgeUrl()
        tavilyTokenConfigured = store.tavily.hasToken()
    }

    fun saveBackend(goal: String, environment: String, directive: String) {
        repos.putPreference(KEY_GOAL, goal.trim())
        repos.putPreference(KEY_ENV, environment.trim())
        repos.putPreference(KEY_DIRECTIVE, directive.trim())
        goalText = goal.trim()
        environmentText = environment.trim()
        directiveText = directive.trim()
        repos.audit("user", "backend.save", "goal", goal.trim().take(120))
        notice = "هدف، محیط و پرامپت کلی ذخیره شد."
    }

    /** The one string the local model sees before its own rules (v0.12). */
    fun directive(): String = listOf(
        goalText.takeIf { it.isNotBlank() }?.let { "هدف من: $it" },
        environmentText.takeIf { it.isNotBlank() }?.let { "محیط کار من: $it" },
        directiveText.takeIf { it.isNotBlank() }
    ).filterNotNull().joinToString("\n")

    fun addSource(title: String, template: String, format: String): String? {
        val source = Engines.UserSource(
            title = title.trim(),
            template = template.trim(),
            format = runCatching { ir.aai.hushyar.domain.SerpFormat.valueOf(format.uppercase()) }
                .getOrDefault(ir.aai.hushyar.domain.SerpFormat.HTML)
        )
        if (!source.valid()) {
            return "منبع پذیرفته نشد: عنوان لازم است، نشانی باید با https:// شروع شود و {q} داشته باشد."
        }
        val next = (sources + source).distinctBy { it.id }
        persistSources(next)
        return null
    }

    fun removeSource(id: String) {
        persistSources(sources.filterNot { it.id == id })
    }

    fun toggleSource(id: String) {
        persistSources(sources.map { if (it.id == id) it.copy(enabled = !it.enabled) else it })
    }

    private fun persistSources(next: List<Engines.UserSource>) {
        repos.putPreference(KEY_SOURCES, Engines.SourcesCodec.encode(next))
        sources = next
        sourceEpoch++
        repoSearch()
        repos.audit("user", "sources.save", "${next.size}", next.joinToString("،") { it.title })
    }

    /** Pushes the user's sources into the one search core the agent already holds. */
    private fun repoSearch() {
        search.extraEngines = sources.filter { it.valid() }.map { it.asEngine() }
    }

    /** Asks every engine one question and records who answered — on *this* network. */
    fun sweepEngines() {
        if (sweeping) return
        sweeping = true
        viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) {
                runCatching { search.probe("قیمت تیشرت نخی", "fa", 5) }.getOrDefault(emptyList())
            }
            engineProbes = rows
            sweeping = false
            val ok = rows.count { it.ok }
            notice = "پویش موتورها: $ok از ${rows.size} موتور روی این شبکه پاسخ دادند."
        }
    }

    fun toggleLogging(on: Boolean) {
        repos.setLogging(on)
        logging = on
        logLines = if (on) runCatching { repos.audits(120) }.getOrDefault(emptyList()) else emptyList()
        notice = if (on) {
            "لاگ روشن شد؛ رویدادهای تازه ذخیره می‌شوند."
        } else {
            "لاگ خاموش است؛ هیچ رویدادی ذخیره نمی‌شود."
        }
    }

    fun clearLog() {
        repos.clearAudit()
        logLines = emptyList()
        notice = "لاگ پاک شد."
    }

    fun refreshLog() {
        logLines = if (logging) runCatching { repos.audits(120) }.getOrDefault(emptyList()) else emptyList()
    }

    fun clearNotice() {
        notice = null
    }

    // ---------- v0.11.2: measuring instead of guessing why a model will not load ----------

    /**
     * عددهای همین گوشی، در همین لحظه. حافظه از `/proc/meminfo` خوانده می‌شود (بدون Context)،
     * بیتی‌بودن پردازه از `Process.is64Bit()`، و فضای آزاد از خود پوشهٔ مدل‌ها.
     */
    fun deviceMemory(): DeviceMemory {
        val mem = MemInfo.snapshot()
        val is64 = runCatching { android.os.Process.is64Bit() }.getOrDefault(true)
        return DeviceMemory(
            totalBytes = mem.totalBytes,
            availBytes = mem.availableBytes,
            // We do not read Android's lowMemory flag (it needs a Context we deliberately do not
            // hold); the same information is derived from the numbers we do have, and said so.
            lowMemory = mem.totalBytes > 0 && mem.availableBytes * 8 < mem.totalBytes,
            is64Bit = is64,
            freeDiskBytes = runCatching { modelStore.freeSpace() }.getOrDefault(0L),
            abis = runCatching { android.os.Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())
        )
    }

    /** Header of the file that is actually on disk — or why it is not a GGUF we can read. */
    fun installedHeader(): Pair<GgufHeader?, String> {
        val spec = localModel.spec
        return when (val read = Gguf.read(modelStore.file(spec))) {
            is GgufRead.Ok -> read.header to read.header.describe()
            is GgufRead.Bad -> null to read.reason
        }
    }

    private fun modelFailureReport(spec: ir.aai.hushyar.domain.ModelSpec, file: java.io.File): String {
        val header = (Gguf.read(file) as? GgufRead.Ok)?.header
        return ModelFit.failureReport(deviceMemory(), spec, header)
    }

    /** «این گوشی تا چه حجمی را بارگذاری می‌کند» — از اندازه‌های همین لحظه. */
    fun capacityLine(): String = ModelFit.capacityLine(deviceMemory())

    /** The strongest model in the catalogue that this phone can actually load. */
    fun bestModelId(): String? = ModelFit.bestFor(deviceMemory(), ModelCatalog.all)?.id

    /** One line for the model list, shown *before* the user spends a gigabyte of data. */
    fun fitAdvisory(id: String): String? {
        val spec = runCatching { ModelCatalog.find(id) }.getOrNull() ?: return null
        val installed = runCatching { modelStore.installed(spec) }.getOrDefault(false)
        return ModelFit.advisory(deviceMemory(), spec, installed)
    }

    /** The full copyable report: file, device, verdict. No hidden reasoning. */
    fun diagnoseModel() {
        val spec = localModel.spec
        val (header, fileLine) = installedHeader()
        val device = deviceMemory()
        val verdict = ModelFit.verdict(device, spec.bytes, localModel.installed, header)
        val text = buildString {
            appendLine("گزارش مدل (v0.11.2)")
            appendLine("مدل: ${spec.title} — ${spec.sizeLabel}")
            appendLine("فایل: ${modelStore.file(spec).absolutePath}")
            appendLine("سربرگ: $fileLine")
            appendLine(
                "دستگاه: حافظهٔ کل " + Text.num(ModelFit.mb(device.totalBytes)) + " مگابایت، " +
                    "آزاد " + Text.num(ModelFit.mb(device.availBytes)) + " مگابایت (از /proc/meminfo)، " +
                    "فضای آزاد " + Text.num(ModelFit.mb(device.freeDiskBytes)) + " مگابایت"
            )
            appendLine(
                "پردازه: " + if (device.is64Bit) "۶۴بیتی" else "۳۲بیتی" +
                    " — معماری‌های گوشی: " + device.abis.joinToString("، ").ifBlank { "نامعلوم" }
            )
            appendLine(
                "برآورد نیاز: " + Text.num(ModelFit.mb(ModelFit.estimatedNeedBytes(spec.bytes))) +
                    " مگابایت (تخمین)"
            )
            appendLine("داوری: " + ModelFit.verdictLabel(verdict))
            append(ModelFit.explain(verdict, device, spec))
            engine.lastError?.let { appendLine().appendLine("خطای آخر موتور: $it") }
        }
        modelReport = text
    }


    // ---------- v0.7: on-device model lifecycle (download · verify · load · delete) ----------

    /** Reads what is actually on disk and what the native engine actually reports. */
    fun refreshLocal() {
        val spec = localModel.spec
        val installed = modelStore.installed(spec)
        val part = if (modelStore.part(spec).isFile) modelStore.part(spec).length() else 0L
        localModel = localModel.copy(
            phase = when {
                !engine.nativeAvailable -> ModelPhase.ENGINE_ERROR
                installed -> ModelPhase.READY
                else -> ModelPhase.MISSING
            },
            downloadedBytes = if (part > 0) part else if (installed) spec.bytes else 0,
            totalBytes = spec.bytes,
            engineReady = engine.ready,
            installed = installed,
            backend = engine.backend,
            message = engine.lastError
        )
    }

    /**
     * Reads the facts the device itself reports and says which failure this is. Cheap and
     * context-free: ABIs and page size come from the framework, the library's page alignment
     * comes from a constant that a unit test keeps honest against the committed `.so`.
     */
    fun diagnoseEngine() {
        val facts = runCatching {
            val failure = ir.aai.hushyar.core.LlamaNative.loadFailure
            EngineDiagnosis.Facts(
                loadFailure = failure,
                abis = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty(),
                pageSizeBytes = runCatching {
                    android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)
                }.getOrDefault(0L),
                apiLevel = android.os.Build.VERSION.SDK_INT,
                deviceModel = (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim(),
                libAlign = EngineDiagnosis.alignFor(android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()),
                libPresent = !EngineDiagnosis.libraryMissingFromError(failure)
            )
        }.getOrNull()
        if (facts == null) {
            engineReport = "گزارش تشخیص ساخته نشد: اطلاعات دستگاه خوانده نشد."
            return
        }
        engineVerdict = EngineDiagnosis.verdict(facts)
        engineReport = EngineDiagnosis.report(facts, extra = engine.lastError)
    }

    fun chooseModel(id: String) {
        val spec = ModelCatalog.lookup(id) ?: return
        if (loading || chatBusy) { notice = "تا پایان کار جاری برای عوض‌کردن مدل صبر کن."; return }
        repos.putPreference(KEY_MODEL_ID, id)
        localModel = localModel.copy(specId = id, downloadedBytes = 0, totalBytes = spec.bytes)
        io({
            engine.unload()
            if (localModel.usingForAnswers && modelStore.installed(spec)) loadGuarded(spec) else null
        }) { loaded ->
            refreshLocal()
            notice = "مدل انتخابی: ${spec.title}" + when (loaded) {
                true -> " — در حافظه بارگذاری شد."
                false -> " — بارگذاری نشد: ${engine.lastError}"
                null -> ""
            }
        }
    }

    /** The custom models are whatever is really in the models folder, read again after every change. */
    private fun reloadModels() {
        ModelCatalog.custom = runCatching { modelStore.customModels() }.getOrDefault(emptyList())
        modelOptions = ModelCatalog.selectable
        // An id restored from another phone's settings has no file here; show the real selection.
        if (ModelCatalog.lookup(localModel.specId) == null) localModel = localModel.copy(specId = ModelCatalog.recommended.id)
    }

    /**
     * Loads a model with a mark on disk while it happens. A GGUF that crashes the native engine
     * takes the process with it; the mark that stays behind is how the next start knows not to
     * load the same file by itself again (see [autoLoadModel]).
     */
    private fun loadGuarded(spec: ir.aai.hushyar.domain.ModelSpec): Boolean {
        repos.putPreference(KEY_MODEL_LOADING, spec.id)
        val loaded = engine.load(modelStore.file(spec), spec)
        repos.putPreference(KEY_MODEL_LOADING, "")
        return loaded
    }

    /**
     * v0.19: until now "answer with the local model" stayed on after a restart while no model was in
     * memory, so every answer silently came without it. The chosen model is loaded in the background.
     */
    private fun autoLoadModel() {
        val spec = localModel.spec
        if (!localModel.usingForAnswers || engine.ready || !engine.nativeAvailable || !modelStore.installed(spec)) return
        if (repos.preference(KEY_MODEL_LOADING) == spec.id) {
            repos.putPreference(KEY_MODEL_LOADING, "")
            notice = "بارگذاری قبلی «${spec.title}» نیمه‌کاره ماند، پس این بار خودکار بارگذاری نشد. از تنظیمات «بارگذاری در RAM» را بزن."
            return
        }
        modelLoading = viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { loadGuarded(spec) }.getOrDefault(false) }
            refreshLocal()
            if (!loaded) notice = "مدل «${spec.title}» خودکار بارگذاری نشد: ${engine.lastError}"
        }
    }

    /** One download, resumed if it was interrupted, verified by size and SHA-256. */
    fun downloadModel() {
        if (downloading) return
        val spec = localModel.spec
        if (spec.custom) {
            notice = "«${spec.title}» لینک دانلود ندارد؛ با «افزودن مدل از گوشی» فایلش را انتخاب کن."
            return
        }
        downloading = true
        localModel = localModel.copy(phase = ModelPhase.DOWNLOADING, totalBytes = spec.bytes, message = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                installer.install(
                    spec,
                    onProgress = { done, total ->
                        localModel = localModel.copy(downloadedBytes = done, totalBytes = if (total > 0) total else spec.bytes)
                    },
                    isCancelled = { !downloading }
                )
            }
            downloading = false
            when (result) {
                is InstallResult.Installed -> {
                    repos.audit("user", "model.install", spec.id, "${spec.bytes} bytes sha256=${spec.sha256.take(12)}")
                    val loaded = withContext(Dispatchers.IO) { loadGuarded(spec) }
                    localModel = localModel.copy(
                        phase = ModelPhase.READY,
                        downloadedBytes = spec.bytes,
                        engineReady = loaded,
                        backend = engine.backend,
                        message = if (loaded) null else engine.lastError
                    )
                    notice = if (loaded) {
                        "مدل نصب و بارگذاری شد: ${spec.title}"
                    } else {
                        "مدل دانلود و تأیید شد، ولی بارگذاری نشد: ${engine.lastError}"
                    }
                    refreshLocal()
                }
                is InstallResult.Failed -> {
                    repos.audit("system", "model.failed", spec.id, result.reason)
                    localModel = localModel.copy(phase = ModelPhase.MISSING, message = result.reason)
                    notice = result.reason
                }
                InstallResult.Cancelled -> {
                    localModel = localModel.copy(phase = ModelPhase.MISSING, message = "دانلود لغو شد.")
                    notice = "دانلود لغو شد؛ فایل ناقص برای ادامهٔ بعدی نگه داشته شد."
                }
            }
        }
    }

    fun cancelDownload() {
        downloading = false
        importing = false
    }

    fun deleteModel() {
        if (loading || chatBusy) { notice = "تا پایان کار جاری برای حذف مدل صبر کن."; return }
        val spec = localModel.spec
        io({
            engine.unload()
            modelStore.delete(spec)
        }) { removed ->
            repos.audit("user", "model.delete", spec.id, "removed=$removed")
            localModel = localModel.copy(downloadedBytes = 0, phase = ModelPhase.MISSING, engineReady = false, message = null)
            reloadModels()
            // A deleted custom model no longer exists in the list; the selection moves off it.
            if (spec.custom) repos.putPreference(KEY_MODEL_ID, localModel.specId)
            refreshLocal()
            notice = when {
                !removed -> "فایلی برای حذف نبود."
                spec.custom -> "«${spec.title}» از برنامه حذف شد؛ فایل اصلی روی گوشی دست نخورد."
                else -> "فایل مدل از دستگاه حذف شد."
            }
        }
    }

    /**
     * Writes the model file the user already downloaded to a destination they choose
     * (Downloads, Drive, SD card). One download, forever — this is the copy that survives
     * an uninstall or moves to another phone.
     */
    fun saveModelToFile(uri: android.net.Uri) {
        val spec = localModel.spec
        io({ transfer.export(spec, { store.openOutput(uri) }) }) { result ->
            when (result) {
                is ExportResult.Exported -> {
                    repos.audit("user", "model.export", spec.id, "${result.bytes} bytes")
                    notice = "فایل مدل ذخیره شد (${result.bytes / (1024 * 1024)} مگابایت). " +
                        "بعداً با «بازیابی از فایل» همان فایل را برگردان؛ لازم نیست دوباره دانلود شود."
                }
                is ExportResult.Failed -> notice = result.reason
                ExportResult.Cancelled -> notice = "ذخیرهٔ فایل لغو شد."
            }
        }
    }

    /**
     * Adds a GGUF from the phone's storage. A catalogue file is recognised by its SHA-256; any other
     * valid GGUF becomes a custom model (v0.19). The selection follows the file, it is loaded at
     * once, and answering with it is switched on — that is why someone brings a model.
     */
    fun restoreModelFromFile(uri: android.net.Uri) {
        if (loading || chatBusy || downloading) { notice = "تا پایان کار جاری برای افزودن مدل صبر کن."; return }
        importing = true
        io({
            val (name, size) = store.describe(uri)
            val result = runCatching {
                transfer.import(
                    openInput = { store.openInput(uri) },
                    acceptCustom = true,
                    displayName = name,
                    expectedBytes = size,
                    onProgress = { done, total ->
                        localModel = localModel.copy(
                            phase = ModelPhase.DOWNLOADING,
                            downloadedBytes = done,
                            totalBytes = if (total > 0) total else 0
                        )
                    },
                    isCancelled = { !importing }
                )
            }.getOrElse { ImportResult.Failed("خواندن فایل ناموفق بود: ${it.message ?: it.javaClass.simpleName}") }
            importing = false
            val loaded = if (result is ImportResult.Installed) {
                engine.unload()
                loadGuarded(result.spec)
            } else false
            result to loaded
        }) { (result, loaded) ->
            when (result) {
                is ImportResult.Installed -> {
                    val spec = result.spec
                    repos.putPreference(KEY_MODEL_ID, spec.id)
                    repos.audit("user", "model.import", spec.id, "${spec.bytes} bytes sha256=${spec.sha256.take(12)}")
                    if (loaded) repos.putPreference(KEY_MODEL_USE, "1")
                    reloadModels()
                    localModel = localModel.copy(
                        specId = spec.id, downloadedBytes = spec.bytes,
                        usingForAnswers = localModel.usingForAnswers || loaded
                    )
                    refreshLocal()
                    notice = if (loaded) {
                        "مدل «${spec.title}» اضافه و بارگذاری شد و از این پس تحلیل جواب‌ها را می‌نویسد."
                    } else {
                        "مدل «${spec.title}» اضافه شد ولی بارگذاری نشد: ${engine.lastError}"
                    }
                }
                is ImportResult.Failed -> {
                    refreshLocal()
                    localModel = localModel.copy(message = result.reason)
                    notice = result.reason
                }
                ImportResult.Cancelled -> {
                    refreshLocal()
                    notice = "افزودن مدل لغو شد."
                }
            }
        }
    }

    /**
     * «یاد بگیر» — searches every engine, harvests what it finds, layers it, and keeps asking
     * until a whole round adds nothing. The knowledge it stores answers later questions through
     * the normal knowledge gate, so this is a one-time cost per topic.
     */
    fun studyTopic(topic: String, deep: Boolean = false) {
        val clean = topic.trim()
        if (clean.length < 3) {
            notice = "موضوع خیلی کوتاه است؛ یک نام یا عبارت بنویس."
            return
        }
        if (studyRunning) return
        studyRunning = true
        val langTag = if (clean.any { it in '\u0600'..'\u06FF' }) "fa" else "en"
        viewModelScope.launch {
            val brain = if (localModel.usingForAnswers && engine.ready) LocalBrain(engine, localModel.spec) else null
            val budget = StudyBudget.byName(if (deep) "deep" else repos.researchDepth())
            val outcome = withContext(Dispatchers.IO) {
                runCatching { tools.deepStudy(clean, langTag, budget, brain) }
            }
            studyRunning = false
            outcome.onFailure { notice = "یادگیری ناموفق: ${it.message ?: "خطای نامشخص"}" }
            outcome.onSuccess { result ->
                studySummary = result.summary
                studyLayers = result.facets.map { facet ->
                    val count = result.learned.count { it.layer == facet.layer }
                    val sources = result.learned.filter { it.layer == facet.layer }.map { it.domain }.distinct().size
                    Triple(facet.layer, count, sources)
                }
                studyGaps = result.gaps
                val answered = result.engines.count { it.value > 0 }
                studyEngineLine = "موتورهای پاسخ‌دهنده: $answered" +
                    if (result.failures.isEmpty()) "" else " — بی‌نتیجه: " +
                        result.failures.entries.take(6).joinToString("، ") { "${it.key}: ${it.value.take(40)}" }
                notice = result.summary
                refreshSecondary()
            }
        }
    }

    /** Loads the verified file into RAM now (first load of the session costs a few seconds). */
    fun loadModelNow() {
        val spec = localModel.spec
        io({ loadGuarded(spec) }) { loaded ->
            localModel = localModel.copy(
                engineReady = loaded,
                phase = if (loaded) ModelPhase.READY else localModel.phase,
                backend = engine.backend,
                message = if (loaded) null else engine.lastError
            )
            notice = if (loaded) "مدل در حافظه بارگذاری شد." else "بارگذاری نشد: ${engine.lastError}"
        }
    }

    fun setLocalAnswers(enabled: Boolean) {
        repos.putPreference(KEY_MODEL_USE, if (enabled) "1" else "0")
        localModel = localModel.copy(usingForAnswers = enabled)
        if (enabled && !engine.ready && modelStore.installed(localModel.spec)) loadModelNow()
        notice = if (enabled) {
            "از این پس مدل محلی تحلیل جواب‌ها را از روی نتیجه‌های جستجو می‌نویسد."
        } else {
            "تحلیل جواب‌ها با قاعده‌های خود برنامه نوشته می‌شود."
        }
    }

    /** v0.19: این کلید دیگر جستجو را حذف نمی‌کند؛ فقط بازکردن صفحه‌ها را کنار می‌گذارد تا جواب زودتر برسد. */
    fun toggleDirectModel(enabled: Boolean) {
        repos.putPreference(KEY_DIRECT_MODEL, if (enabled) "1" else "0")
        directModel = enabled
        notice = if (enabled) {
            "پاسخ سریع روشن شد: یک جستجو، بعد جواب از خلاصهٔ نتیجه‌ها (بدون بازکردن صفحه‌ها)."
        } else {
            "پاسخ کامل: پس از جستجو، صفحهٔ منبع‌ها هم باز و خوانده می‌شود."
        }
    }

    /** Runs the model once on a harmless prompt: the only proof that it works *on this device*. */
    fun testLocalEngine() {
        val spec = localModel.spec
        io({
            if (!engine.ready) {
                if (!loadGuarded(spec)) return@io LocalGeneration(error = engine.lastError)
            }
            engine.generate(ir.aai.hushyar.domain.LocalPrompt.selfTest(spec), 48)
        }) { result ->
            localProof = when {
                result.ok -> "پاسخ مدل (${result.millis}ms): ${result.text}"
                else -> "موتور جواب نداد: ${result.error}"
            }
            localModel = localModel.copy(engineReady = engine.ready, backend = engine.backend, lastTest = localProof)
            refreshLocal()
        }
    }

    /** Free chat with the downloaded model. Labelled as model text; never stored as knowledge. */
    fun askLocal(question: String) {
        io({
            LocalChatter(engine, localModel.spec).reply(question)
        }) { reply ->
            localProof = reply.replyLine()
            localModel = localModel.copy(lastTest = localProof)
        }
    }

    // ---------- IronPin offline database ----------
    fun seedIronKnowledge() {
        io({ ir.aai.hushyar.domain.IronSeed.seed(repos) }) { count ->
            refreshSecondary()
            notice = "دیتابیس آفلاین بارگذاری شد: $count نکته به دانش اضافه شد."
        }
    }
    fun reseedIronKnowledge() {
        io({ ir.aai.hushyar.domain.IronSeed.reseed(repos) }) { count ->
            refreshSecondary()
            notice = "دیتابیس بازنصب شد: $count نکته."
        }
    }

    // ---------- Hugging Face RAG: add dataset chunks to the same local Qwen knowledge store ----------
    fun saveHuggingFaceConfig(datasetUrl: String, readToken: String): Boolean {
        return runCatching {
            ir.aai.hushyar.domain.HuggingFaceRag.parseDatasetRef(datasetUrl)
            store.huggingFace.save(datasetUrl, readToken.takeIf { it.isNotBlank() })
            huggingFaceDatasetUrl = store.huggingFace.datasetUrl()
            huggingFaceTokenConfigured = store.huggingFace.hasToken()
            notice = "تنظیمات دیتاست Hugging Face روی همین دستگاه ذخیره شد. توکن رمزگذاری شده و در بک‌آپ قرار نمی‌گیرد."
        }.onFailure { notice = it.message ?: "ذخیرهٔ تنظیمات HF ناموفق بود" }.isSuccess
    }

    fun clearHuggingFaceToken() {
        runCatching { store.huggingFace.clearToken(); huggingFaceTokenConfigured = false; notice = "توکن HF از دستگاه پاک شد." }
            .onFailure { notice = it.message ?: "پاک‌کردن توکن HF ناموفق بود" }
    }

    fun importHuggingFaceRag() {
        if (loading) return
        io({
            val url = store.huggingFace.datasetUrl()
            val token = store.huggingFace.readToken()
            ir.aai.hushyar.domain.HuggingFaceRag.fetchAndImport(
                repos, HuggingFaceHttpTransport(maxBytes = 10_000_000), url, token
            ).getOrThrow()
        }) { result ->
            huggingFaceStatus = ir.aai.hushyar.domain.HuggingFaceRag.statusLine(repos)
            refreshSecondary()
            notice = "HF RAG از ${result.repoId} اضافه شد: ${result.records} چانک از ${result.files} فایل (${result.imported} تازه، ${result.refreshed} به‌روز، ${result.ignored} تکراری)."
        }
    }

    // ---------- v0.19: manual, read-only RAG (second doorway) ----------

    fun addManualRag(title: String, text: String): Boolean {
        return runCatching {
            store.manualRag.add(title, text)
            manualRagItems = store.manualRag.list()
            manualRagStatus = manualRagStatusLine(manualRagItems)
            notice = "دانش دستی اضافه شد؛ فقط خواندنی است و روی این گوشی می‌ماند."
        }.onFailure { notice = it.message ?: "ذخیرهٔ دانش دستی ناموفق بود" }.isSuccess
    }

    fun deleteManualRag(id: String): Boolean {
        return runCatching {
            val ok = store.manualRag.delete(id)
            manualRagItems = store.manualRag.list()
            manualRagStatus = manualRagStatusLine(manualRagItems)
            if (ok) notice = "دانش دستی حذف شد."
            ok
        }.onFailure { notice = it.message ?: "حذف دانش دستی ناموفق بود" }.getOrDefault(false)
    }

    fun clearManualRag(): Boolean {
        return runCatching {
            val count = store.manualRag.clear()
            manualRagItems = emptyList()
            manualRagStatus = manualRagStatusLine(emptyList())
            notice = "دانش دستی پاک شد ($count نکته)."
            true
        }.onFailure { notice = it.message ?: "پاک‌سازی دانش دستی ناموفق بود" }.getOrDefault(false)
    }

    private fun manualRagStatusLine(items: List<ir.aai.hushyar.domain.ManualRagItem>): String {
        return if (items.isEmpty()) "هنوز دانشی دستی وارد نشده — آنچه وارد می‌کنی فقط روی همین گوشی می‌ماند."
        else "${items.size} نکتهٔ دستی (محلی، فقط خواندنی)"
    }

    // ---------- جستجوی سفارشی (SEARXNG + Tavily) ----------
    /** Trims and checks an address; "" means "switched off". */
    private fun checkedSearchUrl(url: String, label: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) return ""
        require(clean.length <= 2000) { "آدرس $label بیش از حد طولانی است" }
        require(clean.none { it.code < 32 }) { "آدرس $label نامعتبر است" }
        val uri = runCatching { java.net.URI(clean) }.getOrElse { throw IllegalArgumentException("آدرس $label معتبر نیست") }
        require(uri.scheme == "https" || uri.scheme == "http") { "فقط آدرس‌های https (یا http محلی) پذیرفته می‌شوند" }
        require(!uri.host.isNullOrBlank()) { "آدرس $label معتبر نیست" }
        require(uri.userInfo == null) { "آدرس $label نباید شامل اطلاعات کاربری باشد" }
        return clean
    }

    fun saveEdgeSearchUrl(url: String): Boolean = runCatching {
        val clean = checkedSearchUrl(url, "EdgeSearch")
        repos.putPreference(SearchChainFactory.KEY_EDGE_URL, clean)
        edgeSearchUrl = clean
        repos.audit("user", "search.edge.save", clean.ifBlank { "<disabled>" }, "")
        notice = if (clean.isEmpty()) "EdgeSearch غیرفعال شد؛ SEARXNG و بعد Tavily و موتورهای داخلی می‌آیند."
        else "آدرس EdgeSearch ذخیره شد؛ اولین موتور جستجوی برنامه همین است."
    }.onFailure { notice = it.message ?: "ذخیرهٔ آدرس EdgeSearch ناموفق بود" }.isSuccess

    fun resetEdgeSearchUrl(): Boolean = saveEdgeSearchUrl(ir.aai.hushyar.domain.EdgeSearch.DEFAULT_URL)

    fun saveSearxngUrl(url: String): Boolean = runCatching {
        val clean = checkedSearchUrl(url, "SEARXNG").removeSuffix("/")
        repos.putPreference(SearchChainFactory.KEY_SEARXNG_URL, clean)
        searxngUrl = clean
        repos.audit("user", "search.searxng.save", clean.ifBlank { "<disabled>" }, "")
        notice = if (clean.isEmpty()) "SEARXNG غیرفعال شد." else "آدرس SEARXNG روی همین دستگاه ذخیره شد."
    }.onFailure { notice = it.message ?: "ذخیرهٔ آدرس SEARXNG ناموفق بود" }.isSuccess

    fun clearSearxngUrl(): Boolean = saveSearxngUrl("")

    fun saveTavilyToken(token: String): Boolean {
        val clean = token.trim()
        return runCatching {
            if (clean.isBlank()) throw IllegalArgumentException("توکن Tavily را وارد کن")
            store.tavily.save(clean)
            tavilyTokenConfigured = true
            repos.audit("user", "search.tavily.save", "<sealed>", "")
            notice = "توکن Tavily روی همین دستگاه رمزگذاری و ذخیره شد."
        }.onFailure { notice = it.message ?: "ذخیرهٔ توکن Tavily ناموفق بود" }.isSuccess
    }

    fun clearTavilyToken() {
        runCatching {
            store.tavily.clear()
            tavilyTokenConfigured = false
            repos.audit("user", "search.tavily.clear", "<sealed>", "")
            notice = "توکن Tavily از دستگاه پاک شد."
        }.onFailure { notice = it.message ?: "پاک‌کردن توکن Tavily ناموفق بود" }
    }

    // ---------- Qwen اسکنر آنلاین: هر ۲۴ ساعت دقیقِ روشِ Qwen ----------
    fun qwenSyncStatus(): String = ir.aai.hushyar.domain.QwenSync.statusLine(repos)
    fun qwenVerifyFromBundle(context: android.content.Context): String {
        return try {
            val json = context.assets.open("qwen_batch_bb9e0626.json").bufferedReader().readText()
            ir.aai.hushyar.domain.QwenSync.verify(json).report
        } catch (e: Exception) { "فایل باندل یافت نشد: ${e.message}" }
    }
    fun syncQwenNow(context: android.content.Context) {
        if (loading) return
        io({
            val json = try { context.assets.open("qwen_batch_bb9e0626.json").bufferedReader().readText() } catch (_: Exception) { null }
            if (json != null && ir.aai.hushyar.domain.QwenSync.needsSeed(repos)) {
                ir.aai.hushyar.domain.QwenSync.importFromAssetsJson(json, repos)
            }
            // همگام‌سازیِ همه (بَچ 242 + اسکن بزرگ 4092) — با transport بزرگ 6MB
            val res = ir.aai.hushyar.domain.QwenSync.fetchAllAndImport(repos, ir.aai.hushyar.domain.QwenSync.largeTransport())
            res.getOrThrow()
        }) { r ->
            refreshSecondary()
            notice = "همگام‌سازی Qwen: ${r.totalItemsInBatch} نکته کل (${r.imported} تازه، ${r.refreshed} به‌روز). آخرین بَچ ${r.batchId}. ${r.verification.report}"
        }
    }
    fun syncQwenFromAssets(context: android.content.Context) {
        io({
            val json = context.assets.open("qwen_batch_bb9e0626.json").bufferedReader().readText()
            ir.aai.hushyar.domain.QwenSync.importFromAssetsJson(json, repos)
        }) { r ->
            refreshSecondary()
            notice = "دانشِ اسکنر از باندل اضافه شد: ${r.totalItemsInBatch} نکته. ${r.verification.report}"
        }
    }
    fun loggingSummary(): String = if (logging) "روشن — ${logLines.size} رویداد" else "خاموش"
    fun exportLogMarkdown() {
        io({
            val md = ir.aai.hushyar.domain.Markdown.fullBrain(
                items = repos.memoryAll(2000), events = repos.events(500),
                audits = repos.auditsAll(500), packs = repos.packs(),
                listingCount = repos.listings().size, generatedAt = System.currentTimeMillis(),
                knowledge = repos.knowledgeAll(5000)
            )
            val file = store.writeLog("hushyar-log-${store.stamp()}", md)
            repos.log("log", "user", "خروجی لاگ .md", file.name)
            file.name to md
        }) { (name, md) -> lastMarkdown = md; notice = "لاگ به Markdown ذخیره شد: $name" }
    }
    // exportModelToUri is same as saveModelToFile — kept for SettingsScreen compatibility
    fun testModel(prompt: String) {
        if (!engine.ready) { notice = "مدل بارگذاری نشده — اول «بارگذاری در RAM» را بزن."; return }
        io({ engine.generate(prompt, 128) }) { gen ->
            localProof = if (gen.ok) "تست: ${gen.text}" else "خطا: ${gen.error}"
            localModel = localModel.copy(lastTest = localProof)
            notice = localProof ?: ""
        }
    }
    // Expose for SettingsScreen
    val localTestResult: String? get() = localProof

    private fun <T> io(block: () -> T, then: (T) -> Unit) {
        loading = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            loading = false
            result.onSuccess(then).onFailure { notice = it.message ?: "خطای نامشخص" }
        }
    }

    fun refresh() {
        io({
            val active = repos.activePack()
            val ls = repos.listings()
            val prods = if (active != null) Resolver.group(ls, active.priceRules) else emptyList()
            Snapshot(
                pack = active,
                listings = ls,
                products = prods,
                answers = repos.answers(),
                packs = repos.packs(),
                manifest = active?.let { SelfModel.derive(it, ls.size, prods.size) }
            )
        }) { snap ->
            pack = snap.pack
            listings = snap.listings
            products = snap.products
            answers = snap.answers
            packList = snap.packs
            manifest = snap.manifest
            analysis = analysis?.takeIf { a -> snap.products.any { it.id == a.product.id } }
        }
    }

    fun saveAnswer(key: String, value: String) {
        io({ repos.saveAnswer(key, value); repos.answers() }) { answers = it }
    }

    fun buildMarket() {
        io({
            val built = Interview.build(repos.answers(), System.currentTimeMillis())
            if (built.report.ok) {
                repos.savePack(built.pack, makeActive = true)
                repos.audit("user", "pack.build", built.pack.id, "نسخهٔ ${built.pack.version}")
            }
            built
        }) { built ->
            lastBuilt = built
            notice = if (built.report.ok) "بازار «${built.pack.name}» ساخته شد." else "بازار ساخته نشد: " + built.report.blocking.joinToString(" | ")
            refresh()
        }
    }

    fun saveAnswersAndBuild(all: Map<String, String>) {
        io({
            all.forEach { (k, v) -> repos.saveAnswer(k, v) }
            val built = Interview.build(repos.answers(), System.currentTimeMillis())
            if (built.report.ok) {
                repos.savePack(built.pack, makeActive = true)
                repos.audit("user", "pack.build", built.pack.id, "نسخهٔ ${built.pack.version}")
            }
            built
        }) { built ->
            lastBuilt = built
            notice = if (built.report.ok) "بازار «${built.pack.name}» ساخته شد." else "بازار ساخته نشد: " + built.report.blocking.joinToString(" | ")
            refresh()
        }
    }

    fun importPack(json: String) {
        io({
            val imported = PackCodec.decode(json)
            val report: ValidationReport = ir.aai.hushyar.domain.PackValidator.validate(imported)
            if (report.ok) {
                repos.savePack(imported, makeActive = true)
                repos.audit("user", "pack.import", imported.id, "وارد کردن پک")
            }
            report
        }) { report ->
            notice = if (report.ok) "پک وارد شد." else "پک نامعتبر: " + report.blocking.joinToString(" | ")
            refresh()
        }
    }

    fun exportPack(): String? {
        val current = pack ?: return null
        return PackCodec.encode(current, pretty = true)
    }

    fun activatePack(id: String) {
        io({ repos.activatePack(id); repos.audit("user", "pack.activate", id, "") }) {
            notice = "بازار فعال تغییر کرد."
            refresh()
        }
    }

    fun addListing(title: String, priceRaw: String, source: String, manual: Map<String, String>) {
        val current = pack ?: run { notice = "اول بازار را معرفی کنید."; return }
        if (title.isBlank()) { notice = "عنوان آگهی خالی است."; return }
        io({
            val parsed = PriceParser.parse(priceRaw, current.priceRules)
            val base = Listing(
                id = Ids.new("l"),
                title = title.trim(),
                titleNorm = Text.normalize(title),
                priceRaw = priceRaw.trim(),
                priceIrt = parsed.irt,
                priceNote = parsed.note,
                source = source.ifBlank { "ورود دستی" },
                url = null,
                seller = null,
                city = null,
                attrs = manual.filterValues { it.isNotBlank() },
                createdAt = System.currentTimeMillis()
            )
            val extracted = AttributeExtractor.extract(base, current)
            val listing = base.copy(attrs = extracted)
            repos.insertListing(listing)
            repos.audit("user", "listing.add", listing.id, listing.title)
            repos.answers()
            Unit
        }) {
            notice = "آگهی ثبت شد."
            refresh()
        }
    }

    fun importCsv(text: String) {
        val current = pack ?: run { notice = "اول بازار را معرفی کنید."; return }
        io({
            val result = CsvImporter.parse(text, current, System.currentTimeMillis())
            repos.insertListings(result.listings)
            repos.audit("user", "listing.import", "csv", "افزوده: ${result.listings.size}")
            result
        }) { result ->
            notice = buildString {
                append("${result.listings.size} آگهی وارد شد")
                if (result.skipped > 0) append("، ${result.skipped} سطر رد شد")
                if (result.errors.isNotEmpty()) append(". ").append(result.errors.take(2).joinToString(" "))
            }
            refresh()
        }
    }

    fun deleteListing(id: String) {
        io({ repos.deleteListing(id); repos.audit("user", "listing.delete", id, ""); Unit }) {
            notice = "آگهی حذف شد."
            refresh()
        }
    }

    fun analyze(product: ProductGroup) {
        val current = pack ?: return
        analysis = Analyzer.analyze(product, current)
    }

    fun closeAnalysis() {
        analysis = null
    }

    private data class ChatSnapshot(
        val threads: List<ChatThread>, val selected: String?, val turns: List<ChatTurn>
    )

    private fun chatSnapshot(preferredId: String? = null): ChatSnapshot {
        val threads = repos.chatThreads()
        val selected = preferredId?.takeIf { id -> threads.any { it.id == id } }
            ?: repos.chatSelectedId()?.takeIf { id -> threads.any { it.id == id } }
            ?: threads.firstOrNull()?.id
        if (selected != null && selected != repos.chatSelectedId()) repos.chatSelect(selected)
        return ChatSnapshot(threads, selected, selected?.let(repos::chatTurns).orEmpty())
    }

    private fun showChat(snapshot: ChatSnapshot, keepDiagnostics: Boolean = false) {
        chatThreads = snapshot.threads
        selectedChatId = snapshot.selected
        chatTurns = snapshot.turns
        lastAnswer = snapshot.turns.lastOrNull { it.answer != null }?.answer
        if (!keepDiagnostics) {
            steps = emptyList()
            lastDecision = null
        }
    }

    /** Reopens the last selected conversation on startup and after a restore. */
    fun reloadChats() {
        chatBusy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { chatSnapshot() } }
            result.onSuccess { showChat(it) }.onFailure { notice = it.message ?: "خواندن گفت‌وگوها ناموفق بود" }
            chatBusy = false
        }
    }

    private fun manageChat(successNotice: String? = null, action: () -> Unit) {
        if (chatBusy || loading) return
        chatBusy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { action(); chatSnapshot() } }
            result.onSuccess {
                showChat(it)
                if (successNotice != null) notice = successNotice
            }.onFailure { notice = it.message ?: "تغییر گفت‌وگو ناموفق بود" }
            chatBusy = false
        }
    }

    fun newChat() = manageChat { repos.chatCreate() }

    fun selectChat(id: String) {
        if (id == selectedChatId || chatThreads.none { it.id == id }) return
        manageChat { repos.chatSelect(id) }
    }

    fun renameChat(id: String, title: String) = manageChat("عنوان گفت‌وگو تغییر کرد.") {
        repos.chatRename(id, title)
    }

    fun deleteChat(id: String) = manageChat("گفت‌وگو و پیام‌هایش از این گوشی پاک شدند.") {
        repos.chatDelete(id)
    }

    /** The question whose answer is still to be deepened, and whether such a pass is running. */
    @Volatile private var learnFrom: String? = null
    private var learning: kotlinx.coroutines.Job? = null

    private fun learnInBackground() {
        val question = learnFrom ?: return
        learnFrom = null
        if (learning?.isActive == true) return
        learning = viewModelScope.launch(Dispatchers.IO) { runCatching { proactive.afterAnswer(question) } }
    }

    private data class ChatStart(val threadId: String, val turn: ChatTurn, val history: List<ChatTurn>, val snapshot: ChatSnapshot)

    /** The user turn is committed before any model or web work; each thread has its own context. */
    fun ask(question: String): Boolean {
        val text = question.trim()
        if (text.isEmpty() || chatBusy || loading) return false
        chatBusy = true
        loading = true
        steps = emptyList()
        lastDecision = null
        searchRoute = null
        answerStage = "شروع"
        learnFrom = null
        val chosenId = selectedChatId
        viewModelScope.launch {
            val started = withContext(Dispatchers.IO) { runCatching {
                val threadId = chosenId?.takeIf { id -> repos.chatThreads().any { it.id == id } }
                    ?: repos.chatCreate().id
                // Even a failed prior user message is still the previous question
                // for explicit recall. Planning uses answered turns only.
                val history = repos.chatTurns(threadId)
                val turn = repos.chatAppend(threadId, text)
                ChatStart(threadId, turn, history, chatSnapshot(threadId))
            } }
            if (started.isFailure) {
                notice = started.exceptionOrNull()?.message ?: "ذخیرهٔ پیام ناموفق بود"
                answerStage = null
                loading = false
                chatBusy = false
                return@launch
            }
            val start = started.getOrThrow()
            showChat(start.snapshot)
            modelLoading?.takeIf { it.isActive }?.let {
                answerStage = "آماده‌کردن مدل محلی"
                it.join()
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val generator = if (localModel.usingForAnswers && engine.ready) engine else null
                    // Explicit tools must not be rewritten into another product or sent to a model.
                    val resolution = if (LocalCommandRoute.calculate(text) != null ||
                        LocalCommandRoute.removedDocumentsRequest(text) != null)
                        ConversationResolution(text)
                    else ConversationContext.resolve(text, start.threadId, start.history, generator, localModel.spec)
                    val purchase = if (resolution.directAnswer == null &&
                        LocalCommandRoute.calculate(text) == null &&
                        LocalCommandRoute.removedDocumentsRequest(text) == null)
                        PurchaseComposer.plan(text, resolution.effectiveQuestion, start.threadId,
                            start.history, resolution.usedHistory) else null
                    val outcome = resolution.directAnswer?.let { AgentOutcome(it, emptyList(), emptyList()) }
                        ?: if (purchase != null) {
                            // v0.19: the market is searched here too. A rate the user typed stays the
                            // one that is multiplied; the search only adds what the web says next to it.
                            val base = answerQuestion(purchase.priceQuestion, start.history,
                                resolution.forceFresh)
                            val rate = if (resolution.forceFresh) null else PurchaseComposer.storedRate(
                                purchase.priceQuestion, repos.knowledgeAll(800), System.currentTimeMillis())
                            val composed = PurchaseComposer.answer(purchase, rate)
                            base.copy(answer = composed.copy(
                                text = listOfNotNull(composed.text, ir.aai.hushyar.domain.SearchFirst.analysisOf(base.answer)).joinToString("\n\n"),
                                trace = base.answer.trace.take(4) + composed.trace),
                                steps = base.steps + AgentStep(base.steps.size + 1,
                                    "جمع شرطیِ قیمت، مالیات و حمل از داده‌های نوع‌دار و فرض‌های صریح",
                                    "purchase.compose", emptyMap(),
                                    if (composed.refused) "مولفه‌ها ناقص‌اند" else "همهٔ مولفه‌های لازم مشخص‌اند"))
                        } else answerQuestion(resolution.effectiveQuestion, start.history,
                            resolution.forceFresh)
                    val answer = if (resolution.usedHistory) outcome.answer.copy(
                        trace = listOf(resolution.note) + outcome.answer.trace
                    ) else outcome.answer
                    repos.chatComplete(start.turn.id, resolution.effectiveQuestion, answer)
                    outcome.copy(answer = answer) to resolution
                }.onFailure { error ->
                    runCatching { repos.chatFail(start.turn.id, error.message ?: "پاسخ به پایان نرسید؛ دوباره تلاش کنید.") }
                }
            }
            answerStage = null
            searchRoute = null
            // The saved answer (or a failed user turn) is loaded from the same database that survives
            // an APK update. Never show an unsaved answer as though it were durable.
            val saved = withContext(Dispatchers.IO) { runCatching { chatSnapshot(start.threadId) } }
            saved.onSuccess { showChat(it, keepDiagnostics = result.isSuccess) }
                .onFailure { notice = "خواندن پیام‌های ذخیره‌شده ناموفق بود: ${it.message}" }
            loading = false
            chatBusy = false
            result.onSuccess { (outcome, _) ->
                learnInBackground()
                steps = outcome.steps
                growth = Growth.report(repos.knowledgeAll(800), tools.goalsNow(), System.currentTimeMillis())
                refreshSecondary()
            }.onFailure { notice = "پاسخ به پایان نرسید؛ پیام روی گوشی ماند: ${it.message ?: "خطای نامشخص"}" }
        }
        return true
    }

    /**
     * The agent loop: data commands, local catalog, memory and web research, then learning.
     * It receives the *resolved* question, before decision and evidence gathering.
     */
    private fun answerQuestion(question: String, prior: List<ChatTurn>, forceFresh: Boolean): AgentOutcome {
            LocalCommandRoute.calculate(question)?.let { expression ->
                val answer = SafeCalculator.answer(expression)
                return AgentOutcome(answer, listOf(AgentStep(1, "محاسبهٔ محدود روی همین دستگاه", "calculator",
                    emptyMap(), if (answer.refused) "عبارت رد شد" else "فقط عبارت حسابی اجرا شد")), emptyList())
            }
            LocalCommandRoute.removedDocumentsRequest(question)?.let {
                val answer = Answer(
                    intent = "feature.unavailable",
                    text = "اتصال به سرور خصوصی و پرسش از اسناد آن از این نسخه حذف شده است. برای جستجوی عمومی، پرسش را بدون پیشوند «از اسنادم:» بفرست.",
                    refused = true,
                    missing = listOf("قابلیت اسناد روی سرور خصوصی در برنامه وجود ندارد"),
                    trace = listOf("هیچ پرسش یا فایلی به سروری ارسال نشد.")
                )
                return AgentOutcome(answer, listOf(AgentStep(
                    1, "درخواست سند خصوصی", "feature.removed", emptyMap(),
                    "قابلیت غیرفعال است؛ هیچ اتصال یا درخواست شبکه‌ای انجام نشد"
                )), emptyList())
            }
            // v0.11 + v0.19: «من فروشگاه تی‌شرت و شلوار هستم» یک پرسش نیست، یک معرفی است. برنامه از آن
            // بستهٔ دانش می‌سازد و ذخیره می‌کند؛ از آن به بعد همان مسیر بی‌حوزه جواب می‌دهد.
            // v0.19 — چنین مفاهیمی فقط با الگوی معرفی صریح تشخیص داده می‌شوند؛ جمله‌ای مثل «قیمت بازار …»
            // نباید به معرفیِ بازار تبدیل شود و پاسخ عادی را نگیرد.
            val setupText = ir.aai.hushyar.domain.DomainPacks.DomainSetup.describe(question)
            if (setupText != null) {
                repos.putPreference(ir.aai.hushyar.domain.AnyDomainBrain.CUSTOM_DOMAIN_KEY, setupText)
                val built = ir.aai.hushyar.domain.DomainPacks.fromDescription(setupText)
                val entities = built?.entities?.joinToString("، ") { it.label }.orEmpty()
                val attrs = built?.entities?.firstOrNull()?.attributes?.joinToString("، ") { it.label }.orEmpty()
                return ir.aai.hushyar.domain.AgentOutcome(
                    answer = ir.aai.hushyar.domain.Answer(
                        intent = "domain.setup",
                        text = "بازار تو ثبت شد: ${built?.name ?: setupText.take(40)}",
                        bullets = listOf(
                            "کالاها: $entities",
                            if (attrs.isNotBlank()) "ویژگی‌هایی که دنبالشان می‌گردم: $attrs" else "",
                            "از این به بعد قیمت و ویژگی این کالاها را می‌پرسم؛ هر چه پیدا کنم در دانش ذخیره می‌شود و دفعهٔ بعد بدون جستجو جواب می‌دهم.",
                            "برای عوض کردنش کافی است دوباره بگویی «من فروشگاه … هستم»."
                        ).filter { it.isNotBlank() },
                        confidence = 0.9,
                        lang = "fa",
                        trace = listOf("domain.setup → بستهٔ دانش از توضیح کاربر ساخته و ذخیره شد")
                    ),
                    steps = listOf(
                        ir.aai.hushyar.domain.AgentStep(
                            1, "معرفی بازار را خواندم و بستهٔ دانش ساختم", "domain.setup",
                            mapOf("custom" to "1"), "کالاها: $entities"
                        )
                    ),
                    actions = listOf("preference.write:${ir.aai.hushyar.domain.AnyDomainBrain.CUSTOM_DOMAIN_KEY}")
                )
            }

            // Manual knowledge is read with the same scorer as stored knowledge: the agent sees
            // the user's manual RAG as fresh-enough, long-lived rows (never as current price evidence).
            val manualAwareKnowledgeAnswerable = { q: String, limit: Int ->
                ir.aai.hushyar.domain.ManualRag.answerable(
                    q, repos.knowledgeAnswerable(q, System.currentTimeMillis(), limit),
                    store.manualRag.list(), System.currentTimeMillis(), limit
                )
            }

            // v0.9: the local model is the brain. It is told the market, the standing goals and how
            // much is already stored, then chooses one action; the code below only carries it out.
            // Without a model — or when the model answers with something unusable — the same
            // decision comes from LocalPlanner.heuristic, and `fromModel` records which one it was.
            val langForPlan = if (question.any { it in '\u0600'..'\u06FF' }) "fa" else "en"
            val known = repos.knowledgeAll(800)
            val goals = tools.goalsNow()
            val briefing = AgentBriefing(
                request = question,
                lang = langForPlan,
                goals = goals,
                marketName = pack?.name.orEmpty(),
                marketSells = pack?.categories?.take(3)?.joinToString("، ").orEmpty(),
                knownFacts = known.size,
                knownDomains = known.map { it.domain }.filter { it.isNotBlank() }.distinct().size,
                memoryHit = manualAwareKnowledgeAnswerable(question, 3).isNotEmpty(),
                topFacts = manualAwareKnowledgeAnswerable(question, 3)
                    .map { it.claim },
                marketAttributes = pack?.attributes?.map { it.label }.orEmpty(),
                gaps = known.isEmpty().let { if (it) listOf("چیزی ذخیره نشده") else emptyList() },
                dialogue = prior.takeLast(4).map { "کاربر: ${it.question.take(70)}؛ پاسخ: ${it.answer?.text?.take(80).orEmpty()}" }
            )
            // کاربر خودش نشانی داده است: *پیش* از مدل و پویش/یادگیریِ خودکار همان صفحه‌ها را
            // باز می‌کنیم. مدل کوچک نه قیمت را استخراج می‌کند و نه حق ساختن عدد دارد.
            val handedSources = UrlIngest.hasLinks(question) && UrlIngest.asksPrice(question)
            // v0.19: whether to search is no longer a decision — every question is searched first. So
            // the planner only names the kind of work; it runs on its rules, not on the model (the
            // measured 0.6B never returned an action word, and each try cost seconds on a phone).
            val planned = if (handedSources) {
                AgentDecision(LocalAction.RESEARCH, question, "اول نشانی‌های داخل پرسش را باز کن", false)
            } else if (forceFresh) {
                AgentDecision(LocalAction.RESEARCH, question, "درخواست بررسی تازه؛ پاسخ ذخیره‌شده کافی نیست", false)
            } else LocalPlanner.decide(
                request = question,
                lang = langForPlan,
                briefing = briefing,
                generator = null,
                spec = localModel.spec
            )
            val decision = when {
                ir.aai.hushyar.domain.SearchFirst.isSmallTalk(question) ->
                    AgentDecision(LocalAction.GREET, question, "فقط سلام و احوال‌پرسی است؛ پرسشی برای جستجو ندارد", false)
                planned.action == LocalAction.GREET || planned.action == LocalAction.ANSWER_MEMORY ->
                    AgentDecision(LocalAction.RESEARCH, question, "اول جستجو؛ دانش ذخیره‌شده فقط شاهد کمکی است", false)
                else -> planned
            }
            lastDecision = decision
            repos.log("brain", "local", "${decision.action.name} → ${decision.reason}", decision.query.take(120))

            if (decision.action == LocalAction.GREET) {
                // Pure talk only. With no opted-in model (or a generation failure), use a clearly
                // labelled local greeting instead of sending a greeting to web search.
                val chat = if (localModel.usingForAnswers && engine.ready)
                    runCatching { LocalChatter(engine, localModel.spec).reply(question, langForPlan, prior) }.getOrNull()
                else null
                val text = chat?.text?.trim()?.takeIf { it.isNotBlank() }
                val template = when {
                    Text.normalize(question).contains("ممنون") || Text.normalize(question).contains("مرسی") ->
                        "خواهش می‌کنم. اگر سؤال بعدی به همین موضوع مربوط است، ادامه بده."
                    Text.normalize(question).contains("خداحافظ") -> "خدانگهدار! این گفت‌وگو روی گوشی‌ات می‌ماند."
                    else -> "سلام! سؤالت را بپرس؛ برای عدد و قیمت فقط با شاهد پاسخ می‌دهم."
                }
                return AgentOutcome(
                    answer = Answer(
                        intent = if (text != null) "chat/local" else "chat/template",
                        text = text ?: template,
                        lang = "fa",
                        confidence = 0.2,
                        trace = listOf(if (text != null) "گفت‌وگوی مدل محلی؛ شاهد وب ندارد"
                            else "پاسخ قالبی محلی؛ مدل فعال نبود یا پاسخی نداد؛ شاهد وب ندارد")
                    ),
                    steps = listOf(ir.aai.hushyar.domain.AgentStep(
                        1, "گفت‌وگوی ساده — ${decision.reason}",
                        if (text != null) "brain/local-model" else "brain/rules",
                        mapOf("action" to decision.action.name), "بدون جستجو، بدون شاهد"
                    )), actions = emptyList()
                )
            }
            // v0.8: a knowledge request ("یاد بگیر…", "همه‌چیز درباره…") runs the full study loop
            // first — every engine, layered — so the answer below is built from fresh material
            // that also stays for later questions. (Once: the two triggers used to run it twice.)
            val asksStudy = !handedSources && !forceFresh && StudyTrigger.wantsStudy(question)
            if (asksStudy || decision.action == LocalAction.STUDY) {
                val topic = if (asksStudy) StudyTrigger.topicOf(question) else decision.query.ifBlank { question }
                val langTag = if (topic.any { it in '\u0600'..'\u06FF' }) "fa" else "en"
                val brain = if (localModel.usingForAnswers && engine.ready) LocalBrain(engine, localModel.spec) else null
                answerStage = "مطالعهٔ موضوع در وب"
                runCatching { tools.deepStudy(topic, langTag, StudyBudget.byName(repos.researchDepth()), brain) }
            }
            val spec = localModel.spec
            // v0.11: بستهٔ دانشی که از حرف خودِ کاربر ساخته شده، و مدل محلی در نقش یادگیرنده —
            // نه فقط بازنویس جمله.
            val customDomain = runCatching {
                repos.preference(ir.aai.hushyar.domain.AnyDomainBrain.CUSTOM_DOMAIN_KEY)
                    ?.let { ir.aai.hushyar.domain.DomainPacks.fromDescription(it) }
            }.getOrNull()
            val learningGenerator = if (localModel.usingForAnswers && engine.ready) engine else null
            // v0.19: search → find the answer → answer with an analysis, for every question.
            var outcome = ir.aai.hushyar.domain.SearchFirst(
                tools,
                customDomain = customDomain,
                generator = learningGenerator,
                modelSpec = spec,
                directive = directive(),
                quick = directModel,
                onStage = { answerStage = it.fa }
            ).answer(question, forceFresh = forceFresh)
            val brainStep = ir.aai.hushyar.domain.AgentStep(
                index = 0,
                thought = "هستهٔ محلی: ${decision.action.fa} — ${decision.reason}",
                tool = if (decision.fromModel) "brain/local-model" else "brain/rules",
                args = mapOf("action" to decision.action.name, "query" to decision.query.take(120)),
                observation = briefing.prompt().take(400)
            )
            outcome = outcome.copy(steps = listOf(brainStep) + outcome.steps.mapIndexed { i, s -> s.copy(index = i + 1) })
            // لاگ واقعاً پیش‌فرض خاموش است: نه فقط جدول audit، بلکه فایل QA و جدول event هم
            // خودبه‌خود نوشته نمی‌شوند. خروجی صریحِ کاربر همچنان با دکمهٔ خودش ساخته می‌شود.
            if (repos.loggingEnabled()) {
                val transcript = Markdown.answer(question, outcome.answer, outcome.steps, System.currentTimeMillis())
                val file = store.writeLog("qa-${store.stamp()}", transcript)
                repos.audit("agent", "qa.answer", outcome.answer.intent, "refused=${outcome.answer.refused} md=${file.name}")
            }
            // v0.5: learn from the question we just answered — a light pass on the same question, so
            // the next similar one is faster (a case hit costs zero network rounds).
            // v0.10: پاسخ‌های «کالا/قیمت» از جدول و محاسبه آمده‌اند و مقدارشان تاریخ دارد؛
            // فرستادنشان به پروندهٔ پاسخ‌ها باعث می‌شد سؤال بعدی قیمت کهنه را از پرونده بخواند.
            val isMaterialAnswer = outcome.answer.intent.startsWith("material.")
            // v0.19: it runs after the answer is on screen (see [ask]); the user no longer waits for it.
            learnFrom = question.takeIf { !outcome.answer.refused && !isMaterialAnswer && !handedSources }
            return outcome
    }

    private fun refreshSecondary() {
        io({
            val plan = tools.researchPlan()
            val progress = tools.planProgress()
            val cases = repos.casesAll()
            val goalsNow = tools.goalsNow()
            Secondary(
                memory = repos.memoryAll(300),
                events = repos.events(200),
                backups = store.listBackups().map { it.name },
                knowledge = repos.knowledgeAll(5000),
                totalKnowledge = repos.countKnowledge(),
                depth = repos.researchDepth(),
                planLines = plan.describe(progress.statuses()),
                planRatio = plan.ratio(progress.statuses()),
                planGoal = plan.goal,
                caseSummary = ir.aai.hushyar.domain.CaseStore.summary(cases, System.currentTimeMillis()),
                caseCount = cases.size,
                goals = goalsNow,
                probes = tools.lastProbe(),
                engineCount = ir.aai.hushyar.domain.Engines.all.size
            )
        }) {
            growth = Growth.report(it.knowledge, it.goals, System.currentTimeMillis())
            apply(it)
        }
    }

    private data class Secondary(
        val memory: List<MemoryItem>,
        val events: List<LogEvent>,
        val backups: List<String>,
        val knowledge: List<KnowledgeItem>,
        val totalKnowledge: Int = 0,
        val depth: String,
        val planLines: List<String> = emptyList(),
        val planRatio: Double = 0.0,
        val planGoal: String = "",
        val caseSummary: String = "",
        val caseCount: Int = 0,
        val goals: List<String> = emptyList(),
        val probes: List<Triple<String, Boolean, Int>> = emptyList(),
        val engineCount: Int = 0
    )

    private fun apply(snapshot: Secondary) {
        memories = snapshot.memory
        events = snapshot.events
        backupFiles = snapshot.backups
        knowledge = snapshot.knowledge
        totalKnowledgeCount = snapshot.totalKnowledge
        researchDepth = snapshot.depth
        goals = snapshot.goals
        manualRagItems = store.manualRag.list()
        manualRagStatus = manualRagStatusLine(store.manualRag.list())
        probes = snapshot.probes
        engineCount = snapshot.engineCount
        planLines = snapshot.planLines
        planRatio = snapshot.planRatio
        planGoal = snapshot.planGoal
        caseSummary = snapshot.caseSummary
        caseCount = snapshot.caseCount
        dataFiles = store.inventory()
    }

    fun refreshData() = refreshSecondary()

    /**
     * Register the goal in the user's own words. From here the plan exists even with no market pack,
     * and the scheduled job continues it without being asked.
     */
    fun setGoal(text: String) {
        val clean = text.trim()
        if (clean.length < 3) {
            notice = "هدف خیلی کوتاه است؛ یک جمله بنویس."
            return
        }
        io({ tools.setGoal(clean) }) { plan ->
            notice = "هدف ثبت شد؛ ${plan.layers.size} لایه برای کاوش ساخته شد."
            refreshSecondary()
        }
    }

    /** Ask every known engine one question and show which ones actually answered. */
    fun testEngines() {
        if (probing) return
        probing = true
        val query = goals.firstOrNull() ?: chatTurns.lastOrNull { it.answer != null }?.question ?: "قیمت گوشی"
        io({ tools.probeEngines(query) }) { result ->
            probing = false
            probes = result.map { Triple(it.id, it.ok, it.hits) }
            val ok = result.count { it.ok }
            notice = "آزمون موتورها: $ok از ${result.size} موتور جواب دادند."
            refreshSecondary()
        }
    }

    /**
     * One bounded slice of autonomous exploration, on demand. Same code path the scheduler uses, so
     * what the button does and what happens in the background are the same thing.
     */
    fun exploreNow() {
        if (proactiveRunning) return
        proactiveRunning = true
        io({ proactive.tick() }) { outcome ->
            proactiveRunning = false
            lastProactive = when {
                outcome == null -> "پلان تازه‌ای برای کاوش نیست (یا کامل شده)."
                else -> "لایه‌های اجراشده: ${outcome.ranLayers.joinToString("، ").ifBlank { "—" }}؛ " +
                    "پرسش ${outcome.queries.size}، صفحه ${outcome.pages.size}، آموخته ${outcome.learned.size}؛ " +
                    "توقف: ${outcome.stop}"
            }
            notice = lastProactive
            refreshSecondary()
        }
    }

    fun closeProactiveNotice() {
        lastProactive = null
    }

    // ---------- data control: edit and delete individual records ----------

    fun updateMemory(item: MemoryItem, newText: String, category: String) {
        io({
            repos.updateMemory(item.copy(text = newText.trim(), category = category))
            repos.log("memory", "user", "ویرایش دستی یادسپاری", item.id)
            Unit
        }) {
            notice = "یادسپاری ویرایش شد."
            refreshSecondary()
        }
    }

    fun deleteMemory(id: String) {
        io({ repos.deleteMemory(id); Unit }) {
            notice = "یادسپاری حذف شد."
            refreshSecondary()
        }
    }

    fun editListing(listing: Listing, newTitle: String, newPrice: String) {
        val current = pack
        io({
            val parsed = if (current != null) PriceParser.parse(newPrice, current.priceRules) else null
            val updated = listing.copy(
                title = newTitle.trim().ifBlank { listing.title },
                titleNorm = Text.normalize(newTitle.trim().ifBlank { listing.title }),
                priceRaw = newPrice.trim().ifBlank { listing.priceRaw },
                priceIrt = parsed?.irt ?: listing.priceIrt,
                priceNote = parsed?.note ?: listing.priceNote
            )
            repos.updateListing(updated)
            Unit
        }) {
            notice = "آگهی ویرایش شد."
            refresh()
        }
    }

    // ---------- memory, backup, logs ----------

    // ---------- knowledge store ----------

    fun deleteKnowledge(id: String) {
        io({ repos.deleteKnowledge(id); Unit }) {
            notice = "دانسته حذف شد."
            refreshSecondary()
        }
    }

    fun updateKnowledge(item: KnowledgeItem, claim: String, category: String) {
        io({
            repos.updateKnowledge(item.copy(claim = claim.trim().ifBlank { item.claim }, category = category))
            repos.log("knowledge", "user", "ویرایش دستی دانسته", item.id)
            Unit
        }) {
            notice = "دانسته ویرایش شد."
            refreshSecondary()
        }
    }

    fun chooseResearchDepth(name: String) {
        io({ repos.setResearchDepth(name); Unit }) {
            researchDepth = name
            notice = when (name) {
                "quick" -> "عمق پژوهش: سریع (۲ دور، تا ۴ صفحه)"
                "deep" -> "عمق پژوهش: عمیق (۵ دور، تا ۱۴ صفحه)"
                else -> "عمق پژوهش: متعادل (۳ دور، تا ۸ صفحه)"
            }
        }
    }

    /** Re-research everything that went stale ("تا زمانی که لازم است جستجو کن"). */
    fun refreshKnowledge() = ask("بروزرسانی کن")

    fun knowledgeSummary(): String = KnowledgeBank.summary(knowledge, System.currentTimeMillis())

    fun consolidateMemory() {
        io({
            val all = repos.memoryAll(2000)
            val result = MemoryBank.consolidate(all)
            for (item in result.merged) repos.updateMemory(item)
            for (id in result.droppedIds) repos.deleteMemory(id)
            repos.log("memory", "user", "یکپارچه‌سازی حافظه", "ادغام=${result.merged.size} حذف=${result.droppedIds.size}")
            result
        }) { result ->
            notice = "ادغام شد: ${result.merged.size} رکورد، حذف تکراری: ${result.droppedIds.size}"
            refreshSecondary()
        }
    }

    /** Save every knowledge row, with its metadata and checksum, directly to a user-chosen file. */
    fun exportKnowledgeToUri(uri: android.net.Uri) {
        if (loading || chatBusy) { notice = "تا پایان کار جاری برای ذخیرهٔ دانش صبر کن."; return }
        io({
            val (json, info) = BackupService.createKnowledgeJson(repos, BuildConfig.VERSION_NAME)
            val bytes = store.writeText(uri, json)
            require(bytes == json.toByteArray(Charsets.UTF_8).size.toLong()) { "فایل دانش کامل نوشته نشد" }
            val verified = Backup.inspectKnowledge(store.readText(uri))
            require(verified.sha256 == info.sha256 && verified.counts == info.counts) { "تأیید فایل ذخیره‌شده ناموفق بود" }
            info to bytes
        }) { (info, bytes) ->
            notice = "دانش در فایل انتخاب‌شده ذخیره و دوباره بررسی شد: ${info.counts["knowledge"] ?: 0} رکورد، " +
                "${ir.aai.hushyar.core.Text.num(bytes)} بایت، SHA-256 ${info.sha256.take(16)}…"
        }
    }

    /** Import only the knowledge table. Merge is safe by default; replace never touches settings or chats. */
    fun importKnowledgeFromUri(uri: android.net.Uri, replaceExisting: Boolean) {
        if (loading || chatBusy) { notice = "تا پایان کار جاری برای ورود دانش صبر کن."; return }
        io({ BackupService.restoreKnowledge(repos, store.readText(uri), replaceExisting) }) { result ->
            val stats = result.stats
            notice = if (replaceExisting) {
                "دانش جایگزین شد: ${stats.totalAfter} رکورد وارد شد؛ ردیف‌های قبلی (${stats.removed}) فقط از جدول دانش حذف شدند. " +
                    "تنظیمات، گفتگوها و فایل‌های دیگر دست‌نخورده‌اند."
            } else {
                "ورود دانش کامل شد: ${stats.added} تازه، ${stats.updated} هم‌شناسه جایگزین، " +
                    "مجموع ${stats.totalAfter}. تنظیمات و گفتگوها دست‌نخورده‌اند."
            }
            refreshSecondary()
        }
    }

    /** Export app preferences and non-secret connection locations, not the knowledge database. */
    fun exportSettingsToUri(uri: android.net.Uri) {
        if (loading || chatBusy) { notice = "تا پایان کار جاری برای ذخیرهٔ تنظیمات صبر کن."; return }
        io({
            val (json, info) = BackupService.createSettingsJson(repos, store, BuildConfig.VERSION_NAME)
            val bytes = store.writeText(uri, json)
            require(bytes == json.toByteArray(Charsets.UTF_8).size.toLong()) { "فایل تنظیمات کامل نوشته نشد" }
            val verified = Backup.inspectSettings(store.readText(uri))
            require(verified.sha256 == info.sha256 && verified.counts == info.counts) { "تأیید فایل تنظیمات ذخیره‌شده ناموفق بود" }
            info to bytes
        }) { (info, bytes) ->
            notice = "تنظیمات در فایل انتخاب‌شده ذخیره و تأیید شد: ${info.counts["preferences"] ?: 0} مورد، " +
                "${ir.aai.hushyar.core.Text.num(bytes)} بایت، SHA-256 ${info.sha256.take(16)}… " +
                "توکن‌های دسترسی داخل فایل نیستند."
        }
    }

    /** Restore settings without replacing knowledge, conversations, or the user's local model files. */
    fun importSettingsFromUri(uri: android.net.Uri, replaceExisting: Boolean = true) {
        if (loading || chatBusy) { notice = "تا پایان کار جاری برای بازیابی تنظیمات صبر کن."; return }
        io({ BackupService.restoreSettings(repos, store, store.readText(uri), replaceExisting) }) { result ->
            reloadBackend()
            val modelId = repos.preference(KEY_MODEL_ID) ?: ModelCatalog.recommended.id
            val swap = modelId != localModel.specId
            localModel = localModel.copy(
                specId = modelId,
                usingForAnswers = repos.preference(KEY_MODEL_USE) == "1"
            )
            reloadModels()
            viewModelScope.launch {
                if (swap) withContext(Dispatchers.IO) { engine.unload() }
                autoLoadModel()
                refreshLocal()
            }
            directModel = repos.preference(KEY_DIRECT_MODEL) == "1"
            researchDepth = repos.researchDepth()
            huggingFaceDatasetUrl = store.huggingFace.datasetUrl()
            huggingFaceTokenConfigured = store.huggingFace.hasToken()
            huggingFaceStatus = ir.aai.hushyar.domain.HuggingFaceRag.statusLine(repos)
            searxngUrl = effectiveSearxngUrl()
            edgeSearchUrl = effectiveEdgeUrl()
            tavilyTokenConfigured = store.tavily.hasToken()
            refreshLocal()
            refreshSecondary()
            notice = "تنظیمات بازیابی شد (${result.preferenceCount} مورد؛ ${if (replaceExisting) "جایگزینی" else "ادغام"}). " +
                "دانش و گفتگوها تغییر نکردند. توکن‌های HF و Tavily در فایل نیستند و روی دستگاه دیگر باید دوباره وارد شوند."
        }
    }

    fun backup() {
        io({ BackupService.createDetailed(repos, store, BuildConfig.VERSION_NAME) }) { result ->
            notice = "بک‌آپ ساخته شد: ${result.file.name}\n${BackupService.summary(result.info)}\nبرای نگه‌داشتن بیرون از اپ، دکمهٔ «ذخیره بیرون از اپ» را بزن."
            lastMarkdown = result.markdown
            refreshSecondary()
        }
    }

    /** A private backup dies with an uninstall. Let the user save the ZIP outside the app. */
    fun exportBackupToUri(name: String, uri: android.net.Uri) {
        io({
            val file = store.backupDir.listFiles()?.firstOrNull { it.name == name && it.extension == "zip" }
                ?: throw IllegalArgumentException("فایل پشتیبان پیدا نشد")
            val output = store.openOutput(uri) ?: throw IllegalStateException("محل ذخیره باز نشد")
            val copied = output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
            require(copied == file.length()) { "کپی پشتیبان ناقص بود" }
            copied
        }) { copied ->
            notice = "پشتیبان بیرون از اپ ذخیره شد (${ir.aai.hushyar.core.Text.num(copied)} بایت). پیش از حذف اپ سالم‌بودن فایل را بررسی کن."
        }
    }

    fun exportMarkdown() {
        io({
            val md = Markdown.fullBrain(
                items = repos.memoryAll(2000),
                events = repos.events(500),
                audits = repos.auditsAll(500),
                packs = repos.packs(),
                listingCount = repos.listings().size,
                generatedAt = System.currentTimeMillis(),
                knowledge = repos.knowledgeAll(5000)
            )
            val file = store.writeLog("hushyar-brain-${store.stamp()}", md)
            repos.log("log", "user", "خروجی دفتر هوش", file.name)
            md to file.name
        }) { (md, name) ->
            lastMarkdown = md
            notice = "دفتر هوش به Markdown ذخیره شد: $name"
            refreshSecondary()
        }
    }

    fun restore(json: String) {
        if (chatBusy) { notice = "تا پایان پاسخ جاری برای بازیابی صبر کن."; return }
        io({ BackupService.restore(repos, json) }) { info ->
            notice = "بازیابی انجام شد.\n${BackupService.summary(info)}"
            reloadChats()
            refreshSecondary()
            refresh()
        }
    }

    fun restoreFromText(text: String) {
        if (text.isBlank()) { notice = "متن پشتیبان خالی است."; return }
        restore(text)
    }

    fun restoreBackupFile(name: String) {
        if (chatBusy) { notice = "تا پایان پاسخ جاری برای بازیابی صبر کن."; return }
        io({
            val file = store.backupDir.listFiles()?.firstOrNull { it.name == name }
                ?: throw IllegalArgumentException("فایل پیدا نشد: $name")
            BackupService.restoreFromFile(repos, store, file)
        }) { info ->
            notice = "بازیابی از $name انجام شد.\n${BackupService.summary(info)}"
            reloadChats()
            refreshSecondary()
            refresh()
        }
    }

    fun restoreFromUri(uri: android.net.Uri) {
        if (chatBusy) { notice = "تا پایان پاسخ جاری برای بازیابی صبر کن."; return }
        io({ BackupService.restoreFromUri(repos, store, uri) }) { info ->
            notice = "بازیابی از فایل انجام شد.\n${BackupService.summary(info)}"
            reloadChats()
            refreshSecondary()
            refresh()
        }
    }

    fun inspectBackupText(text: String) {
        io({ BackupService.inspect(text) }) { info ->
            notice = BackupService.summary(info)
        }
    }

    fun readBackupPreview(name: String) {
        io({
            val file = store.backupDir.listFiles()?.firstOrNull { it.name == name }
                ?: throw IllegalArgumentException("فایل پیدا نشد")
            if (file.extension == "json") file.readText(Charsets.UTF_8) else store.readBackup(file)
        }) { json ->
            notice = BackupService.summary(BackupService.inspect(json))
        }
    }

    fun clearSteps() {
        steps = emptyList()
    }

    fun resetAll() {
        if (chatBusy || loading) { notice = "تا پایان پاسخ جاری برای پاک‌سازی صبر کن."; return }
        io({ repos.resetEverything(); store.manualRag.clear(); Unit }) {
            manualRagItems = emptyList()
            manualRagStatus = manualRagStatusLine(emptyList())
            pack = null
            manifest = null
            listings = emptyList()
            products = emptyList()
            answers = emptyMap()
            chatThreads = emptyList()
            chatTurns = emptyList()
            selectedChatId = null
            lastAnswer = null
            lastDecision = null
            steps = emptyList()
            analysis = null
            notice = "داده‌های برنامه روی این گوشی پاک شد."
        }
    }

    fun interviewQuestions() = Interview.questions

    private data class Snapshot(
        val pack: MarketPack?,
        val listings: List<Listing>,
        val products: List<ProductGroup>,
        val answers: Map<String, String>,
        val packs: List<Triple<String, String, Int>>,
        val manifest: SelfManifest?
    )

    companion object {

        /** Preference keys: one model is remembered across restarts, plus the on/off switch. */
        const val KEY_MODEL_ID = "local_model_id"
        const val KEY_MODEL_USE = "local_model_use"
        /** The id of a model whose load has started and not returned; survives a native crash. */
        const val KEY_MODEL_LOADING = "engine_loading"
        /** v0.19: when on, the answer comes from the result snippets of one search; no pages are opened. */
        const val KEY_DIRECT_MODEL = "direct_model"

        /** v0.12: the backend page's own settings. */
        const val KEY_GOAL = "backend.goal"
        const val KEY_ENV = "backend.environment"
        const val KEY_DIRECTIVE = "backend.directive"
        const val KEY_SOURCES = "search.sources"

        fun factory(repos: Repos, store: Store): ViewModelProvider.Factory = AppViewModelFactory(repos, store)
    }
}
