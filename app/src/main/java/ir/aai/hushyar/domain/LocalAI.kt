package ir.aai.hushyar.domain

import ir.aai.hushyar.core.GgufHeader
import ir.aai.hushyar.core.MiniJson
import ir.aai.hushyar.core.Text as Txt

/**
 * The on-device language model, as a *value*: which GGUF files exist, how big they
 * are, what prompt template each family needs, and what the model is allowed to say.
 *
 * Everything in this file is pure Kotlin — no Android, no network, no JNI — so the
 * whole policy layer is unit-tested without a phone and without a 500 MB download.
 * The engine itself lives in `core/LlamaNative.kt` + `data/LocalModel.kt`.
 *
 * Design rule that keeps v0.6's guarantees intact: **the model never produces facts.**
 * It only re-phrases a draft that was already built from stored knowledge or cited web
 * pages. Every number in the sentence must already exist in that draft (see [Grounding]),
 * otherwise the answer falls back to the deterministic template and says why.
 */
data class ModelSpec(
    val id: String,
    val title: String,
    /** Chat-template family: "qwen2.5" (ChatML) or "gemma3". */
    val family: String,
    val fileName: String,
    val url: String,
    val bytes: Long,
    /** SHA-256 of the exact file at [url]; a download that does not match is deleted. */
    val sha256: String,
    val contextTokens: Int,
    val license: String,
    /** Honest quality note in Persian, shown before the user spends ~500 MB of data. */
    val note: String,
    val recommended: Boolean = false
) {
    val megabytes: Long get() = bytes / (1024 * 1024)
    val sizeLabel: String get() = "${Txt.num(megabytes)} مگابایت"

    /** True for a file the user brought from the phone: there is nowhere to download it from. */
    val custom: Boolean get() = CustomModels.isId(id)
}

/**
 * v0.19 — models the app has never heard of.
 *
 * The user trains their own GGUF; it has no link and no pin in [ModelCatalog]. What makes such a
 * file usable is not a hash we know in advance but a header the engine can read, so the spec is
 * *built from the file*: architecture → prompt template, real size, real SHA-256. The SHA-256 is
 * also the identity: importing the same file twice is one model, two different files are two.
 */
object CustomModels {

    private const val PREFIX = "custom-"
    private val ID = Regex("custom-[0-9a-f]{16}")

    fun isId(id: String?): Boolean = id != null && ID.matches(id)

    /** `general.architecture` → the chat template the prompts must be wrapped in. */
    fun familyOf(architecture: String?): String = when {
        architecture == null -> ModelCatalog.GENERIC_FAMILY
        architecture.startsWith("qwen3") -> "qwen3"
        architecture.startsWith("qwen2") -> "qwen2.5"
        architecture.startsWith("gemma3") -> "gemma3"
        else -> ModelCatalog.GENERIC_FAMILY
    }

    fun specOf(displayName: String?, header: GgufHeader, bytes: Long, sha256: String): ModelSpec {
        val id = PREFIX + sha256.lowercase().take(16)
        val shown = displayName.orEmpty().substringAfterLast('/').trim()
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it.dropLast(5) else it }
            .filter { it.code >= 32 }
        return ModelSpec(
            id = id,
            title = shown.ifBlank { header.name.orEmpty().trim() }.ifBlank { "مدل من" }.take(80),
            family = familyOf(header.architecture),
            fileName = "$id.gguf",
            url = "",
            bytes = bytes,
            sha256 = sha256.lowercase(),
            contextTokens = 4_096,
            license = "فایل خودت",
            note = "از حافظهٔ گوشی اضافه شده؛ معماری ${header.architecture ?: "نامعلوم"}، " +
                "${Txt.num(header.tensorCount)} تانسور. لینک دانلود ندارد، پس پیش از حذف، فایل اصلی را نگه دار."
        )
    }

    /** One small JSON next to the weights: the file and what we know about it live together. */
    fun encode(spec: ModelSpec): String = MiniJson.write(
        MiniJson.obj(
            "id" to MiniJson.str(spec.id),
            "title" to MiniJson.str(spec.title),
            "family" to MiniJson.str(spec.family),
            "bytes" to MiniJson.str(spec.bytes.toString()),
            "sha256" to MiniJson.str(spec.sha256),
            "note" to MiniJson.str(spec.note)
        ),
        pretty = false
    )

    fun decode(text: String): ModelSpec? = runCatching {
        val root = MiniJson.parse(text).fieldsOrEmpty
        val id = root["id"]?.asStringOrNull()?.takeIf { isId(it) } ?: return null
        val sha = root["sha256"]?.asStringOrNull()?.takeIf { it.startsWith(id.removePrefix(PREFIX)) } ?: return null
        ModelSpec(
            id = id,
            title = root["title"]?.asStringOrNull().orEmpty().ifBlank { "مدل من" },
            family = root["family"]?.asStringOrNull() ?: ModelCatalog.GENERIC_FAMILY,
            fileName = "$id.gguf",
            url = "",
            bytes = root["bytes"]?.asStringOrNull()?.toLongOrNull()?.takeIf { it > 0 } ?: return null,
            sha256 = sha,
            contextTokens = 4_096,
            license = "فایل خودت",
            note = root["note"]?.asStringOrNull().orEmpty()
        )
    }.getOrNull()
}

