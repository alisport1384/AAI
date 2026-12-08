package ir.aai.hushyar

import ir.aai.hushyar.core.MiniJson
import ir.aai.hushyar.domain.HuggingFaceRag
import org.junit.Assert.*
import org.junit.Test

class HuggingFaceRagTest {
    @Test fun acceptsDatasetIdAndRepoUrls() {
        assertEquals("AliErfun/aaip", HuggingFaceRag.parseDatasetRef("AliErfun/aaip").repoId)
        val ref = HuggingFaceRag.parseDatasetRef("https://huggingface.co/datasets/AliErfun/aaip/tree/main/data/rag")
        assertEquals("AliErfun/aaip", ref.repoId)
        assertEquals("main", ref.revision)
    }

    @Test fun rejectsNonHttpsOrUntrustedHost() {
        assertThrows(IllegalArgumentException::class.java) {
            HuggingFaceRag.parseDatasetRef("https://example.com/datasets/AliErfun/aaip")
        }
        assertThrows(IllegalArgumentException::class.java) {
            HuggingFaceRag.parseDatasetRef("http://huggingface.co/datasets/AliErfun/aaip")
        }
    }

    @Test fun mapsUploaderRagChunkToGroundedKnowledge() {
        val raw = MiniJson.parse("""{"id":"chunk-1","record_type":"rag","title":"مشخصات میلگرد","category":"specs","subcategory":"rebar","url":"https://example.org/source","host":"example.org","text":"میلگرد A3 برای سازه‌های بتنی استفاده می‌شود و قطر آن در این نمونه ۱۶ میلی‌متر است.","quality":88,"idx":2,"lang":"fa","scanned_at":"2026-12-01T10:00:00Z"}""")
        val first = HuggingFaceRag.toKnowledgeItem(raw, "AliErfun/aaip", "data/rag/specs/2026-12-01.jsonl", 2, 1_800_000_000_000L)!!
        val again = HuggingFaceRag.toKnowledgeItem(raw, "AliErfun/aaip", "data/rag/specs/2026-12-01.jsonl", 99, 1_800_000_000_000L)!!
        assertEquals(first.id, again.id) // idempotent across imports
        assertEquals("rag", first.layer)
        assertEquals("example.org", first.domain)
        assertEquals("https://example.org/source", first.url)
        assertTrue(first.claim.contains("میلگرد A3"))
        assertEquals(0.88, first.confidence, 0.0001)
        assertTrue(first.tags.contains("dataset:AliErfun/aaip"))
    }

    @Test fun ignoresNonRagAndShortRecords() {
        val nonRag = MiniJson.parse("""{"record_type":"raw","text":"این متن برای آزمون بسیار طولانی است و نباید وارد RAG شود."}""")
        assertNull(HuggingFaceRag.toKnowledgeItem(nonRag, "a/b", "data/rag/a.jsonl", 1))
    }
}
