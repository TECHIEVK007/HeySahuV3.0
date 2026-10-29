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
        listOf(ModelCatalog.KOKORO, ModelCatalog.PIPER).forEach { assertFalse(it.id, ModelCatalog.isConfigured(it)) }
        assertTrue(ModelCatalog.isConfigured(ModelCatalog.GEMMA))
        val ok = ModelCatalog.GEMMA.copy(url = "https://host.example/g.litertlm", sha256 = "a".repeat(64))
        assertTrue(ModelCatalog.isConfigured(ok))
        assertFalse(ModelCatalog.isConfigured(ok.copy(url = "http://host.example/g"))) // https only
        assertFalse(ModelCatalog.isConfigured(ok.copy(sha256 = "abc")))
        assertTrue(ModelCatalog.GEMMA.url.contains("/resolve/6e5c4f1e395deb959c494953478fa5cec4b8008f/"))
        assertEquals(2_588_147_712L, ModelCatalog.GEMMA.downloadBytes)
        assertEquals("181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c", ModelCatalog.GEMMA.sha256)
    }
    @Test fun releaseBrainRequiresAnInstallationReceiptButDebugAdbStillWorks() {
        val root = tmp.newFolder("receipt")
        val e = ModelCatalog.GEMMA.copy(target = "tiny", installedBytes = 3, downloadBytes = 3)
        java.io.File(root, e.target).writeText("abc")
        assertTrue(ModelFiles.valid(root, e, allowDebugInstall = true))
        assertFalse(ModelFiles.valid(root, e, allowDebugInstall = false))
        java.io.File(root, e.target + ".verified").writeText("${e.sha256}\n3\n")
        assertTrue(ModelFiles.valid(root, e, allowDebugInstall = false))
        java.io.File(root, e.target + ".verified").writeText("wrong\n3\n")
        assertFalse(ModelFiles.valid(root, e, allowDebugInstall = true))
    }

}