/**
 * Three real, downloadable GGUF files. Sizes and SHA-256 values were read from the
 * hosting API (`x-linked-size` / `x-linked-etag`) and one of them was downloaded and
 * hashed end-to-end, so the pins are verified facts, not guesses.
 */
object ModelCatalog {

    const val HOST = "https://huggingface.co"

    val all: List<ModelSpec> = listOf(
        ModelSpec(
            id = "gemma-3-270m",
            title = "Gemma 3 270M (Q8_0)",
            family = "gemma3",
            fileName = "gemma-3-270m-it-Q8_0.gguf",
            url = "$HOST/ggml-org/gemma-3-270m-it-GGUF/resolve/main/gemma-3-270m-it-Q8_0.gguf",
            bytes = 291_545_600L,
            sha256 = "0ef57d2c838458a1952664260dcba38e5bdda37494f3af732f06e4add24068e3",
            contextTokens = 4096,
            license = "Gemma Terms of Use",
            note = "کوچک‌ترین گزینه (۲۹۱ مگابایت) و سریع حتی روی گوشی ضعیف؛ فارسی آن ضعیف است " +
                "و بیشتر جمله می‌سازد تا این‌که داده را خلاصه کند. برای آزمایش کارکرد موتور."
        ),
        ModelSpec(
            id = "qwen2.5-0.5b",
            title = "Qwen2.5 0.5B Instruct (Q4_K_M)",
            family = "qwen2.5",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            url = "$HOST/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            bytes = 491_400_032L,
            sha256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "پیشنهاد پیش‌فرض: فارسی را می‌فهمد و می‌نویسد، ۴۹۱ مگابایت، روی گوشی متوسط " +
                "چند توکن در ثانیه. مجوز Apache-2.0، بدون محدودیت استفاده."
        ),
        ModelSpec(
            id = "qwen2.5-0.5b-q4_0",
            title = "Qwen2.5 0.5B Instruct (Q4_0)",
            family = "qwen2.5",
            fileName = "qwen2.5-0.5b-instruct-q4_0.gguf",
            url = "$HOST/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_0.gguf",
            bytes = 428_730_208L,
            sha256 = "7671c0c304e6ce5a7fc577bcb12aba01e2c155cc2efd29b2213c95b18edaf6ed",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "همان مدل با کوانت کم‌حجم‌تر: ۴۰۹ مگابایت (۶۰ مگابایت کمتر از Q4_K_M). " +
                "کیفیت کمی پایین‌تر است ولی برای یک جملهٔ بازنویسی کافی."
        ),
        ModelSpec(
            id = "qwen2.5-1.5b",
            title = "Qwen2.5 1.5B Instruct (Q4_K_M)",
            family = "qwen2.5",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            url = "$HOST/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            bytes = 1_117_320_736L,
            sha256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "بهترین کیفیت فارسی این فهرست، ولی ۱٫۱ گیگابایت دانلود و حدود ۲ گیگابایت RAM؛ " +
                "برای گوشی‌های جدید. کارکرد بدون آن هم کامل است."
        ),
        // ---- v0.11: مدل‌های بزرگ‌تر. اندازه و SHA-256 همه از API خودِ HuggingFace خوانده شده ----
        ModelSpec(
            id = "gemma-3-1b-q4km",
            title = "Gemma 3 1B Instruct (Q4_K_M)",
            family = "gemma3",
            fileName = "gemma-3-1b-it-Q4_K_M.gguf",
            url = "$HOST/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
            bytes = 806_058_272L,
            sha256 = "8270790f3ab69fdfe860b7b64008d9a19986d8df7e407bb018184caa08798ebd",
            contextTokens = 32_768,
            license = "Gemma Terms of Use",
            note = "گام بعدی بعد از ۲۷۰M: ۱ میلیارد پارامتر، ۸۰۶ مگابایت. فارسی را بهتر می‌فهمد و " +
                "برای «انتخاب کار» و «استخراج ویژگی» قابل اتکاتر است. حدود ۱٫۵ گیگابایت RAM."
        ),
        ModelSpec(
            id = "qwen3-1.7b-q4km",
            title = "Qwen3 1.7B (Q4_K_M)",
            family = "qwen3",
            fileName = "Qwen3-1.7B-Q4_K_M.gguf",
            url = "$HOST/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
            bytes = 1_107_409_472L,
            sha256 = "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "۱٫۷ میلیارد پارامتر، ۱٫۱ گیگابایت، مجوز Apache-2.0. برای گوشی‌های ۴ گیگابایت " +
                "به بالا؛ سرعت چند توکن در ثانیه است، پس برای تصمیم و استخراج ساخته شده نه نوشتن متن بلند."
        ),
        ModelSpec(
            id = "llama-3.2-3b-q4km",
            title = "Llama 3.2 3B Instruct (Q4_K_M)",
            family = "generic",
            fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            url = "$HOST/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            bytes = 2_019_377_696L,
            sha256 = "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
            contextTokens = 8_192,
            license = "Llama 3.2 Community License",
            note = "بزرگ‌ترین گزینهٔ فهرست: ۳ میلیارد پارامتر، ۲ گیگابایت دانلود و حدود ۳ گیگابایت " +
                "RAM. روی گوشی ۳۲ بیتی عملاً کند است؛ فقط برای گوشی قوی. فارسی آن از Qwen ضعیف‌تر است."
        ),
        // ---- v0.11.3: مدل‌هایی که در سقفِ واقعیِ گوشیِ ۳۲بیتی جا می‌شوند ----
        // اندازه و SHA-256 از API خودِ HuggingFace خوانده شده؛ سربرگ هر فایل هم اینجا باز و
        // بررسی شده (معماری: qwen3 / llama / qwen2).
        ModelSpec(
            id = "qwen3-0.6b-q8",
            title = "Qwen3 0.6B (Q8_0)",
            family = "qwen3",
            fileName = "Qwen3-0.6B-Q8_0.gguf",
            url = "$HOST/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q8_0.gguf",
            bytes = 639_447_744L,
            sha256 = "e150ed544dfe6016930c026a93913a5e3184181ebfe6ab2223ae01dd0491784c",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "بهترین نسبت «توان به حجم» برای گوشی‌هایی که پردازهٔ ۳۲بیتی دارند: ۰٫۶ میلیارد " +
                "پارامتر با دقت ۸ بیت، ۶۱۰ مگابایت. نسخهٔ سوم Qwen با فارسی بهتر از ۰٫۵B و در " +
                "سقف مطمئن یک پردازهٔ ۳۲بیتی جا می‌شود."
        ),
        ModelSpec(
            id = "qwen3-0.6b-q4km",
            title = "Qwen3 0.6B (Q4_K_M)",
            family = "qwen3",
            fileName = "Qwen3-0.6B-Q4_K_M.gguf",
            url = "$HOST/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
            bytes = 396_705_472L,
            sha256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "پیشنهاد پیش‌فرض: همان Qwen3 0.6B با کوانت ۴ بیتی، ۳۷۸ مگابایت — از " +
                "Qwen2.5 0.5B کوچک‌تر و در فارسی بهتر است، و روی هر گوشی‌ای حتی ۲ گیگابایتی " +
                "بارگذاری می‌شود. مجوز Apache-2.0.",
            recommended = true
        ),
        ModelSpec(
            id = "llama-3.2-1b-q4km",
            title = "Llama 3.2 1B Instruct (Q4_K_M)",
            family = "generic",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            url = "$HOST/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            bytes = 807_694_464L,
            sha256 = "6f85a640a97cf2bf5b8e764087b1e83da0fdb51d7c9fab7d0fece9385611df83",
            contextTokens = 8_192,
            license = "Llama 3.2 Community License",
            note = "۱ میلیارد پارامتر، ۷۷۰ مگابایت — نزدیک سقفِ یک پردازهٔ ۳۲بیتی. فارسی آن از " +
                "Qwen3 0.6B ضعیف‌تر است ولی انگلیسی و دستورپذیری‌اش بهتر؛ اگر گوشی ۶۴بیتی است " +
                "گزینهٔ خوبی است."
        ),
        ModelSpec(
            id = "qwen2.5-1.5b-q2k",
            title = "Qwen2.5 1.5B Instruct (Q2_K)",
            family = "qwen2.5",
            fileName = "qwen2.5-1.5b-instruct-q2_k.gguf",
            url = "$HOST/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q2_k.gguf",
            bytes = 752_880_160L,
            sha256 = "5ede348e91ce1e7a330926ec5b202c27b864d065149dc463257fde1f98865b3a",
            contextTokens = 32_768,
            license = "Apache-2.0",
            note = "بیشترین پارامتر (۱٫۵ میلیارد) که در سقف ۳۲بیتی جا می‌شود، ولی با کوانت ۲ بیتی: " +
                "۷۱۸ مگابایت و کیفیت جمله‌سازی‌اش از Qwen3 0.6B کمتر است. برای آزمایش، نه برای کار روزانه."
        )
    )

