package ai.sahu.heysahu.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun zipSlipIsBlocked() {
        val dest = tmp.newFolder("staging")
        assertNotNull(ModelFiles.safeZipTarget(dest, "kokoro/model.int8.onnx"))
        assertNotNull(ModelFiles.safeZipTarget(dest, "kokoro/espeak-ng-data/en_dict"))
        assertNull(ModelFiles.safeZipTarget(dest, "../evil.so"))
        assertNull(ModelFiles.safeZipTarget(dest, "kokoro/../../evil.so"))
        assertNull(ModelFiles.safeZipTarget(dest, "/data/data/x/evil"))
    }

    @Test fun sha256MatchesKnownVector() {
        val f = tmp.newFile("abc.bin").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ModelFiles.sha256Hex(f))
    }

    @Test fun freeSpaceIncludesUnpackingAndMargin() {
        val e = ModelCatalog.KOKORO // zip: download + unpacked + 200 MB margin
        val need = e.downloadBytes + e.installedBytes + 200_000_000
        assertTrue(ModelFiles.hasSpace(need, e, alreadyDownloaded = 0))
        assertFalse(ModelFiles.hasSpace(need - 1, e, alreadyDownloaded = 0))
        assertTrue(ModelFiles.hasSpace(need - 50_000_000, e, alreadyDownloaded = 50_000_000)) // resuming needs less
    }

    @Test fun markerAloneDoesNotCountAsUsableVoiceInstallation() {
        val root = tmp.newFolder("models")
        val folder = java.io.File(root, ModelCatalog.KOKORO.target).apply { mkdirs() }
        java.io.File(folder, "model.int8.onnx").writeText("model")
        assertFalse(ModelFiles.valid(root, ModelCatalog.KOKORO))
        listOf("voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-zh.txt", "espeak-ng-data/en_dict").forEach {
            java.io.File(folder, it).apply { parentFile?.mkdirs(); writeText("data") }
        }
        assertTrue(ModelFiles.valid(root, ModelCatalog.KOKORO))
    }
    @Test fun emptyOrPartialBrainIsNotInstalled() {
        val root = tmp.newFolder("brain")
        java.io.File(root, ModelCatalog.GEMMA.target).writeText("partial")
        assertFalse(ModelFiles.valid(root, ModelCatalog.GEMMA))
    }

    @Test fun placeholdersAreNeverDownloaded() {
        ModelCatalog.ALL.forEach { assertFalse(it.id, ModelCatalog.isConfigured(it)) }
        val ok = ModelCatalog.GEMMA.copy(url = "https://host.example/g.litertlm", sha256 = "a".repeat(64))
        assertTrue(ModelCatalog.isConfigured(ok))
        assertFalse(ModelCatalog.isConfigured(ok.copy(url = "http://host.example/g"))) // https only
        assertFalse(ModelCatalog.isConfigured(ok.copy(sha256 = "abc")))
        assertTrue(ModelCatalog.ALL.none { "huggingface.co" in it.url }) // no gated HF links in the catalog
    }
}
