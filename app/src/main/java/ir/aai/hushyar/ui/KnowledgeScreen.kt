package ir.aai.hushyar.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import ir.aai.hushyar.AppViewModel
import ir.aai.hushyar.core.Text as Txt
import ir.aai.hushyar.domain.IronKnowledge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * تب دانش: فقط محل نگهداری اطلاعات. نیازی به دیدن همهٔ ردیف‌ها نیست.
 * - تحقیق موضوعی (DeepStudy با همه موتورها شامل گردو/ذره‌بین) → ذخیره Qwen-فهم
 * - دیتابیس آفلاین IronPin (۱۸ خانواده) → یک‌بار سید می‌شود
 * - بک‌آپ تمام دانش (ZIP + Markdown)
 */
@Composable
fun KnowledgeScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.refreshData() }
    var topic by remember { mutableStateOf("") }
    var hfDatasetUrl by remember { mutableStateOf(vm.huggingFaceDatasetUrl) }
    var hfReadToken by remember { mutableStateOf("") }
    var fullBackupToExport by remember { mutableStateOf<String?>(null) }
    var knowledgeImportUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showKnowledgeImportDialog by remember { mutableStateOf(false) }
    var manualRagTitle by remember { mutableStateOf("") }
    var manualRagText by remember { mutableStateOf("") }
    val fullBackupExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val name = fullBackupToExport
        if (uri != null && name != null) vm.exportBackupToUri(name, uri)
        fullBackupToExport = null
    }
    val knowledgeExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportKnowledgeToUri(uri)
    }
    val knowledgeImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            knowledgeImportUri = uri
            showKnowledgeImportDialog = true
        }
    }

    ScreenColumn {
        SectionTitle("دانش")
        Body("اینجا انبار دانش است — لازم نیست همه را ببینی. هر چه از وب یاد گرفته شود یا از دیتابیس آفلاین بیاید اینجا ذخیره است و مدل Qwen از همین‌جا می‌خواند.")

        // آمار
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(IronKnowledge.summary(), style = MaterialTheme.typography.bodyMedium)
                Text(vm.knowledgeSummary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("دانش ذخیره‌شده: ${Txt.numEn(vm.totalKnowledgeCount.toLong())} نکته (نمایش ${vm.knowledge.size} اخیر)", style = MaterialTheme.typography.labelSmall)
            }
        }

        // دیتابیس آفلاین IronPin — دانشِ خودِ اپ (باقی می‌ماند)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("دیتابیس آفلاین آهن‌آلات (IronPin)", style = MaterialTheme.typography.titleSmall)
                Text("۱۸ خانواده: ورق، میلگرد، میلگرد بستر، تیرآهن، نبشی، ناودانی، سپری، پروفیل/قوطی، لوله، بولت/انکر، تسمه، چهارپهلو، مفتول، مش جوشی، توری، رابیتس، شمش، قراضه — با مالیات، واحدها، فرمول وزن، کاربرد. این دانشِ خودِ اپ است و همیشه می‌ماند.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.seedIronKnowledge() }, modifier = Modifier.weight(1f)) { Text("بارگذاری دیتابیس آفلاین") }
                    OutlinedButton(onClick = { vm.reseedIronKnowledge() }, modifier = Modifier.weight(1f)) { Text("بازنصب دیتابیس") }
                }
                Text("یک‌بار کافی است؛ دفعات بعد فقط بازنصب برای به‌روزرسانی.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Hugging Face RAG dataset — private-token entry is optional and stored only in Android Keystore.
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اتصال مستقیم RAG از Hugging Face", style = MaterialTheme.typography.titleSmall)
                Text("آدرس پیش‌فرض به دیتاست AliErfun/aaip است. این مخزن خصوصی است؛ برای خواندنش توکن HF با مجوز Read لازم است. توکن در خود گوشی رمزگذاری می‌شود و به مخزن/بک‌آپ فرستاده نمی‌شود. فقط فایل‌های data/rag/*.jsonl خوانده می‌شوند و دانش موجود حذف نمی‌شود.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = hfDatasetUrl,
                    onValueChange = { hfDatasetUrl = it },
                    label = { Text("آدرس دیتاست یا شناسهٔ owner/repo") },
                    placeholder = { Text("https://huggingface.co/datasets/AliErfun/aaip") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                OutlinedTextField(
                    value = hfReadToken,
                    onValueChange = { hfReadToken = it },
                    label = { Text(if (vm.huggingFaceTokenConfigured) "توکن خواندن HF (ذخیره‌شده؛ برای جایگزینی پر کن)" else "توکن خواندن HF (برای دیتاست خصوصی لازم است)") },
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Text(vm.huggingFaceStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { if (vm.saveHuggingFaceConfig(hfDatasetUrl, hfReadToken)) hfReadToken = "" },
                        enabled = hfDatasetUrl.isNotBlank() && !vm.loading,
                        modifier = Modifier.weight(1f)
                    ) { Text("ذخیرهٔ اتصال") }
                    Button(
                        onClick = {
                            if (vm.saveHuggingFaceConfig(hfDatasetUrl, hfReadToken)) {
                                hfReadToken = ""
                                vm.importHuggingFaceRag()
                            }
                        },
                        enabled = hfDatasetUrl.isNotBlank() && !vm.loading,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (vm.loading) "در حال دریافت…" else "افزودن RAG به دانش") }
                }
                if (vm.huggingFaceTokenConfigured) {
                    OutlinedButton(onClick = { vm.clearHuggingFaceToken() }, enabled = !vm.loading, modifier = Modifier.fillMaxWidth()) { Text("پاک‌کردن توکن ذخیره‌شده از این گوشی") }
                }
                Text("همگام‌سازی تکراری بی‌خطر است؛ چانک‌ها با شناسهٔ پایدار به‌روزرسانی می‌شوند. منبع و فایل HF به‌عنوان استناد نگه داشته می‌شوند.", style = MaterialTheme.typography.labelSmall)
            }
        }

        // v0.19: manual, read-only RAG — second doorway for hand-given knowledge.
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اتصال RAG دستی — دانش دستی (فقط خواندنی)", style = MaterialTheme.typography.titleSmall)
                Text("دانشی که دستی وارد می‌کنی، محلی می‌ماند و صرفاً برای پاسخ‌دادن خوانده می‌شود — هیچ تغییر خودکاری، هیچ نوشتنی به سرور HF، و هیچ ورود به جدول دانش نمی‌شود. این بخش فقط خواندنی است؛ تنها کاربر آن را می‌سازد و حذف می‌کند.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = manualRagTitle,
                    onValueChange = { manualRagTitle = it },
                    label = { Text("عنوان / موضوع (اختیاری)") },
                    placeholder = { Text("مثلاً: کارخانهٔ ورق، قیمت روز، محدودیت‌بندها") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                OutlinedTextField(
                    value = manualRagText,
                    onValueChange = { manualRagText = it },
                    label = { Text("دانش (حداقل ۳۰ نویسه)") },
                    placeholder = { Text("نکتهٔ لازم برای مدل: مثال — «ورق ۲٫۵ میلی‌متر: وزنی که کسی نمی‌داند: ...»") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 5
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (vm.addManualRag(manualRagTitle, manualRagText)) {
                                manualRagTitle = ""
                                manualRagText = ""
                            }
                        },
                        enabled = manualRagText.trim().length >= 30 && !vm.loading,
                        modifier = Modifier.weight(1f)
                    ) { Text("افزودن دانش دستی") }
                    OutlinedButton(
                        onClick = { vm.clearManualRag() },
                        enabled = vm.manualRagItems.isNotEmpty() && !vm.loading,
                        modifier = Modifier.weight(1f)
                    ) { Text("پاک‌سازی همه") }
                }
                Text(vm.manualRagStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (vm.manualRagItems.isEmpty()) Body("هنوز دانشی دستی وارد نشده.")
                else vm.manualRagItems.takeLast(5).reversed().forEach { item ->
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.title.ifBlank { "دانش دستی" }, style = MaterialTheme.typography.titleSmall)
                            Text(item.text.take(140), style = MaterialTheme.typography.bodySmall)
                            Text("«${item.createdAt.takeIf { it > 0 }?.let { ir.aai.hushyar.core.Jalali.format(it) } ?: "—"}»", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { vm.deleteManualRag(item.id) }) { Text("حذف") }
                        }
                    }
                }
                if (vm.manualRagItems.size > 5) Text("و ${vm.manualRagItems.size - 5} نکتهٔ دیگر (نمایش کامل در بک‌اند)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("ترتیب جستجوی وب در اپ: ۱. EdgeSearch، ۲. SEARXNG، ۳. Tavily، ۴. موتورهای داخلی؛ هر پاسخ در گزارش خود «منبع جستجو» را نشان می‌دهد.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // اسکنر آنلاین Qwen — دقیقِ روش Qwen، هر ۲۴ ساعت به‌روز
        val ctx = LocalContext.current
        var qwenVerify by remember { mutableStateOf<String?>(null) }
        var qwenStatus by remember { mutableStateOf("در حال بارگذاری…") }
        LaunchedEffect(Unit) {
            val v = withContext(Dispatchers.IO) { runCatching { vm.qwenVerifyFromBundle(ctx) }.getOrDefault("—") }
            val s = withContext(Dispatchers.IO) { runCatching { vm.qwenSyncStatus() }.getOrDefault("—") }
            qwenVerify = v
            qwenStatus = s
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اسکنر آنلاین — دانشِ قیمتِ روز (Qwen)", style = MaterialTheme.typography.titleSmall)
                Text("۳ بَچ: لیست استقرار 242 + IronPin سایر 1184 (تسمه/چهارپهلو/مفتول/مش/توری/رابیتس/شمش/قراضه/بولت/لوله/DRI) + قیمت فولاد 548 (میلگرد/تیرآهن/ورق/پروفیل/نبشی/ناودانی) = ۱۹۸۵ نکته باندل + اسکن بزرگ 4923 = کل 6908. چانک 900/140، روش lexical-scoredِ Qwen — دقیقاً همانِ QwenRag اپ.", style = MaterialTheme.typography.bodySmall)
                Text(qwenStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("بررسی متد: ${qwenVerify ?: "در حال بررسی…"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("۳ لینک: bb9e0626 (لیست استقرار) · e2c2b990 (سایر v2) · fca7b692 (قیمت فولاد) + اسکن 8a4ba890 — هر ۲۴ ساعت خودکار (JobScheduler، 10MB، بدون مجوز اضافه).", style = MaterialTheme.typography.labelSmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        vm.syncQwenNow(ctx)
                        // وضعیت را بعدِ همگام‌سازی تازه کن
                        qwenStatus = vm.qwenSyncStatus()
                    }, modifier = Modifier.weight(1f), enabled = !vm.loading) { Text("همگام‌سازی اکنون") }
                    OutlinedButton(onClick = {
                        vm.syncQwenFromAssets(ctx)
                        qwenStatus = vm.qwenSyncStatus()
                    }, modifier = Modifier.weight(1f), enabled = !vm.loading) { Text("از باندل آفلاین") }
                }
                Text("دانشِ خودِ اپ دست‌نخورده می‌ماند؛ این دانش دقیقاً اضافه و هر ۲۴ ساعت نوسازی می‌شود.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        HorizontalDivider()

        // تحقیق موضوعی — هستهٔ درخواست مهم کاربر
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تحقیق موضوعی (ذخیره برای Qwen)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "یک موضوع بده — مثلاً «قیمت ورق گالوانیزه 0.5» یا «میلگرد A3 سایز 16». همهٔ موتورها (گوگل، بینگ، داک‌داک‌گو، گردو، ذره‌بین و ۲۶ موتور دیگر + منابع شخصی‌ات) پرسیده می‌شوند، صفحه‌ها خوانده، جمله‌ها به لایه‌های پایه/ویژگی/قیمت/نظر/به‌روز/منبع بخش و تا اشباع ذخیره می‌شوند. خروجی چانک ۴۰۰-۶۰۰ توکن با متادیتا است تا Qwen کامل بفهمد.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("موضوع (فارسی یا انگلیسی)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.studyTopic(topic, deep = false) }, enabled = !vm.studyRunning && topic.isNotBlank(), modifier = Modifier.weight(1f)) { Text(if (vm.studyRunning) "در حال یادگیری…" else "تحقیق کن") }
                    OutlinedButton(onClick = { vm.studyTopic(topic, deep = true) }, enabled = !vm.studyRunning && topic.isNotBlank(), modifier = Modifier.weight(1f)) { Text("تحقیق عمیق") }
                }
                if (vm.studyRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
                vm.studySummary?.let { summary ->
                    Text(summary, style = MaterialTheme.typography.bodyMedium)
                    vm.studyLayers.forEach { (layer, count, sources) -> Text("• $layer: $count نکته از $sources منبع", style = MaterialTheme.typography.bodySmall) }
                    if (vm.studyGaps.isNotEmpty()) Text("لایه‌های بی‌نتیجه: ${vm.studyGaps.joinToString("، ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    vm.studyEngineLine?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }

        HorizontalDivider()

        // Selective knowledge archive: saved straight to the location picked in Android's file picker.
        SectionTitle("پشتیبان مستقل دانش")
        Text(
            "فایل JSON فقط همهٔ ردیف‌های دانش را با شناسه، لایه، منبع، تاریخ، تازگی، اعتماد، برچسب‌ها و چک‌سام SHA-256 نگه می‌دارد؛ تنظیمات و گفتگوها داخلش نیستند. هنگام ورود می‌توانی ادغام کنی یا فقط جدول دانش را جایگزین کنی.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { knowledgeExporter.launch("hushyar-knowledge-${System.currentTimeMillis()}.json") },
                enabled = !vm.loading && !vm.chatBusy,
                modifier = Modifier.weight(1f)
            ) { Text("ذخیرهٔ دانش در فایل") }
            OutlinedButton(
                onClick = { knowledgeImporter.launch(arrayOf("application/json", "text/json", "text/plain", "*/*")) },
                enabled = !vm.loading && !vm.chatBusy,
                modifier = Modifier.weight(1f)
            ) { Text("ورود دانش از فایل") }
        }

        // Existing full-app ZIP remains available for conversations, memory, preferences, and other app data.
        SectionTitle("پشتیبان کامل برنامه")
        Text("ZIP کامل، دانش و سایر داده‌های برنامه را کنار هم نگه می‌دارد. برای انتقال یک‌بارهٔ فقط دانش، از فایل مستقل بالا استفاده کن.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.backup() }, enabled = !vm.loading && !vm.chatBusy, modifier = Modifier.weight(1f)) { Text("ساخت بک‌آپ (ZIP)") }
            OutlinedButton(onClick = { vm.exportMarkdown() }, enabled = !vm.loading, modifier = Modifier.weight(1f)) { Text("خروجی Markdown") }
        }
        if (vm.backupFiles.isNotEmpty()) {
            Text("بک‌آپ‌های کاملِ خصوصیِ اپ: ${vm.backupFiles.joinToString("، ")}", style = MaterialTheme.typography.labelSmall)
            val latestZip = vm.backupFiles.firstOrNull { it.endsWith(".zip", ignoreCase = true) }
            OutlinedButton(
                onClick = {
                    if (latestZip != null) {
                        fullBackupToExport = latestZip
                        fullBackupExporter.launch(latestZip)
                    }
                },
                enabled = latestZip != null && !vm.loading,
                modifier = Modifier.fillMaxWidth()
            ) { Text("ذخیرهٔ ZIP کامل بیرون از اپ") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.refreshKnowledge() }, modifier = Modifier.weight(1f)) { Text("بروزرسانی کهنه‌ها") }
            OutlinedButton(onClick = { vm.refreshData() }, modifier = Modifier.weight(1f)) { Text("تازه‌سازی") }
        }

        // نمایش مختصر دانش (اختیاری)
        Collapsible(title = "نمایش خلاصه دانش (اختیاری)", subtitle = "${vm.totalKnowledgeCount} نکته کل — ${vm.knowledge.size} بارگذاری — برای اشکال‌زدایی") {
            if (vm.knowledge.isEmpty()) Body("هنوز دانشی ذخیره نشده — اول دیتابیس را بارگذاری کن یا تحقیق موضوعی انجام بده.")
            else vm.knowledge.take(100).forEach { item ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(8.dp)) {
                        Text(item.claim.take(160), style = MaterialTheme.typography.bodySmall)
                        Text("${item.category} · ${item.layer} · ${item.domain}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (showKnowledgeImportDialog && knowledgeImportUri != null) {
            AlertDialog(
                onDismissRequest = {
                    showKnowledgeImportDialog = false
                    knowledgeImportUri = null
                },
                title = { Text("ورود دانش از فایل") },
                text = { Text("ادغام، دانش فعلی را نگه می‌دارد و ردیف‌های هم‌شناسه را از فایل به‌روز می‌کند. جایگزینی فقط جدول دانش را پاک و از فایل پر می‌کند؛ تنظیمات، گفتگوها و حافظه دست‌نخورده می‌مانند.") },
                confirmButton = {
                    TextButton(onClick = {
                        knowledgeImportUri?.let { vm.importKnowledgeFromUri(it, replaceExisting = false) }
                        showKnowledgeImportDialog = false
                        knowledgeImportUri = null
                    }) { Text("ادغام امن") }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            knowledgeImportUri?.let { vm.importKnowledgeFromUri(it, replaceExisting = true) }
                            showKnowledgeImportDialog = false
                            knowledgeImportUri = null
                        }) { Text("جایگزینی") }
                        TextButton(onClick = {
                            showKnowledgeImportDialog = false
                            knowledgeImportUri = null
                        }) { Text("لغو") }
                    }
                }
            )
        }
    }
}