    val byId: Map<String, ModelSpec> = all.associateBy { it.id }

    val recommended: ModelSpec = all.first { it.recommended }

    /** Models imported from the phone. Read from the models folder at start and after an import. */
    @Volatile
    var custom: List<ModelSpec> = emptyList()

    /** Everything the user can choose: their own files first, then the downloadable list. */
    val selectable: List<ModelSpec> get() = custom + all

    fun lookup(id: String?): ModelSpec? = byId[id] ?: custom.firstOrNull { it.id == id }

    fun find(id: String?): ModelSpec = lookup(id) ?: recommended

    /** Which template to use when we do not recognise the family. */
    const val GENERIC_FAMILY = "generic"
}

/**
 * Prompt construction. Two jobs only:
 *  1. wrap a conversation in the chat template the file was trained with;
 *  2. phrase the re-writing instruction so a small model cannot invent anything.
 */
object LocalPrompt {

    /** What Qwen3's own template writes when thinking is switched off. */
    private const val EMPTY_THINK = "\u003cthink\u003e\n\n\u003c/think\u003e\n\n"

    /**
     * v0.11 — پرسشی که مدل را از «بازنویس» به «یادگیرنده» تبدیل می‌کند: از یک متن، ویژگی و عدد
     * بیرون بکش. خروجی مدل خط‌به‌خط بازبینی می‌شود ([FactExtractor.withModel]) و هر عددی که در
     * متن نباشد دور انداخته می‌شود، پس مدل اجازهٔ ساختن عدد ندارد — فقط اجازهٔ *دیدن* دارد.
     */
    fun factPrompt(snippet: String, entity: String, family: String): String {
        val system = "تو یک استخراج‌کنندهٔ دقیق هستی. فقط از متنِ داده‌شده استخراج می‌کنی و هیچ عددی " +
            "نمی‌سازی. هر خط به شکل «ویژگی=عدد یکا» است."
        val user = "کالا: $entity\nمتن:\n$snippet\n\n" +
            "اگر قیمت یا وزن در متن بود، فقط همان خط‌ها را بنویس؛ اگر نبود هیچ ننویس."
        val example = "متن:\nقیمت هر عدد تی‌شرت نخی ۱۸۰٬۰۰۰ تومان است.\nخط‌ها:\n" to
            "قیمت=۱۸۰۰۰۰ تومان"
        return chat(family, system, user, example)
    }


