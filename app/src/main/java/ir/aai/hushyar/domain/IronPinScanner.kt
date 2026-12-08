package ir.aai.hushyar.domain

import ir.aai.hushyar.core.Ids
import ir.aai.hushyar.core.PriceParser
import ir.aai.hushyar.core.Text
import ir.aai.hushyar.data.Repos

/**
 * IronPinScanner — اسکنر اختصاصی و محلی آیرون پین بر اساس معماری ۱۸ خانواده فولادی.
 *
 * هر منبعی که توسط برنامه کشف، اضافه یا خوانده می‌شود (وب‌سایت، تلگرام، ایتا، بله، روبیکا، URL کاربر، پژوهش عمیق)،
 * توسط این متد اسکن شده و تمام کاندیدهای استخراج‌شده (کالا، قیمت، تاریخ، جنس، شهر، برند، مشخصات و...)
 * استخراج و مستقیماً وارد دیتابیس محلی (knowledge) و چرخهٔ همگام‌سازی لینک آیرون پین می‌شوند.
 */
object IronPinScanner {

    private val STEEL_FAMILIES = listOf(
        "ورق", "میلگرد", "تیرآهن", "نبشی", "ناودانی", "سپری",
        "پروفیل", "لوله", "بولت", "تسمه", "چهارپهلو", "مفتول",
        "مش جوشی", "توری", "رابیتس", "شمش", "قراضه", "میلگرد بستر"
    )

    private val KNOWN_CITIES = listOf(
        "مشهد", "اصفهان", "تهران", "تبریز", "شیراز", "اهواز",
        "کرمان", "یزد", "رشت", "ساری", "اراک", "قزوین", "بناب", "نیشابور"
    )

    data class CandidateQuote(
        val id: String,
        val family: String,
        val title: String,
        val seller: String,
        val sellerCity: String,
        val brand: String,
        val material: String,
        val kind: String,
        val size: String,
        val thickness: String,
        val dimensions: String,
        val grade: String,
        val unit: String,
        val amount: Double?,
        val amountRaw: String,
        val currency: String,
        val sourceUrl: String,
        val sourceDateRaw: String,
        val status: String,
        val details: Map<String, String>
    )

    /**
     * اسکن خط‌به‌خط و استخراج تمام کاندیدهای آیرون پین از متن یا صفحهٔ دریافتی.
     */
    fun scanText(text: String, url: String, clock: Long = System.currentTimeMillis()): List<CandidateQuote> {
        val lines = text.split("\n").map { it.trim() }.filter { it.length >= 10 }
        val candidates = mutableListOf<CandidateQuote>()

        for ((idx, line) in lines.withIndex()) {
            val matchedFamily = STEEL_FAMILIES.firstOrNull { line.contains(it) } ?: continue
            // Use the canonical parser result (Long in Toman); the removed extractToman/faDigits
            // helpers no longer exist. Ambiguous or unitless amounts stay null rather than guessed.
            val parsedPrice = PriceParser.parse(line)
            val price = parsedPrice.irt
            val priceText = price?.let { "${Text.num(it)} تومان" }.orEmpty()

            val city = KNOWN_CITIES.firstOrNull { line.contains(it) } ?: "نامشخص"
            val brand = extractBrand(line)
            val grade = extractGrade(line)
            val size = extractSize(line)
            val thickness = extractThickness(line)
            val material = extractMaterial(line, matchedFamily)

            val candidateId = Ids.hash("ironpin:scan:${url}#${idx}:${line.take(30)}")
            val status = if (price != null) "اعلام فروشنده؛ موجود" else "کاندید شناسایی‌شده؛ نیازمند استعلام"

            val detailsMap = mutableMapOf<String, String>()
            detailsMap["نوع"] = matchedFamily
            if (brand.isNotBlank()) detailsMap["برند"] = brand
            if (size.isNotBlank()) detailsMap["سایز"] = size
            if (thickness.isNotBlank()) detailsMap["ضخامت"] = thickness
            if (grade.isNotBlank()) detailsMap["گرید"] = grade
            if (priceText.isNotBlank()) detailsMap["مبلغ استخراج‌شده"] = priceText

            candidates.add(
                CandidateQuote(
                    id = candidateId,
                    family = matchedFamily,
                    title = line.take(150),
                    seller = extractSeller(line),
                    sellerCity = city,
                    brand = brand,
                    material = material,
                    kind = matchedFamily,
                    size = size,
                    thickness = thickness,
                    dimensions = extractDimensions(line),
                    grade = grade,
                    unit = if (line.contains("شاخه")) "piece" else if (line.contains("برگ")) "sheet" else "kg",
                    amount = price?.toDouble(),
                    amountRaw = priceText,
                    currency = if (price != null) "تومان" else "نامشخص",
                    sourceUrl = url,
                    sourceDateRaw = "امروز",
                    status = status,
                    details = detailsMap
                )
            )
        }
        return candidates
    }

