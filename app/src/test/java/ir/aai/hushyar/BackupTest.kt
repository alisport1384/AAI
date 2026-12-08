package ir.aai.hushyar

import ir.aai.hushyar.core.Text
import ir.aai.hushyar.core.Json
import ir.aai.hushyar.core.MiniJson
import ir.aai.hushyar.domain.Answer
import ir.aai.hushyar.domain.ChatThread
import ir.aai.hushyar.domain.ChatTurn
import ir.aai.hushyar.domain.Citation
import ir.aai.hushyar.domain.AuditEntry
import ir.aai.hushyar.domain.Backup
import ir.aai.hushyar.domain.Interview
import ir.aai.hushyar.domain.KnowledgeItem
import ir.aai.hushyar.domain.Listing
import ir.aai.hushyar.domain.LogEvent
import ir.aai.hushyar.domain.Markdown
import ir.aai.hushyar.domain.MarketPack
import ir.aai.hushyar.domain.MemoryBank
import ir.aai.hushyar.domain.MemoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupTest {

    private fun pack(): MarketPack = Interview.build(
        mapOf(
            "market_name" to "بازار پشتیبان",
            "attributes" to "حافظه، رم، گارانتی",
            "currency_unit" to "تومان"
        ),
        7_000L
    ).pack

    private fun listing() = Listing(
        id = "l1",
        title = "گوشی سامسونگ گلکسی S24 حافظه 256",
        titleNorm = Text.normalize("گوشی سامسونگ گلکسی S24 حافظه 256"),
        priceRaw = "۵۰ میلیون تومان",
        priceIrt = 50_000_000,
        priceNote = "مستقیم",
        source = "تست",
        url = "https://example.com/l1",
        seller = "فروشگاه",
        city = "تهران",
        attrs = mapOf("attr_1" to "256"),
        createdAt = 12_000L
    )

    private fun memory() = MemoryItem(
        id = "m1",
        kind = "note",
        text = "سقف بودجه‌ام ۲۰ میلیون تومان است",
        createdAt = 13_000L,
        category = MemoryBank.CAT_BUDGET,
        tags = listOf("بودجه", "budget"),
        importance = 0.85,
        useCount = 3,
        lastUsedAt = 14_000L,
        source = "user"
    )

    private fun snapshot() = Backup.Snapshot(
        packs = listOf(pack()),
        activePackId = pack().id,
        listings = listOf(listing()),
        memory = listOf(memory()),
        logs = listOf(LogEvent(1, 15_000L, "answer", "agent", "پاسخ وب", "q=تست")),
        audits = listOf(AuditEntry(16_000L, "user", "backup.create", "x.zip", "")),
        answers = mapOf("market_name" to "بازار پشتیبان"),
        preferences = mapOf("lang" to "fa")
    )

    @Test
    fun encodeThenDecodeRoundTripsEverything() {
        val original = snapshot()
        val json = Backup.encode(original, "0.2.0", 20_000L)

        assertTrue(json.contains(Backup.SCHEMA))
        val info = Backup.inspect(json)
        assertEquals("0.2.0", info.appVersion)
        assertEquals(1, info.counts["packs"])
        assertEquals(64, info.sha256.length)

        val restored = Backup.decode(json)
        assertEquals(1, restored.packs.size)
        assertEquals(original.activePackId, restored.activePackId)
        assertEquals(1, restored.listings.size)
        assertEquals(50_000_000L, restored.listings.first().priceIrt)
        assertEquals("تهران", restored.listings.first().city)
        assertEquals(1, restored.memory.size)
        assertEquals(MemoryBank.CAT_BUDGET, restored.memory.first().category)
        assertEquals(3, restored.memory.first().useCount)
        assertEquals(0.85, restored.memory.first().importance, 0.0001)
        assertEquals(listOf("بودجه", "budget"), restored.memory.first().tags)
        assertEquals(1, restored.logs.size)
        assertEquals(1, restored.audits.size)
        assertEquals("fa", restored.preferences["lang"])
        assertEquals("بازار پشتیبان", restored.answers["market_name"])
    }

    @Test
    fun tamperedPayloadIsRejected() {
        val json = Backup.encode(snapshot(), "0.2.0", 20_000L)
        val tampered = json.replace("۲۰ میلیون", "۹۹ میلیون")
        assertNotEquals(json, tampered)
        try {
            Backup.inspect(tampered)
            fail("چک‌سام نباید قبول می‌کرد")
        } catch (expected: Backup.BackupException) {
            assertTrue(expected.message!!.contains("چک‌سام"))
        }
    }

    @Test
    fun unknownSchemaIsRejected() {
        val json = Backup.encode(snapshot(), "0.2.0", 20_000L).replace(Backup.SCHEMA, "hushyar.backup/9")
        try {
            Backup.inspect(json)
            fail("نسخهٔ ناشناخته نباید قبول شود")
        } catch (expected: Backup.BackupException) {
            assertTrue(expected.message!!.contains("پشتیبانی"))
        }
    }

    @Test
    fun brokenJsonFailsCleanly() {
        try {
            Backup.inspect("{ not json")
            fail("JSON ناقص نباید قبول شود")
        } catch (expected: Backup.BackupException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }

    @Test
    fun v2BackupsRemainRestorable() {
        val legacy = Backup.encode(Backup.Snapshot(listings = listOf(listing()), memory = listOf(memory())), "0.2.0", 5_000L, schema = "hushyar.backup/2")
        val info = Backup.inspect(legacy)
        assertEquals("hushyar.backup/2", info.schema)
        val restored = Backup.decode(legacy)
        assertEquals(1, restored.listings.size)
        assertTrue(restored.knowledge.isEmpty())
    }

    @Test
    fun knowledgeSurvivesTheRoundTrip() {
        val knowledge = KnowledgeItem(
            id = "k1",
            topic = "قیمت-گوشی",
            question = "قیمت گوشی چقدر است؟",
            claim = "قیمت گوشی ۵۰ میلیون تومان است",
            category = MemoryBank.CAT_FACT,
            numericValue = 50_000_000.0,
            unit = "تومان",
            url = "https://example.com/x",
            domain = "example.com",
            confidence = 0.7,
            createdAt = 30_000L,
            lastVerifiedAt = 31_000L,
            sourceCount = 2,
            supersededById = "k2",
            layer = "قیمت",
            tags = listOf("قیمت")
        )
        val json = Backup.encode(snapshot().copy(knowledge = listOf(knowledge)), "0.3.0", 40_000L)
        assertEquals(1, Backup.inspect(json).counts["knowledge"])
        val restored = Backup.decode(json).knowledge.single()
        assertEquals("k1", restored.id)
        assertEquals(50_000_000.0, restored.numericValue!!, 1.0)
        assertEquals("تومان", restored.unit)
        assertEquals("k2", restored.supersededById)
        assertEquals(2, restored.sourceCount)
        assertEquals("قیمت", restored.layer)
        assertFalse(restored.fresh)
    }

    @Test
    fun selectiveKnowledgeArchivePreservesEveryKnowledgeFieldAndChecksum() {
        val item = KnowledgeItem(
            id = "knowledge-001",
            topic = "ورق گالوانیزه ۰٫۵",
            question = "قیمت امروز چیست؟",
            claim = "قیمت ثبت‌شده با منبع و زمان",
            category = MemoryBank.CAT_FACT,
            attribute = "price",
            numericValue = 123456.75,
            unit = "تومان",
            url = "https://example.com/source",
            domain = "example.com",
            confidence = 0.91,
            createdAt = 1_700_000_000_123L,
            lastVerifiedAt = 1_700_000_100_456L,
            ttlDays = 23,
            sourceCount = 4,
            supersededById = "knowledge-002",
            layer = "قیمت",
            tags = listOf("ورق", "گالوانیزه")
        )
        val json = Backup.encodeKnowledge(listOf(item), "0.17.1", 1_800_000_000_000L)
        val info = Backup.inspectKnowledge(json)
        assertEquals(Backup.KNOWLEDGE_SCHEMA, info.schema)
        assertEquals(1, info.counts["knowledge"])
        assertEquals(item, Backup.decodeKnowledge(json).single())
        assertFalse(json.contains("preferences"))

        val tampered = json.replace("قیمت ثبت‌شده", "قیمت دستکاری‌شده")
        try {
            Backup.inspectKnowledge(tampered)
            fail("چک‌سام دانش باید تغییر را رد کند")
        } catch (expected: Backup.BackupException) {
            assertTrue(expected.message!!.contains("چک‌سام"))
        }
    }

    @Test
    fun settingsArchiveIsIndependentAndOmitsChatSelectionAndSecrets() {
        val snapshot = Backup.SettingsSnapshot(
            preferences = mapOf(
                "local_model_id" to ir.aai.hushyar.domain.ModelCatalog.recommended.id,
                "log.enabled" to "1",
                "chat.active_id" to "chat-private",
                "api_token" to "DO_NOT_EXPORT_THIS_SECRET",
                "iron_seed_v2_full" to "1",
                "qwen_batch_bb9e0626_seeded" to "1",
                "engine_probe" to "diagnostic-cache"
            ),
            huggingFaceDatasetUrl = "https://huggingface.co/datasets/owner/repo",
            huggingFaceConfigured = true
        )
        val json = Backup.encodeSettings(snapshot, "0.17.1", 1_800_000_000_000L)
        val info = Backup.inspectSettings(json)
        val restored = Backup.decodeSettings(json)

        assertEquals(Backup.SETTINGS_SCHEMA, info.schema)
        assertEquals(2, info.counts["preferences"])
        assertEquals(mapOf(
            "local_model_id" to ir.aai.hushyar.domain.ModelCatalog.recommended.id,
            "log.enabled" to "1"
        ), restored.preferences)
        assertEquals("https://huggingface.co/datasets/owner/repo", restored.huggingFaceDatasetUrl)
        assertTrue(restored.huggingFaceConfigured)
        assertFalse(json.contains("personalBackend"))
        assertFalse(json.contains("chat.active_id"))
        assertFalse(json.contains("DO_NOT_EXPORT_THIS_SECRET"))
        assertFalse(json.contains("iron_seed_v2_full"))
        assertFalse(json.contains("qwen_batch_bb9e0626_seeded"))
        assertFalse(json.contains("engine_probe"))

        try {
            Backup.decodeKnowledge(json)
            fail("فایل تنظیمات نباید به‌عنوان دانش پذیرفته شود")
        } catch (expected: Backup.BackupException) {
            assertTrue(expected.message!!.contains("پشتیبانی"))
        }
    }

    @Test
    fun oldSettingsArchiveIgnoresLegacyPersonalBackendLocation() {
        val encoded = Backup.encodeSettings(
            Backup.SettingsSnapshot(
                preferences = mapOf("research_depth" to "balanced"),
                huggingFaceDatasetUrl = "https://huggingface.co/datasets/owner/repo",
                huggingFaceConfigured = false
            ),
            "0.17.1",
            1_800_000_000_001L
        )
        val envelope = MiniJson.parse(encoded) as Json.Obj
        val data = envelope["data"] as Json.Obj
        val legacyData = Json.Obj(data.fields + ("personalBackend" to MiniJson.obj(
            "url" to MiniJson.str("https://old.example.org"),
            "pin" to MiniJson.str("a".repeat(64))
        )))
        val legacyEnvelope = Json.Obj(envelope.fields + mapOf(
            "data" to legacyData,
            "sha256" to MiniJson.str(Backup.sha256(MiniJson.write(legacyData, pretty = false)))
        ))

        val restored = Backup.decodeSettings(MiniJson.write(legacyEnvelope))
        assertEquals(mapOf("research_depth" to "balanced"), restored.preferences)
        assertEquals("https://huggingface.co/datasets/owner/repo", restored.huggingFaceDatasetUrl)
    }

    @Test
    fun settingsArchiveRejectsCredentialKeysEvenWithAValidChecksum() {
        val settings = Backup.SettingsSnapshot(
            preferences = mapOf("hf_token" to "secret"),
            huggingFaceDatasetUrl = "https://huggingface.co/datasets/owner/repo"
        )
        val json = Backup.encodeSettings(settings, "0.17.1", 10L)
        assertFalse(json.contains("hf_token"))
        assertFalse(json.contains("secret"))
        assertTrue(Backup.decodeSettings(json).preferences.isEmpty())
    }

    @Test
    fun separateConversationsAndPendingMessagesSurviveBackup() {
        val threads = listOf(
            ChatThread("c1", "قیمت نبشی", 1_000L, 3_000L),
            ChatThread("c2", "گفت‌وگوی دیگر", 4_000L, 5_000L)
        )
        val answer = Answer("price", "پاسخ قبلی", citations = listOf(Citation("K1", "جدول", "https://example.org/p")),
            trace = listOf("بررسی محلی"), refused = false)
        val turns = listOf(
            ChatTurn("t1", "c1", "قیمت نبشی ۴ چنده؟", "قیمت نبشی ۴ چنده؟", answer, 2_000L, 2_100L),
            ChatTurn("t2", "c1", "منبعش؟", "منبعش؟", answer, 3_000L, 3_100L),
            ChatTurn("t3", "c2", "سلام", createdAt = 5_000L, failure = "پاسخ به پایان نرسید")
        )
        val encoded = Backup.encode(Backup.Snapshot(threads = threads, turns = turns,
            preferences = mapOf("chat.active_id" to "c1")), "0.14.0", 6_000L)
        assertEquals(2, Backup.inspect(encoded).counts["threads"])
        assertEquals(3, Backup.inspect(encoded).counts["turns"])
        val decoded = Backup.decode(encoded)
        assertEquals(threads, decoded.threads)
        assertEquals(turns, decoded.turns)
        assertEquals(listOf(Citation("K1", "جدول", "https://example.org/p")), decoded.turns.first().answer!!.citations)
        assertEquals("c1", decoded.preferences["chat.active_id"])
    }

    @Test
    fun genuineV4WithoutConversationBlocksRestoresAsEmptyChats() {
        val modern = MiniJson.parse(Backup.encode(Backup.Snapshot(), "0.13.0", 6_000L,
            schema = "hushyar.backup/4")) as Json.Obj
        val data = modern["data"] as Json.Obj
        val oldData = Json.Obj(data.fields.filterKeys { it != "threads" && it != "turns" })
        val oldEnvelope = Json.Obj(modern.fields + mapOf(
            "data" to oldData,
            "sha256" to MiniJson.str(Backup.sha256(MiniJson.write(oldData, pretty = false)))
        ))
        val restored = Backup.decode(MiniJson.write(oldEnvelope))
        assertTrue(restored.threads.isEmpty())
        assertTrue(restored.turns.isEmpty())
    }

    @Test
    fun orphanConversationMessageIsRejectedEvenWithValidChecksum() {
        val orphan = ChatTurn("t-orphan", "missing", "سلام", createdAt = 1L)
        val encoded = Backup.encode(Backup.Snapshot(turns = listOf(orphan)), "0.14.0", 2L)
        try {
            Backup.decode(encoded)
            fail("پیامِ بدون گفت‌وگو نباید بازیابی شود")
        } catch (expected: Backup.BackupException) {
            assertTrue(expected.message!!.contains("گفت‌وگو"))
        }
    }

    @Test
    fun emptySnapshotIsStillValid() {
        val json = Backup.encode(Backup.Snapshot(), "0.2.0", 1L)
        val info = Backup.inspect(json)
        assertEquals(0, info.counts["memory"])
        val restored = Backup.decode(json)
        assertTrue(restored.packs.isEmpty())
        assertEquals(null, restored.activePackId)
    }

    @Test
    fun markdownLogIsHumanReadableAndTimestamped() {
        val md = Markdown.log(
            listOf(
                LogEvent(1, 1_700_000_000_000L, "answer", "agent", "پاسخ وب", "q=تست"),
                LogEvent(2, 1_700_000_060_000L, "backup", "user", "بک‌آپ ساخته شد", "")
            )
        )
        assertTrue(md.startsWith("# گزارش فعالیت هوشیار"))
        assertTrue(md.contains("## خط زمانی"))
        assertTrue(md.contains("پاسخ وب"))
        assertTrue(md.contains("1402")) // Jalali year of Nov 2023
    }

    @Test
    fun markdownMemoryGroupsByCategory() {
        val md = Markdown.memory(listOf(memory()))
        assertTrue(md.contains(MemoryBank.CAT_BUDGET))
        assertTrue(md.contains("m1"))
        assertTrue(md.contains("۰.۸۵") || md.contains("0.85"))
    }

    @Test
    fun markdownLogOfEmptySetIsStillAValidDocument() {
        val md = Markdown.log(emptyList())
        assertTrue(md.contains("رویدادی ثبت نشده"))
        assertFalse(md.contains("## خط زمانی\n\n###"))
    }
}