    const val MARKER_UNRELIABLE_FA = "پاسخ قابل اتکا نیست"
    const val MARKER_UNRELIABLE_EN = "not reliable"

    // Measured on the real file: any extra instruction sentence here (e.g. "if the data is not
    // enough, write …") makes the 0.5B model stitch labels instead of writing a sentence, so the
    // system prompt stays deliberately this short. Insufficiency is handled upstream — a refused
    // draft never reaches the model at all.
    private const val SYSTEM_FA =
        "تو یک بازنویس هستی. فقط داده‌ای را که به تو می‌دهند به یک جملهٔ روان فارسی تبدیل می‌کنی. " +
            "هیچ عدد یا نام تازه‌ای نمی‌سازی."

    private const val SYSTEM_EN =
        "You are a re-writer. You turn the given data into one fluent sentence and nothing else. " +
            "You never invent a number or a name."

    /**
     * A single worked example, deliberately about a *different* subject. Measured on the real
     * Qwen2.5-0.5B file: without it the model echoes the data list, with it the model writes
     * one grounded sentence and stops. The numbers here are decoys — if the model copies them
     * instead of reading the data, [Grounding] rejects the answer and the template speaks.
     */
    private val EXAMPLE_FA = "داده: موجودی «لپ‌تاپ ایسوس» بر پایهٔ ۲ آگهی: ۴ عدد؛ قیمت ۳۵٬۰۰۰٬۰۰۰ تومان.\nجمله:" to
        "قیمت «لپ‌تاپ ایسوس» ۳۵٬۰۰۰٬۰۰۰ تومان است و ۴ عدد از آن موجود است."

