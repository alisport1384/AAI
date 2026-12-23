package ir.aai.hushyar.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import ir.aai.hushyar.AppViewModel
import ir.aai.hushyar.core.Jalali
import ir.aai.hushyar.core.Text as Txt
import ir.aai.hushyar.domain.EdgeSearch

/**
 * تب تنظیمات: لاگ حرفه‌ای + مدل + موتورها + تنظیمات مدل/اپ.
 */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    var sourceTitle by remember { mutableStateOf("") }
    var sourceUrl by remember { mutableStateOf("") }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var pendingSettingsUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showSettingsRestoreDialog by remember { mutableStateOf(false) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.restoreModelFromFile(uri) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.saveModelToFile(uri) }
    val settingsExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportSettingsToUri(uri)
    }
    val settingsImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingSettingsUri = uri
            showSettingsRestoreDialog = true
        }
    }

    // v0.18: external search routing — SEARXNG URL (plain preference) + Tavily token (Keystore)
    var edgeInput by remember(vm.edgeSearchUrl) { mutableStateOf(vm.edgeSearchUrl) }
    var searxngInput by remember(vm.searxngUrl) { mutableStateOf(vm.searxngUrl) }
    var tavilyTokenInput by remember { mutableStateOf("") }

    ScreenColumn {
        SectionTitle("تنظیمات")

        // 1) لاگ حرفه‌ای
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("لاگ حرفه‌ای", style = MaterialTheme.typography.titleSmall)
                        Text("پیش‌فرض خاموش — فقط وقتی نیاز داری روشن کن.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = vm.logging, onCheckedChange = { vm.toggleLogging(it) })
                }
                if (vm.logging) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.refreshLog() }, modifier = Modifier.weight(1f)) { Text("تازه‌سازی") }
                        OutlinedButton(onClick = { vm.clearLog() }, modifier = Modifier.weight(1f)) { Text("پاک‌کردن") }
                    }
                    vm.logLines.take(30).forEach { e -> Text("${Jalali.format(e.at)} — ${e.actor} — ${e.action} — ${e.detail.take(70)}", style = MaterialTheme.typography.labelSmall) }
                    OutlinedButton(onClick = { vm.exportLogMarkdown() }, modifier = Modifier.fillMaxWidth()) { Text("ذخیره لاگ به .md") }
                }
                Text("تعداد رکورد لاگ: ${Txt.numEn(vm.logLines.size.toLong())} — ${vm.loggingSummary()}", style = MaterialTheme.typography.labelSmall)
            }
        }

        HorizontalDivider()

        // 2) مدل (بارگذاری/دانلود/ذخیره/تست) + تنظیمات مدل
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مدل محلی (Qwen / Gemma / Llama)", style = MaterialTheme.typography.titleSmall)
                Text(vm.capacityLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { modelPicker.launch(arrayOf("*/*")) }, enabled = !vm.loading, modifier = Modifier.fillMaxWidth()) { Text("افزودن مدل از حافظهٔ گوشی (GGUF)") }
                Text("هر فایل GGUF، از جمله مدلی که خودت آموزش داده‌ای؛ لینک دانلود لازم نیست.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // لیست مدل‌ها
                vm.modelOptions.forEach { opt ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(opt.title, style = MaterialTheme.typography.bodyMedium)
                                Text("${opt.sizeLabel} · ${opt.note.take(80)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (vm.localModel.specId == opt.id) Text("✓", color = MaterialTheme.colorScheme.primary)
                            else OutlinedButton(onClick = { vm.chooseModel(opt.id) }) { Text("انتخاب") }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.downloadModel() }, enabled = !vm.isDownloading && !vm.localModel.spec.custom, modifier = Modifier.weight(1f)) { Text(if (vm.isDownloading) "در حال دانلود…" else "دانلود مدل") }
                    OutlinedButton(onClick = { vm.loadModelNow() }, modifier = Modifier.weight(1f)) { Text("بارگذاری در RAM") }
                }
                if (vm.localModel.phase == ir.aai.hushyar.domain.ModelPhase.DOWNLOADING) {
                    if (vm.localModel.totalBytes <= 0) androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    else androidx.compose.material3.LinearProgressIndicator(progress = { (vm.localModel.downloadedBytes.toFloat() / (vm.localModel.totalBytes.coerceAtLeast(1).toFloat())).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text(Txt.num(vm.localModel.downloadedBytes / 1024 / 1024) + (if (vm.localModel.totalBytes > 0) " / ${Txt.num(vm.localModel.totalBytes / 1024 / 1024)}" else "") + " MB", style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = { vm.cancelDownload() }) { Text("لغو") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.deleteModel() }, enabled = vm.localModel.installed, modifier = Modifier.weight(1f)) { Text("حذف مدل") }
                    OutlinedButton(onClick = { exportPicker.launch(vm.localModel.spec.fileName) }, modifier = Modifier.weight(1f)) { Text("ذخیره مدل") }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("تحلیل جواب‌ها با مدل محلی", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = vm.localModel.usingForAnswers, onCheckedChange = { vm.setLocalAnswers(it) })
                }
                // تست مدل
                var testPrompt by remember { mutableStateOf("سلام، ورق ۲ میل چیست؟") }
                OutlinedTextField(testPrompt, { testPrompt = it }, label = { Text("متن تست مدل") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = { vm.testModel(testPrompt) }, enabled = vm.localModel.engineReady, modifier = Modifier.fillMaxWidth()) { Text("تست مدل") }
                vm.localTestResult?.let { Text(it.take(400), style = MaterialTheme.typography.bodySmall) }
                vm.localModel.message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }

                // تنظیمات پیشرفته مدل (تحقیق‌شده)
                HorizontalDivider()
                Text("تنظیمات مدل (Qwen3 sampling)", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("پاسخ سریع (بدون بازکردن صفحه‌ها):", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = vm.directModel, onCheckedChange = { vm.toggleDirectModel(it) })
                }
                Text("روشن = یک جستجو و جواب از خلاصهٔ نتیجه‌ها؛ خاموش = صفحهٔ منبع‌ها هم خوانده می‌شود. جستجو در هر دو حالت اول انجام می‌شود.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // نمایش پارامترهای پیشنهادی Qwen3 (اطلاعاتی)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        Text("پیشنهاد Qwen3: temp 0.7 / top_p 0.8 / top_k 20 (non-thinking)؛ thinking: temp 0.6 / top_p 0.95 / presence_penalty 1.5 — این‌ها در llama.cpp native تنظیم می‌شوند.", style = MaterialTheme.typography.labelSmall)
                        Text("کانتکست مدل: ${vm.localModel.spec.contextTokens} توکن؛ روی گوشی 2048-4096 محدود می‌شود تا RAM کم نیاید.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        HorizontalDivider()

        // 3) موتورها و وضعیت
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("موتورهای جستجو (${Txt.numEn(vm.engineCount.toLong())} موتور)", style = MaterialTheme.typography.titleSmall)
                Text("شامل گردو و ذره‌بین + همه موتورهای قبلی. بدون کلید، فقط HTML/JSON عمومی.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { vm.testEngines() }, enabled = !vm.probing, modifier = Modifier.fillMaxWidth()) { Text(if (vm.probing) "در حال آزمون…" else "آزمون سلامت موتورها") }
                if (vm.probes.isNotEmpty()) vm.probes.take(30).forEach { (id, ok, hits) -> BulletRow(if (ok) "$id — ${Txt.numEn(hits.toLong())} نتیجه" else "$id — پاسخ نداد") }
                else Body("آزمونی انجام نشده.")
                // Custom web search source; no private server connection is involved.
                HorizontalDivider()
                Text("افزودن منبع جستجوی وب", style = MaterialTheme.typography.titleSmall)
                Text("هر سایت با قالب {q} — مثلاً https://torob.com/search/?query={q} یا سایت آهن‌فروشی خودت.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(sourceTitle, { sourceTitle = it }, label = { Text("نام منبع") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(sourceUrl, { sourceUrl = it }, label = { Text("قالب جستجو (https://...{q})") }, placeholder = { Text("https://example.com/search?q={q}") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr), singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { sourceError = vm.addSource(sourceTitle, sourceUrl, "html").also { if (it == null) { sourceTitle = ""; sourceUrl = "" } } }, enabled = sourceTitle.isNotBlank() && sourceUrl.isNotBlank(), modifier = Modifier.weight(1f)) { Text("افزودن منبع") }
                    OutlinedButton(onClick = { vm.sweepEngines() }, modifier = Modifier.weight(1f)) { Text(if (vm.sweeping) "در حال پویش…" else "پویش") }
                }
                sourceError?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
            }
        }

        HorizontalDivider()

        // 3b) external search routing — EdgeSearch first (v0.19), SEARXNG, Tavily, built-in sweep last.
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("EdgeSearch — جستجوی پیش‌فرض", style = MaterialTheme.typography.titleSmall)
                Text("اولین موتوری که برای هر پرسش صدا زده می‌شود؛ کلید لازم ندارد. نشانی صفحهٔ اصلی یا نشانی کامل API هر دو پذیرفته می‌شوند.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = edgeInput,
                    onValueChange = { edgeInput = it },
                    label = { Text("آدرس EdgeSearch") },
                    placeholder = { Text(EdgeSearch.DEFAULT_URL) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("فعلی در اپ: ${vm.edgeSearchUrl.ifBlank { "غیرفعال" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.saveEdgeSearchUrl(edgeInput) }, modifier = Modifier.weight(1f)) { Text("ذخیره") }
                    OutlinedButton(onClick = { vm.resetEdgeSearchUrl() }, enabled = vm.edgeSearchUrl != EdgeSearch.DEFAULT_URL, modifier = Modifier.weight(1f)) { Text("پیش‌فرض") }
                    OutlinedButton(onClick = { vm.saveEdgeSearchUrl("") }, enabled = vm.edgeSearchUrl.isNotBlank(), modifier = Modifier.weight(1f)) { Text("غیرفعال") }
                }
            }
        }

        HorizontalDivider()

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SEARXNG — جستجوی وب", style = MaterialTheme.typography.titleSmall)
                Text("وقتی EdgeSearch جواب ندهد از SEARXNG پرسیده می‌شود. اگر آن هم جواب نداد، توکن Tavily و بعد موتورهای پیش‌فرض استفاده می‌شوند. آدرس پیش‌فرض اپ همان https://searx.space/ است؛ خالی‌کردن فیلد، SEARXNG را غیرفعال می‌کند.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = searxngInput,
                    onValueChange = { searxngInput = it },
                    label = { Text("آدرس SEARXNG") },
                    placeholder = { Text("https://searx.space/") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("فعلی در اپ: ${vm.searxngUrl.ifBlank { "غیرفعال (موتورهای پیش‌فرض)" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (vm.saveSearxngUrl(searxngInput)) { searxngInput = vm.searxngUrl } },
                        modifier = Modifier.weight(1f)
                    ) { Text("ذخیرهٔ SEARXNG") }
                    OutlinedButton(
                        onClick = { vm.clearSearxngUrl() },
                        enabled = vm.searxngUrl.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) { Text("غیرفعال‌سازی") }
                }
            }
        }

        HorizontalDivider()

        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tavily — جستجوی وب", style = MaterialTheme.typography.titleSmall)
                Text("توکن API Tavily. وقتی EdgeSearch و SEARXNG جواب ندهند استفاده می‌شود. توکن روی همین گوشی با Android Keystore رمزگذاری می‌شود و در هیچ فایل پشتیبان، خروجی یا کدِ اپ قرار نمی‌گیرد.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = tavilyTokenInput,
                    onValueChange = { tavilyTokenInput = it },
                    label = { Text(if (vm.tavilyTokenConfigured) "توکن Tavily (ذخیره‌شده؛ برای جایگزینی پر کن)" else "توکن Tavily (برای جستجوی وب)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(if (vm.tavilyTokenConfigured) "توکن ذخیره‌شده — پس از EdgeSearch و SEARXNG استفاده می‌شود." else "توکن تنظیم نشده — در حالت غیرفعال درخواست نمی‌شود.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (vm.saveTavilyToken(tavilyTokenInput)) tavilyTokenInput = ""
                        },
                        enabled = tavilyTokenInput.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) { Text("ذخیرهٔ توکن") }
                    OutlinedButton(
                        onClick = { vm.clearTavilyToken() },
                        enabled = vm.tavilyTokenConfigured,
                        modifier = Modifier.weight(1f)
                    ) { Text("پاک‌کردن توکن") }
                }
            }
        }

        HorizontalDivider()

        // v0.19: explicit search-source stack — the order and the state of each route.
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("منبع جستجوی فعال (ترتیب)", style = MaterialTheme.typography.titleSmall)
                Text("اپ به همین ترتیب جستجو می‌کند. هنگام پاسخ نام موتور زنده نشان داده می‌شود و زیر هر جواب هم «موتور جستجو» نوشته می‌شود.", style = MaterialTheme.typography.bodySmall)
                Text("۱. EdgeSearch — ${vm.edgeSearchUrl.ifBlank { "غیرفعال" }}", style = MaterialTheme.typography.bodySmall)
                Text("۲. SEARXNG — ${vm.searxngUrl.ifBlank { "غیرفعال (نشانی تنظیم نشده)" }}", style = MaterialTheme.typography.bodySmall)
                Text("۳. Tavily — ${if (vm.tavilyTokenConfigured) "توکن ذخیره‌شده" else "تنظیم نشده"}", style = MaterialTheme.typography.bodySmall)
                Text("۴. موتورهای داخلی — فعال (${Txt.numEn(vm.engineCount.toLong())} موتور)", style = MaterialTheme.typography.bodySmall)
                Text("هر موتور فقط وقتی صدا زده می‌شود که قبلی نتیجه نداده باشد. منبع‌هایی که خودت افزوده‌ای همیشه پرسیده می‌شوند.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        HorizontalDivider()

        // Settings backup is a separate, checksummed JSON file; no knowledge rows or secrets are included.
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("پشتیبان مستقل تنظیمات", style = MaterialTheme.typography.titleSmall)
                Text(
                    "فایل تنظیمات از دانش و گفتگو جداست و در محل انتخابی تو ذخیره می‌شود. شامل نشانی دیتاست Hugging Face و نشانی EdgeSearch و SEARXNG است. توکن Hugging Face و توکن Tavily به‌دلیل امنیتی داخل فایل نیستند؛ روی دستگاه دیگر باید دوباره وارد شوند.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { settingsExporter.launch("hushyar-settings-${System.currentTimeMillis()}.json") },
                        enabled = !vm.loading && !vm.chatBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("ذخیرهٔ تنظیمات") }
                    OutlinedButton(
                        onClick = { settingsImporter.launch(arrayOf("application/json", "text/json", "text/plain", "*/*")) },
                        enabled = !vm.loading && !vm.chatBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("بازیابی تنظیمات") }
                }
            }
        }

        HorizontalDivider()

        // 4) تنظیمات عمومی اپ
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تنظیمات عمومی", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("quick" to "سریع", "balanced" to "متعادل", "deep" to "عمیق").forEach { (k, l) ->
                        FilterChip(selected = vm.researchDepth == k, onClick = { vm.chooseResearchDepth(k) }, label = { Text(l) })
                    }
                }
                Text("عمق پژوهش پیش‌فرض برای تب پرسش و دانش.", style = MaterialTheme.typography.labelSmall)
                OutlinedButton(onClick = vm::resetAll, modifier = Modifier.fillMaxWidth()) { Text("پاک‌سازی کامل داده‌های گوشی") }
            }
        }

        if (showSettingsRestoreDialog && pendingSettingsUri != null) {
            AlertDialog(
                onDismissRequest = {
                    showSettingsRestoreDialog = false
                    pendingSettingsUri = null
                },
                title = { Text("بازیابی تنظیمات") },
                text = { Text("تنظیمات فعلی برنامه جایگزین می‌شوند؛ دانش، حافظه، گفتگوها و مدل‌های فایل دست‌نخورده می‌مانند. توکن‌های امن از فایل منتقل نمی‌شوند.") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingSettingsUri?.let { vm.importSettingsFromUri(it, replaceExisting = true) }
                        showSettingsRestoreDialog = false
                        pendingSettingsUri = null
                    }) { Text("جایگزینی تنظیمات") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showSettingsRestoreDialog = false
                        pendingSettingsUri = null
                    }) { Text("لغو") }
                }
            )
        }
    }
}