    /**
     * تبدیل کاندیدهای اسکن‌شده به KnowledgeItem و ذخیرهٔ مستقیم در دیتابیس محلی (knowledge).
     */
    fun scanAndStore(page: ExtractedPage, repos: Repos, clock: Long = System.currentTimeMillis()): Int {
        val candidates = scanText(page.text, page.url, clock)
        var count = 0
        for (c in candidates) {
            val claimText = "${c.title} — ${if (c.amountRaw.isNotBlank()) c.amountRaw else "بدون قیمت صریح"} — فروشنده: ${c.seller} (${c.sellerCity}) — منبع: ${c.sourceUrl}"
            val item = KnowledgeItem(
                id = c.id,
                topic = KnowledgeBank.topicKey("${c.family} ${c.title}"),
                question = "${c.family} مشخصات و قیمت چیست",
                claim = claimText.take(600),
                category = c.family,
                attribute = c.kind,
                numericValue = c.amount,
                unit = c.unit,
                url = c.sourceUrl,
                domain = ir.aai.hushyar.core.Html.domainOf(c.sourceUrl).orEmpty(),
                confidence = 0.92,
                createdAt = clock,
                lastVerifiedAt = clock,
                ttlDays = 90,
                sourceCount = 1,
                layer = "price",
                tags = listOf("ironpin", "scanner:ironpin", c.family, c.sellerCity).filter { it.isNotBlank() }
            )
            val res = repos.knowledgeUpsert(item)
            if (res.decision != KnowledgeDecision.IGNORE) count++
        }
        if (count > 0) {
            repos.log("ironpin-scanner", "system", "استخراج و ذخیره $count کاندید آیرون پین از منبع ${page.url}", page.url)
        }
        return count
    }

    private fun extractBrand(text: String): String {
        val brands = listOf("ذوب آهن", "مبارکه", "نیشابور", "بناب", "تاراز", "شکفته", "ناب تبریز", "راه‌ساخت", "تایباد", "آکپا", "فایکو", "آریان فولاد")
        return brands.firstOrNull { text.contains(it) } ?: ""
    }

    private fun extractGrade(text: String): String {
        val grades = listOf("A3", "A2", "A1", "A4", "ST37", "ST52", "IPE", "UNP", "DX51D", "8.8", "10.9")
        return grades.firstOrNull { text.contains(it) } ?: ""
    }

    private fun extractSize(text: String): String {
        val match = Regex("(?:سایز|قطر|نمره)\\s*[:：]?\\s*(\\d+(?:\\.\\d+)?)").find(text)
        return match?.groupValues?.get(1) ?: ""
    }

    private fun extractThickness(text: String): String {
        val match = Regex("(?:ضخامت)\\s*[:：]?\\s*(\\d+(?:\\.\\d+)?)").find(text)
        return match?.groupValues?.get(1) ?: ""
    }

    private fun extractDimensions(text: String): String {
        val match = Regex("(\\d+\\s*[x×*]\\s*\\d+)").find(text)
        return match?.groupValues?.get(1) ?: ""
    }

    private fun extractMaterial(text: String, family: String): String {
        return when {
            text.contains("گالوانیزه") -> "گالوانیزه"
            text.contains("استیل") -> "استیل"
            text.contains("روغنی") -> "روغنی"
            text.contains("سیاه") -> "فولاد کربنی"
            else -> "فولاد کربنی"
        }
    }

    private fun extractSeller(text: String): String {
        val sellers = listOf("فرداد فولاد", "آهن ملل", "خباززاده", "راه‌ساخت", "نوین پارس", "هایپر آهن", "رادمان آهن", "آهن‌رسان", "مرکزآهن", "عصرآهن", "آهن مهام")
        return sellers.firstOrNull { text.contains(it) } ?: "فروشنده عمومی"
    }
}