    private val EXAMPLE_EN = "Data: stock of \"Asus laptop\" from 2 listings: 4 units; price 35,000,000 toman.\nSentence:" to
        "The Asus laptop costs 35,000,000 toman and 4 units are in stock."

    fun system(lang: String): String = if (lang == "en") SYSTEM_EN else SYSTEM_FA

    fun example(lang: String): Pair<String, String> = if (lang == "en") EXAMPLE_EN else EXAMPLE_FA

    /** One line of data: the draft's subject followed by every fact, semicolon-separated. */
    fun dataLine(lang: String, draft: AnswerDraft): String {
        val facts = draft.facts.joinToString("؛ ") { "${it.label} ${it.value}" }
        val subject = draft.headline.trimEnd(':', '：').trim()
        return if (lang == "en") {
            "Data: $subject: $facts."
        } else {
            "داده: $subject: $facts."
        }
    }

    fun cue(lang: String): String = if (lang == "en") "Sentence:" else "جمله:"

    /** The question the model is actually asked, plus the example turn that keeps it in format. */
    fun groundedUser(lang: String, draft: AnswerDraft): String =
        dataLine(lang, draft) + "\n" + cue(lang)

    /**
     * Wraps system + (optional) example + instruction in the template the model was trained with.
     */
    fun chat(
        family: String,
        system: String,
        user: String,
        example: Pair<String, String>? = null
    ): String = when (family) {
        "qwen2.5" -> buildString {
            append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
            if (example != null) {
                append("<|im_start|>user\n").append(example.first).append("<|im_end|>\n")
                append("<|im_start|>assistant\n").append(example.second).append("<|im_end|>\n")
            }
            append("<|im_start|>user\n").append(user).append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
        }
        "qwen3" -> buildString {
            // Qwen3 is ChatML like Qwen2.5, but it thinks out loud by default. `/no_think` is the
            // switch the model itself documents; without it the answer arrives wrapped in
            //  thinking… response and every grounding check has to fight it.
            append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
            if (example != null) {
                append("<|im_start|>user\n").append(example.first).append("<|im_end|>\n")
                append("<|im_start|>assistant\n").append(example.second).append("<|im_end|>\n")
            }
            append("<|im_start|>user\n").append(user).append(" /no_think").append("<|im_end|>\n")
            // v0.19: `/no_think` alone still makes the model *write* an empty think block first.
            // Measured on the real 0.6B file: the planner's first line was then always the tag, so
            // no decision of the model was ever read. The official template (enable_thinking=false)
            // pre-fills that block; doing the same makes the first token the answer.
            append("<|im_start|>assistant\n").append(EMPTY_THINK)
        }
        "gemma3" -> buildString {
            // Gemma has no system role: the instruction rides in the first user turn.
            append("<start_of_turn>user\n").append(system)
            if (example != null) append("\n\n").append(example.first)
            append("<end_of_turn>\n")
            if (example != null) {
                append("<start_of_turn>model\n").append(example.second).append("<end_of_turn>\n")
            }
            append("<start_of_turn>user\n").append(user).append("<end_of_turn>\n")
            append("<start_of_turn>model\n")
        }
        else -> buildString {
            append("### System\n").append(system).append("\n\n")
            if (example != null) {
                append("### User\n").append(example.first).append("\n\n")
                append("### Assistant\n").append(example.second).append("\n\n")
            }
            append("### User\n").append(user).append("\n\n### Assistant\n")
        }
    }

