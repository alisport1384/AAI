package ir.aai.hushyar

import android.app.Application
import ir.aai.hushyar.data.Db
import ir.aai.hushyar.data.Repos
import ir.aai.hushyar.domain.KnowledgeItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SelectiveBackupDatabaseTest {
    private lateinit var app: Application
    private lateinit var db: Db
    private lateinit var repos: Repos

    @Before fun before() {
        app = RuntimeEnvironment.getApplication()
        app.deleteDatabase("hushyar.db")
        db = Db(app)
        repos = Repos(db)
    }

    @After fun after() {
        db.close()
        app.deleteDatabase("hushyar.db")
    }

    private fun fact(id: String, claim: String = "ادعای $id") = KnowledgeItem(
        id = id,
        topic = "موضوع $id",
        question = "پرسش $id",
        claim = claim,
        category = "fact",
        url = "https://example.org/$id",
        domain = "example.org",
        confidence = 0.8,
        createdAt = 100L,
        lastVerifiedAt = 200L,
        layer = "ویژگی",
        tags = listOf("تست")
    )

    @Test
    fun knowledgeReplaceIsAtomicAndScopedToKnowledgeTable() {
        repos.addMemory("note", "یادداشت باقی بماند")
        repos.putPreference("research_depth", "deep")
        repos.importKnowledge(listOf(fact("old-a"), fact("old-b")), replaceExisting = true)

        val stats = repos.importKnowledge(listOf(fact("new-a")), replaceExisting = true)

        assertEquals(1, stats.added)
        assertEquals(2, stats.removed)
        assertEquals(1, stats.totalAfter)
        assertEquals(listOf("new-a"), repos.knowledgeAllComplete().map { it.id })
        assertEquals("deep", repos.preference("research_depth"))
        assertEquals("یادداشت باقی بماند", repos.memoryAll(10).single().text)
        assertTrue(repos.chatThreads().isEmpty())
    }

    @Test
    fun knowledgeMergeUpsertsByIdAndLeavesOtherFactsInPlace() {
        repos.importKnowledge(listOf(fact("a"), fact("b")), replaceExisting = true)

        val stats = repos.importKnowledge(
            listOf(fact("a", "ادعای بازیابی‌شده"), fact("c")),
            replaceExisting = false
        )

        assertEquals(1, stats.added)
        assertEquals(1, stats.updated)
        assertEquals(0, stats.removed)
        assertEquals(3, stats.totalAfter)
        assertEquals("ادعای بازیابی‌شده", repos.knowledgeByTopic("موضوع a").single().claim)
        assertEquals(setOf("a", "b", "c"), repos.knowledgeAllComplete().map { it.id }.toSet())
    }

    @Test
    fun completeKnowledgeSnapshotDoesNotStopAtTheUiWindowLimit() {
        val rows = (0..5000).map { fact("item-$it") }
        repos.importKnowledge(rows, replaceExisting = true)

        assertEquals(5001, repos.knowledgeAllComplete().size)
        assertEquals(5001, repos.snapshot().knowledge.size)
    }

    @Test
    fun replacingSettingsPreservesChatSelectionAndKnowledge() {
        val thread = repos.chatCreate()
        repos.putPreference("old.setting", "discard-me")
        repos.putPreference("iron_seed_v2_full", "1")
        repos.putPreference("qwen.batch.last_sync", "123")
        repos.putPreference("engine_probe", "cached")
        repos.importKnowledge(listOf(fact("kept")), replaceExisting = true)

        repos.restoreSettingsPreferences(mapOf("research_depth" to "deep"), replaceExisting = true)

        assertEquals(thread.id, repos.chatSelectedId())
        assertEquals("deep", repos.preference("research_depth"))
        assertNull(repos.preference("old.setting"))
        assertEquals("1", repos.preference("iron_seed_v2_full"))
        assertEquals("123", repos.preference("qwen.batch.last_sync"))
        assertEquals("cached", repos.preference("engine_probe"))
        assertEquals(listOf("kept"), repos.knowledgeAllComplete().map { it.id })
    }
}
