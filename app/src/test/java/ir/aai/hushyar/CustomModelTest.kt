package ir.aai.hushyar

import ir.aai.hushyar.data.ImportResult
import ir.aai.hushyar.data.InstallResult
import ir.aai.hushyar.data.FetchHandle
import ir.aai.hushyar.data.ModelFetcher
import ir.aai.hushyar.data.ModelInstaller
import ir.aai.hushyar.data.ModelStore
import ir.aai.hushyar.data.ModelTransfer
import ir.aai.hushyar.domain.CustomModels
import ir.aai.hushyar.domain.LocalPrompt
import ir.aai.hushyar.domain.ModelCatalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/** v0.19 — a GGUF the user trained: no link, no pin, only a file on the phone. */
class CustomModelTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val name = "AAIP2-Qwen3-Core-Q4_K_M.gguf"
    private fun file(split: Int? = null, arch: String? = "qwen3") = GgufAndFitTest().gguf(arch = arch, split = split)

    private fun add(store: ModelStore, bytes: ByteArray, displayName: String? = name, size: Long? = bytes.size.toLong()) =
        ModelTransfer(store).import(
            { ByteArrayInputStream(bytes) }, acceptCustom = true, displayName = displayName, expectedBytes = size
        )

    private object NoNetwork : ModelFetcher {
        override fun open(url: String, fromByte: Long): FetchHandle = error("must not touch the network")
    }

    @After
    fun forget() {
        ModelCatalog.custom = emptyList()
    }

    @Test
    fun aTrainedModelIsAcceptedAndNamedAfterItsFile() {
        val store = ModelStore(folder.newFolder("models"))
        val spec = (add(store, file()) as ImportResult.Installed).spec

        assertEquals("AAIP2-Qwen3-Core-Q4_K_M", spec.title)
        assertEquals("qwen3", spec.family)
        assertTrue(spec.custom && spec.url.isEmpty())
        assertTrue(store.installed(spec))
        assertFalse(File(store.dir, "incoming.gguf").exists())
        assertTrue("the Qwen3 template must be used", LocalPrompt.chat(spec.family, "s", "u").contains("<|im_start|>system"))
    }

    @Test
    fun itIsStillThereAfterARestart() {
        val dir = folder.newFolder("models")
        val spec = (add(ModelStore(dir), file()) as ImportResult.Installed).spec

        val again = ModelStore(dir).customModels()

        assertEquals(listOf(spec.id), again.map { it.id })
        assertEquals(spec.title, again[0].title)
        ModelCatalog.custom = again
        assertEquals(spec.id, ModelCatalog.find(spec.id).id)
        assertEquals("the user's own model is listed first", spec.id, ModelCatalog.selectable.first().id)
    }

    @Test
    fun theSameFileTwiceIsOneModel() {
        val store = ModelStore(folder.newFolder("models"))
        val first = (add(store, file()) as ImportResult.Installed).spec
        val second = (add(store, file(), displayName = "renamed.gguf") as ImportResult.Installed).spec
        assertEquals(first.id, second.id)
        assertEquals(1, store.customModels().size)
    }

    /** Some file providers do not report a size; that must not block the import. */
    @Test
    fun anUnknownSizeAndNameAreAccepted() {
        val result = add(ModelStore(folder.newFolder("models")), file(), displayName = null, size = null)
        assertEquals("Test-Model", (result as ImportResult.Installed).spec.title)
    }

    @Test
    fun filesThatCannotRunAreRefusedWithAReasonAndLeaveNothing() {
        val store = ModelStore(folder.newFolder("models"))
        val notAModel = add(store, "PK\u0003\u0004 not a model at all".toByteArray()) as ImportResult.Failed
        assertTrue(notAModel.reason.contains("GGUF"))
        assertTrue((add(store, file(split = 3)) as ImportResult.Failed).reason.contains("3"))
        assertTrue(add(store, file(arch = null)) is ImportResult.Failed)
        assertEquals(emptyList<String>(), store.dir.list().orEmpty().toList())
    }

    @Test
    fun deletingItRemovesTheWeightsAndTheDescription() {
        val store = ModelStore(folder.newFolder("models"))
        val spec = (add(store, file()) as ImportResult.Installed).spec
        assertTrue(store.delete(spec))
        assertTrue(store.customModels().isEmpty())
        assertEquals(0, store.dir.list().orEmpty().size)
    }

    @Test
    fun aModelWithoutALinkIsNeverDownloaded() {
        val store = ModelStore(folder.newFolder("models"))
        val spec = (add(store, file()) as ImportResult.Installed).spec
        store.delete(spec)
        val result = ModelInstaller(store, NoNetwork).install(spec)
        assertTrue((result as InstallResult.Failed).reason.contains("لینک"))
    }

    @Test
    fun aDamagedDescriptionIsIgnoredNotTrusted() {
        assertNull(CustomModels.decode("{\"id\":\"../../etc\",\"bytes\":\"5\",\"sha256\":\"aa\"}"))
        assertNull(CustomModels.decode("not json"))
        assertFalse(CustomModels.isId("qwen3-0.6b-q4km"))
    }
}