    /**
     * v0.19 — past turns of this conversation, as clearly-labelled context. The history is never
     * a source of evidence: the block says so explicitly, and the grounding check still rejects
     * any number the draft does not contain. This is the one place the model of the *answer path*
     * sees the conversation so far (the GREET branch already passes history to LocalChatter).
     */
    fun historyBlock(lang: String, history: List<ChatTurn>): String? {
        val recent = history.filter { it.answer != null && it.answer!!.text.isNotBlank() }.takeLast(3)
        if (recent.isEmpty()) return null
        val fa = lang != "en"
        val sb = StringBuilder()
        sb.append(
            if (fa) "گفت‌وگوی همین گفت‌وگو (فقط زمینه — نه شاهد تازه؛ عدد/قیمت پاسخ قبلی شاهدِ پاسخ تازه نیست):\n"
            else "This conversation (context only — never evidence; an old answer is not evidence for this answer):\n"
        )
        recent.forEach { turn ->
            sb.append(if (fa) "کاربر: " else "user: ")
                .append(turn.question.take(140))
                .append("\n")
                .append(if (fa) "هوشیار (پاسخ قبلی): " else "assistant (previous answer): ")
                .append(turn.answer!!.text.take(140))
                .append('\n')
        }
        sb.append(
            if (fa) "نکته: فقط بر اساس «دادهٔ» داده‌شده پاسخ بده؛ از زمینه چیزی به‌عنوان شاهد نفرست.\n"
            else "Rule: answer only from the given «Data:»; never send history as evidence.\n"
        )
        return sb.toString()
    }

    fun groundedRewrite(
        spec: ModelSpec,
        lang: String,
        draft: AnswerDraft,
        directive: String = "",
        history: List<ChatTurn> = emptyList()
    ): String {
        val block = historyBlock(lang, history)
        val user = if (block == null) groundedUser(lang, draft) else block + groundedUser(lang, draft)
        return chat(spec.family, systemWithDirective(lang, directive), user, example(lang))
    }

    /** «هدف/محیط/پرامپت کلی» کاربر، پیش از قاعده‌های ثابتِ شاهد و عدد. */
    fun systemWithDirective(lang: String, directive: String): String {
        val base = system(lang)
        val d = directive.trim()
        if (d.isEmpty()) return base
        return d + "\n\n" + base
    }

    /**
     * Removes a leading `thinking` block some models (Qwen3, DeepSeek distill) emit.
     * The closing tag is what matters: everything up to and including it is not the answer.
     */
    fun stripThinking(text: String): String {
        val close = text.lastIndexOf("end_of_thought>")
        val alt = text.lastIndexOf("\u003c/think\u003e")
        val cut = maxOf(close, alt)
        if (cut >= 0) {
            val after = text.substring(cut)
            val tail = after.substringAfter('>', "")
            if (tail.isNotBlank()) return tail.trim()
        }
        return text.trim()
    }

    /** A fixed, harmless prompt used by the "آزمایش موتور" button. */
    fun selfTest(spec: ModelSpec): String =
        chat(
            spec.family,
            "تو یک دستیار کوتاه‌گو هستی.",
            "در یک جملهٔ کوتاه فارسی بگو هوای آفتابی برای چه کاری مناسب است."
        )
}

/** Result of one generation attempt: text, or the reason there is none. */
data class LocalGeneration(
    val text: String? = null,
    val error: String? = null,
    val millis: Long = 0,
    val tokens: Int = 0
) {
    val ok: Boolean get() = !text.isNullOrBlank()
    val tokensPerSecond: Double get() = if (millis <= 0) 0.0 else tokens * 1000.0 / millis
}

/**
 * Port for "run this text through the model". Implemented by the llama.cpp engine on
 * device and by a fake in tests, so all phrasing policy below is testable.
 */
interface LocalGenerator {
    val ready: Boolean
    fun generate(prompt: String, maxTokens: Int): LocalGeneration
    fun cancel()
}

/** Why a model sentence was rejected. Kept as data so the UI can print the exact reason. */
data class Verdict(val ok: Boolean, val reason: String? = null) {
    companion object {
        val ACCEPT = Verdict(true)
        fun reject(reason: String) = Verdict(false, reason)
    }
}

/**
 * The guard every model sentence passes through before the user sees it.
 *
 * A small model asked to summarise prices will happily invent a number, so the check is
 * mechanical: every digit group in the output must already appear in the draft. Persian
 * and Arabic-Indic digits are normalised, so «۱۲٬۰۰۰» matches «12,000».
 */
object Grounding {

    const val MAX_CHARS = 480
    private const val MIN_CHARS = 8

    private val NUM = Regex("[0-9\u06F0-\u06F9\u0660-\u0669]+(?:[.,\u066B\u066C][0-9\u06F0-\u06F9]+)*")
    private val PERSIAN = Regex("[\u0600-\u06FF]")
    private val PREAMBLE = Regex(
        "(?i)^\\s*(پاسخ|جواب|assistant|answer)\\s*[:：]\\s*" +
            "|^(به عنوان|as an ai|i'm sorry|متأسفم|متاسفم)"
    )
    private val URL = Regex("(?i)https?://|www\\.")

