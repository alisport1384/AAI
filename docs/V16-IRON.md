# V16 — IronPin × AAI: دیتابیس آفلاین + RAG Qwen + سه تب

> **تاریخ:** 2026-11-19 — **ورژن:** 0.16.0 (code 24) — **وضعیت:** آمادهٔ پوش، CI می‌سازد

## خلاصه
نسخه‌ای که درخواست شد: از [IronPin](https://github.com/alisport1384/IronPin) تمام دسته‌ها استخراج، به دانش آفلاین تبدیل، به «دانش» هوشیار وصل و با تحقیق موضوعیِ Qwen-فهم گسترش‌پذیر شد. تب‌ها دقیقاً ۳ تا: پرسش / دانش / تنظیمات.

---

## 1) IronPin — از صفر تا صد (۲۰ خانواده)

منبع حقیقت: `IronPin/lib/domain/product_schema.dart` + `calculator.dart` + `market.dart` + `docs/CALCULATIONS.fa.md` + `assets/calculation_sources.json`.

| # | خانواده | id | شکل/عرضه | واحدها | نکتهٔ مالیاتی |
|---|---|---|---|---|---|
|1|ورق|sheet|رول/شیت/فابریک؛ 1000/1250/1500/2000mm|kg تن برگ رول m² متر|حمل+انبار هزینه قابل قبول ۱۴۷/۱۴۸|
|2|میلگرد|rebar|شاخه 12m؛ A1 ساده/A2 مارپیچ/A3 جناغی/A4 مرکب؛ φ8-32|kg تن شاخه بندیل متر|فاکتور باید سایز+گرید داشته باشد|
|3|میلگرد بستر|rebar_bed|نردبانی/خرپایی؛ 5.5/11/15cm؛ مفتول 4mm؛ 3m|شاخه عدد kg بسته|گالوانیزه واجب|
|4|تیرآهن|beam|IPE/INP/IPB (HEA/HEB/HEM)؛ 12m؛ جدول IPE 12.9-57.1 kg/m|شاخه kg تن متر|حمل 12m سنگین|
|5|نبشی|angle|فابریک/پرسی؛ L20-200؛ 6/12m؛ لقمه|شاخه kg لقمه تن|لقمه=خدمت برش جدا|
|6|ناودانی|channel|UPE/UPE؛ UPN 6-40؛ 6/12m|شاخه kg لقمه|سبک بازار ≠ استاندارد|
|7|سپری|tee|T30-140|شاخه kg|برش نصف I ≠ فابریک|
|8|پروفیل/قوطی|profile|مربعی/مستطیلی؛ مبلی 0.7-2mm / صنعتی 2-8mm / Z-C پرلین|شاخه kg تن|نوع باید در فاکتور|
|9|لوله|pipe|مانی‌سمان/درزدار/اسپیرال/API/داربستی/گالوانیزه؛ قطر اینچی ≠ خارجی|شاخه متر kg تن|گازی/API عوارض جدا|
|10|بولت/انکر|bolt|خام/L/J/U/مکانیکی/شیمیایی؛ M6-64؛ گرید 4.6-12.9؛ F1554|عدد ست kg بسته|نصب خدمت جدا|
|11|تسمه|strap|فابریک/نوردی/برشی/ترانس؛ 20-1000mm|شاخه kg متر کویل|تلرانس ترانس ±0.05|
|12|چهارپهلو|square|نوردی/ترانس؛ 8-200mm؛ شش‌پر|شاخه kg متر|ترانس دقیق|
|13|مفتول|wire|سیاه/گالوانیزه/مسوار؛ φ0.8-6mm؛ کلاف|kg کلاف تن متر|عمده تنی|
|14|مش جوشی|mesh|برگ 2×6؛ چشمه 10-30cm؛ φ4-12|برگ m² kg بندیل|چشمه ≠ تعداد سیم|
|15|توری|fence|حصاری/مرغی/فرنگی/گابیون/سرند|رول m² kg|عمر گالوانیزه 20سال|
|16|رابیتس|rbs|برگ 0.45×2؛ 9/11/13 ستون؛ 400-900g|برگ بسته m² kg|وزن برگ از کارخانه|
|17|شمش|billet|بیلت/بلوم/اسلب؛ 3SP/5SP؛ 6/12m|تن kg شاخه|حواله سند مالیاتی|
|18|قراضه|scrap|سوپر ویژه/ویژه/1/2/3/روغنی/آلیاژی|kg تن|فقط باسکول|
|19|تیرچه|tirche|فلزی فابریک/بتنی با شبکه فولادی؛ ارتفاع ۴۰+؛ طول ۴-۶m|شاخه متر kg|وزن شبکه جدا|
|20|مواد اولیه فولاد|rawsteel|آهن اسفنجی DRI/HBI؛ گندله؛ بریکت؛ فروآلیاژ|تن|فقط با برگه آنالیز؛ حواله بورس

جزئیات هر قلم (جنس، گرید، ساخت، ابعاد، معامله، کاربرد، مالیات ۱۴۰۴=۱۰٪، محاسبه، ویژگی منحصر، هشدار) در `IronKnowledge.kt` است — هر سطر یک توضیح بچه‌فهم دارد.

### واحدها و مالیات (خلاصهٔ قابل محاسبه)
- **واحدهای بازار:** kg, تن, شاخه, برگ, رول, متر, m², عدد/ست, بندیل, کلاف.
- **تبدیل فقط با عدد صریح همان کالا** (قرارداد IronPin؛ وزن نظری وارد فید نمی‌شود).
- **فرمول‌ها:** میلگرد `d²/162`، ورق `b×t×7850/1e6`، لوله `πt(D-t)7850/1e6`، قوطی `BH-(B-2t)(H-2t)`، نبشی `t(a+b-t)`، تیر/ناودانی/سپری جدول اولویت دارد.
- **مالیات:** ارزش افزوده ۱۴۰۴ = ۱۰٪ = ۶٪ مالیات + ۴٪ عوارض (قابل راستی‌آزمایی سالانه)؛ هزینه‌های قابل قبول ۱۴۷/۱۴۸ شامل حمل/انبار/اجاره/دستمزد با فاکتور رسمی؛ ضرایب سود عمده 1.3٪ / خرده 2.4٪ نمونه اینتاکد؛ انباردار=امانی vs بازرگان=مالک.

---

## 2) دیتابیس آفلاین Qwen-فهم

### معماری RAG انتخاب‌شده (با قید RAM گوشی)
- **دسکتاپ (مرجع):** PyMuPDF → BGE-M3 (560M, 1024d, 8192ctx) → FAISS (cosine) → Qwen3-0.6B via llama.cpp (temp 0.7 top_p 0.8 top_k 20؛ thinking: 0.6/0.95/1.5).
- **روی گوشی (فعلی — سازگار با اپ):** `Html.mainText` → `QwenRag.chunk` (450 توکن ≈ 900 حرف، overlap 140 حرف، جمله‌محور) → `KnowledgeItem` در SQLite (جدول `knowledge`) → بازیابی لغوی امتیازی `KnowledgeBank.answerable` (topicMatch 0.45 + claimRelevance 0.30 + freshness 0.15 + confidence 0.10).
- **چرا بدون FAISS؟** اپ فعلاً Embedding/FAISS ندارد؛ بازیابی لغوی فعلی تست‌شده و آفلاین است. ارتقا: `sqlite-vec` یا `Chroma` + `multilingual-e5-small` (23MB INT8) — فرمت چانک بدون تغییر می‌ماند، فقط scorer یک جملهٔ cosine می‌گیرد.

### فرمت ذخیره (Qwen می‌فهمد)
هر `IronCategory` → 10-12 `KnowledgeItem` (claim ≤ 240 حرف برای نمایش + متن کامل چانک در tags) با فیلدها:
`topic="آهن‌آلات X"`, `question="X چیست/مشخصات/کاربرد/معامله/مالیات"`, `claim=جملهٔ آموزنده`, `category="iron"`, `attribute=نام فارسی`, `layer=basics/specs/trade/usage/tax`, `tags=[شکل, جنس, واحد...]`, `url=asset://iron_knowledge/x`, `domain=ironpin`, `confidence=0.92`, `ttlDays=180`.

تحقیق وب → `QwenRag.toKnowledgeItems(page)` → چانک‌های `rag` با `tags=[rag, chunk:i/n, tok:450]`. هر دو مسیر با `repos.knowledgeUpsert` ذخیره و با `knowledgeAnswerable` خوانده می‌شوند؛ مدل فقط بازنویسی می‌کند (Grounding جلوی عددسازی).

### فایل‌ها
- `domain/IronKnowledge.kt` — ۱۸ خانواده + `toKnowledgeItems()`
- `domain/IronSeed.kt` — سید یک‌باره (`PREF_SEEDED`), قابل بازنصب
- `domain/QwenRag.kt` — چانکر Qwen (450tok/overlap، تخمین توکن fa)
- `domain/DeepStudy.kt` — حلقه تحقیق: هر صفحه → جملات + چانک‌های rag (بخش وحشتناک مهم)
- `data/Data.kt` — SQLite knowledge (نسخه ۶، TTL 45 روز پیش‌فرض، iron 180 روز)
- `AppViewModel.kt:seedIronKnowledge/reseedIronKnowledge` — دکمه‌های تب دانش + سید خودکار در `init`

---

## 3) سه تب

### پرسش (`ui/AskScreen.kt`)
- ویندو کانتنت (آخرین پرسش + تعداد پیام)
- فیلد پرسش + حالت تفکر (سریع/متعادل/عمیق → `researchDepth` quick/balanced/deep)
- تاریخچهٔ چتِ ماندگار (thread جدا)، تصمیم و گام‌ها، استناد

### دانش (`ui/KnowledgeScreen.kt`)
- آمار IronPin + خلاصهٔ Knowledge
- کارت «دیتابیس آفلاین» — بارگذاری/بازنصب (۱۸ خانواده)
- **تحقیق موضوعی** — یک موضوع بده → `tools.deepStudy(topic)` با **همهٔ موتورها** (گوگل/ddg/بینگ/mwmbl/.../گردو/ذره‌بین + منابع کاربری) تا اشباع؛ لایه‌ها basics/specs/price/reviews/updates/sources؛ خروجی به دانشِ Qwen-فهم
- بک‌آپ تمام دانش (ZIP + Markdown) + بروزرسانی کهنه‌ها

### تنظیمات (`ui/SettingsScreen.kt`)
- **لاگ حرفه‌ای** پیش‌فرض خاموش، Switch + ذخیره .md (`exportLogMarkdown`)
- **مدل:** انتخاب از `ModelCatalog.all` (qwen2.5 0.5B/1.5B, qwen3 0.6B/1.7B, gemma-3 270M/1B, llama 1B/3B)، دانلود/resume+SHA256، بارگذاری در RAM، ذخیره/بارگذاری از فایل، تست مدل
- **تنظیمات مدل (تحقیق‌شده):** Qwen3 sampling (non-thinking temp0.7 top_p0.8 top_k20؛ thinking 0.6/0.95/1.5), context 2048-4096 روی گوشی، threads = cores∩[1,4]; `directModel` (محاسبه/گفتگوی مستقیم)
- **موتورها:** 30 موتور (28 قبلی + گردو + ذره‌بین)، آزمون سلامت، افزودن دیتابیس شخصی (`UserSource` → EngineSpec با friction 0)
- **بک‌اند شخصی اختیاری** + تنظیمات عمومی + پاک‌سازی کامل

---

## 4) گردو و ذره‌بین

| موتور | URL | فرمت | friction | نکته |
|---|---|---|---|---|
|گردو|`https://gerdoo.me/search/?query={q}`|HTML|1|فراجستجوگر روی NIN؛ HTML سرور|
|ذره‌بین|`https://zarebin.ir/search?q={q}` + fallback `https://zarebin.ir/gse/api/search/?q={q}&page=1&query_source=user`|HTML→JSON|1|ایندکس مستقل fa؛ JSON با `web_link/title/description`|

هر دو key-less، account-less، HTML سرور — با `SerpParser.generic` + `JsonSerp.zarebin` پارس می‌شوند. `Engines.ordered` فارسی‌ها را 1- boost می‌دهد.

---

## 5) بیلد و انتشار

- `app/build.gradle.kts` — versionCode 24, versionName 0.16.0, minSdk 26, JDK 17, Gradle 8.9
- `.github/workflows/android.yml` — روی push به main: تست JVM + 2 APK (armeabi-v7a, arm64-v8a) + SHA256SUMS
- پوش: `git push origin main` (نیاز به PAT با scope repo) → Actions می‌سازد؛ لاگ بیلد در تب Actions

---

## 6) آزمون دستیِ پیشنهادی پس از نصب

1. دانش → بارگذاری دیتابیس آفلاین → باید «~200+ نکته» بگوید؛ پرسش «میلگرد A3 چیست؟» باید بدون اینترنت جواب بدهد.
2. دانش → تحقیق موضوعی «قیمت ورق گالوانیزه 0.5» → باید موتورها را بشمرد و پوشش 80%+ بدهد.
3. تنظیمات → آزمون سلامت موتورها → گردو/ذره‌بین باید در لیست باشند.
4. تنظیمات → لاگ روشن → پرسش → لاگ باید Markdown ذخیره کند.
5. دانش → بک‌آپ ZIP → باید شامل knowledge + threads باشد و قابل بازیابی باشد.

---

## 7) محدودیت‌ها و کار بعدی

- وزن نظری ≠ وزن باسکول؛ جدول IPE/UNP فقط چند سطر دارد — بقیه از کاتالوگ کارخانه.
- Qwen روی گوشی 2GB با 0.6B-Q4_K_M کار می‌کند؛ 1.7B نیاز به 4GB+.
- ارتقای RAG به برداری (sqlite-vec + e5-small) بدون تغییر چانک ممکن است — فقط scorer عوض می‌شود.


---

## 8) فیدهای زندهٔ ثبت‌شده در هوشیار (درخواست ۳ — ۲۱ آبان ۱۴۰۵)

برای اینکه هوشیار «با دقت» بداند هر آیتم و لینک کجاست و بتواند راحت به مدل دیتا بدهد:

- **`GET /v1/links`** در `selfhost/hushyar_backend.py` (پشت همان Bearer) → `KNOWLEDGE_FEEDS` با شناسه، عنوان، URL، فرمت، شرح آیتم‌ها و پارامترها.
- **مسیر تغذیه:** فید را بگیر (مرورگر/اپ/اسکریپت) → `POST /v1/documents` (kind=knowledge) → `POST /v1/query`؛ پاسخ extractive با citation. خود بک‌اند هرگز URL بیرونی را نمی‌کشد (قید offline در docstring).
- **پوشهٔ عمومی ورکر AAI** (`cloudflare/index.js`) هم همین لینک‌ها را در `knowledge_feeds` مسیر ریشه‌ای ثبت کرده است.

| شناسه | لینک | فرمت / آیتم |
|---|---|---|
| hushyar-knowledge | `https://qwen.alisport0.qzz.io/api/hushyar` | hushyar-knowledge-v1 — definition/calculation/price با subject, claim, source_url, last_verified_at, tags |
| qwen-knowledge | `https://qwen.alisport0.qzz.io/api/qwen` | qwen-knowledge-v1 + `feed=qwen-model` (ورودی مستقیم مدل) |
| report-all | `https://qwen.alisport0.qzz.io/api/report/all?target=ironpin` | همان ردیف‌ها با تقسیم هدف ironpin/qwen |
| ironpin-quotes | `https://qwen.alisport0.qzz.io/api/ironpin` (+ `?since=<ms>`) | ironpin-quotes-v1 — Quote.toJson بدون قیمت ندار؛ since = فقط جدید/به‌روز + cursor |
| ironpin-sources | `https://qwen.alisport0.qzz.io/api/sources` | ironpin-sources-v1 |
| scanner-health | `https://qwen.alisport0.qzz.io/api/health` | `{ok, db}` |
| scanner-panel | `https://qwen.alisport0.qzz.io/` | پنل گزارش‌ها |

- **ورکر زندهٔ AAI** (`ironpin-qwen-scanner.qwen-rag.workers.dev`): در مرورگر (Accept: text/html) صفحهٔ HTML قابل‌کلیک با همان ۷ لینک نشان می‌دهد؛ با Accept: application/json پوشهٔ `knowledge_feeds` (نسخه 1.1).
- تست: `selfhost/test_hushyar_backend.py::test_links_registry_lists_precise_feeds_with_auth` (۱۳/۱۳ سبز).
- بچ مدل هم به‌روز شد: `ironpin_batch_master.json` اکنون **۲۲ آیتم / ۲۰ خانواده** (تیرچه + مواد اولیه فولاد اضافه شد؛ `scripts/test_ironpin_batch.py` سبز).