    fun numbers(text: String): List<String> = NUM.findAll(text).map { canonical(it.value) }.toList()

    /** "۱۲٬۰۰۰٫۵" → "12000.5" so two spellings of the same number compare equal. */
    fun canonical(raw: String): String {
        val digits = buildString {
            for (ch in raw) {
                when {
                    ch in '0'..'9' -> append(ch)
                    ch in '\u06F0'..'\u06F9' -> append('0' + (ch - '\u06F0'))
                    ch in '\u0660'..'\u0669' -> append('0' + (ch - '\u0660'))
                    ch == '\u066B' -> append('.')
                    ch == '.' -> append('.')
                    else -> {} // thousands separators and Persian decimal marks are dropped
                }
            }
        }
        if (digits.isEmpty()) return digits
        val parts = digits.split('.', limit = 2)
        val whole = parts[0].trimStart('0').ifEmpty { "0" }
        val frac = parts.getOrNull(1)?.trimEnd('0').orEmpty()
        return if (frac.isEmpty()) whole else "$whole.$frac"
    }

    /** Numbers the model is allowed to repeat: whatever the evidence already said. */
    fun allowedNumbers(draft: AnswerDraft): Set<String> = buildSet {
        addAll(numbers(draft.headline))
        draft.facts.forEach {
            addAll(numbers(it.label))
            addAll(numbers(it.value))
        }
    }

    fun check(draft: AnswerDraft, raw: String, lang: String): Verdict {
        val text = clean(raw)
        if (text.length < MIN_CHARS) return Verdict.reject("پاسخ مدل خیلی کوتاه بود")
        if (text.length > MAX_CHARS) return Verdict.reject("پاسخ مدل بیش از ${Txt.numEn(MAX_CHARS.toLong())} نویسه بود")
        if (URL.containsMatchIn(text)) return Verdict.reject("مدل لینک ساخت")
        if (PREAMBLE.containsMatchIn(text) && !text.startsWith(draft.headline.take(12))) {
            return Verdict.reject("پاسخ مدل با مقدمه/عذرخواهی شروع شد")
        }
        // Measured failure mode of the small model: it re-prints the data list instead of
        // writing a sentence. An answer is one or two lines; a data dump is not an answer.
        if (text.lines().count { it.isNotBlank() } > 2) {
            return Verdict.reject("مدل به‌جای جمله، فهرست/داده را تکرار کرد")
        }

        if (lang != "en" && PERSIAN.findAll(text).count() < 4) {
            return Verdict.reject("پاسخ مدل فارسی نبود")
        }
        val allowed = allowedNumbers(draft)
        val invented = numbers(text).filter { it !in allowed }
        if (invented.isNotEmpty()) {
            return Verdict.reject("عدد بدون شاهد در پاسخ مدل: ${invented.take(3).joinToString("، ")}")
        }
        return Verdict.ACCEPT
    }

    /** Trims the noise a small model adds around a perfectly good sentence. */
    fun clean(raw: String): String {
        var text = raw.trim()
        text = text.removePrefix("\"").removeSuffix("\"").trim()
        text = text.removePrefix("«").removeSuffix("»").trim()
        text = PREAMBLE.replace(text, "").trim()
        text = text.replace(Regex("[ \\t]+"), " ")
        text = text.replace(Regex("\\n{2,}"), "\n")
        return text.trim()
    }
}

/**
 * The v0.6 template phraser, upgraded: when a model is installed the headline sentence is
 * written by the model, but the bullets, citations, confidence and refusal logic stay
 * exactly as deterministic as before.
 *
 * Any rejection — engine missing, timeout, invented number, non-Persian output — falls back
 * to [TemplatePhraser] and records the reason in [lastVerdict], so the app can tell the user
 * what happened instead of silently degrading.
 */
class LocalPhraser(
    override val lang: String,
    private val generator: LocalGenerator,
    private val spec: ModelSpec = ModelCatalog.recommended,
    private val fallback: Phraser = TemplatePhraser(lang),
    private val maxTokens: Int = 160,
    /** v0.12: دستور کلی کاربر از صفحهٔ بک‌اند (هدف/محیط/پرامپت) — پیش از دستور پیش‌فرض. */
    private val directive: String = "",
    /** v0.19: past turns of this conversation (context only, never evidence). */
    private val history: List<ChatTurn> = emptyList()
) : Phraser {

    var lastVerdict: Verdict? = null
        private set

    override fun render(draft: AnswerDraft): Answer {
        // A refusal is already the honest answer; a model must never talk over it.
        if (draft.refused || !generator.ready) {
            val why = if (draft.refused) "پاسخ رد شده بود" else "موتور محلی آماده نیست"
            lastVerdict = Verdict.reject(why)
            return withTrace(fallback.render(draft), "phraser: قالب (${why})")
        }

        // v0.12: the user's own directive (goal + environment + global prompt) leads the
        // instructions. It can never change the numbers or the evidence rules — those come after it.
        val prompt = LocalPrompt.groundedRewrite(spec, lang, draft, directive, history)
        val generation = generator.generate(prompt, maxTokens)
        val text = generation.text?.trim().orEmpty()
        val verdict = if (text.isEmpty()) {
            Verdict.reject(generation.error ?: "مدل خروجی نداد")
        } else {
            Grounding.check(draft, text, lang)
        }
        lastVerdict = verdict
        if (!verdict.ok) {
            return withTrace(fallback.render(draft), "phraser: قالب (${verdict.reason})")
        }

        return withTrace(
            fallback.render(draft).copy(text = Grounding.clean(text)),
            "phraser: مدل محلی ${spec.id} در ${generation.millis}ms"
        )
    }

    /** Provenance is appended, never overwritten: the trace shows which phraser spoke. */
    private fun withTrace(answer: Answer, line: String): Answer =
        answer.copy(trace = answer.trace + line)
}

/**
 * Free-form chat with the local model, kept deliberately separate from the evidence-based
 * answer path: nothing here is written to the knowledge store and every reply is labelled
 * as model text in the UI.
 */
class LocalChatter(
    private val generator: LocalGenerator,
    private val spec: ModelSpec = ModelCatalog.recommended,
    private val maxTokens: Int = 256
) {

    fun reply(question: String, lang: String = "fa", history: List<ChatTurn> = emptyList()): LocalGeneration {
        if (!generator.ready) {
            return LocalGeneration(error = "مدل محلی نصب یا بارگذاری نشده است")
        }
        if (question.isBlank()) return LocalGeneration(error = "پرسش خالی است")
        val recent = history.filter { it.answer != null }.takeLast(3)
        val user = if (recent.isEmpty()) question.trim() else buildString {
            append("این‌ها فقط پیام‌های همین گفت‌وگو هستند؛ هیچ عدد قدیمی شاهد قیمت امروز نیست.\n")
            recent.forEach { turn ->
                append("کاربر: ").append(turn.question.take(180)).append('\n')
                append("هوشیار (پاسخ قبلی): ").append(turn.answer!!.text.take(180)).append('\n')
            }
            append("پیام جدید کاربر: ").append(question.trim())
        }
        val system = if (recent.isEmpty()) LocalPrompt.system(lang) else
            "تو دستیار محلی هستی. فقط برای گفت‌وگوی ساده پاسخ بده؛ ادعای واقعی یا عدد بدون شاهد نساز. " +
                "پیام‌های قبلی فقط زمینه‌اند، نه منبع تازه."
        val prompt = LocalPrompt.chat(spec.family, system, user)
        return generator.generate(prompt, maxTokens)
    }
}

/** One line a user can read: the reply, or exactly why there is none. */
fun LocalGeneration.replyLine(): String = when {
    ok -> "پاسخ مدل (${millis}ms): $text"
    else -> "مدل جواب نداد: ${error ?: "دلیل نامشخص"}"
}

/** What the UI shows about the on-device core. Pure data, built by the view model. */
enum class ModelPhase { MISSING, DOWNLOADING, READY, ENGINE_ERROR }

data class LocalModelUi(
    val phase: ModelPhase = ModelPhase.MISSING,
    val specId: String = ModelCatalog.recommended.id,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val engineReady: Boolean = false,
    /** The model file is on disk and verified — independent of whether the engine can load it. */
    val installed: Boolean = false,
    val backend: String = "",
    val usingForAnswers: Boolean = false,
    val message: String? = null,
    val lastTest: String? = null
) {
    val spec: ModelSpec get() = ModelCatalog.find(specId)
    val progress: Float
        get() = if (totalBytes <= 0) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    val percent: Int get() = (progress * 100).toInt()
}
