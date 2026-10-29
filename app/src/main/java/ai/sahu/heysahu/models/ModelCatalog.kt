package ai.sahu.heysahu.models

/**
 * Downloadable models: ONE place for URLs and SHA-256 hashes.
 *
 * TODO(hosting): replace every "TODO" URL and hash with your own hosting before release. Don't point release
 * builds at gated Hugging Face URLs. Until an entry is configured, the app refuses to download it and explains how
 * to install it instead (debug: `adb push` into the same models/ folder, which keeps working either way).
 *
 * Archives must be .zip (unpacked on the phone with java.util.zip). Repack the sherpa-onnx .tar.bz2 files as zip
 * with the model folder at the top level, e.g. kokoro-int8-multi-lang-v1_0/model.int8.onnx.
 */
object ModelCatalog {
    const val PLACEHOLDER = "TODO"

    enum class Kind { BRAIN, VOICE }

    data class Entry(
        val id: String,
        val title: String,
        val kind: Kind,
        /** Approximate download size, for the UI and the free-space check. */
        val downloadBytes: Long,
        /** Space after install (archives are unpacked). */
        val installedBytes: Long,
        val url: String,
        val sha256: String,
        /** File (or folder, for archives) inside models/. */
        val target: String,
        val isZip: Boolean,
        /** Path inside models/ whose presence means "installed" (works for adb-pushed copies too). */
        val marker: String,
    )

    val GEMMA = Entry(
        id = "gemma", title = "Offline brain (Gemma 4 E2B)", kind = Kind.BRAIN,
        downloadBytes = 2_590_000_000, installedBytes = 2_590_000_000,
        url = "$PLACEHOLDER: https://your-host.example/models/gemma-4-E2B-it.litertlm",
        sha256 = "$PLACEHOLDER: sha256 of gemma-4-E2B-it.litertlm",
        target = "gemma-4-E2B-it.litertlm", isZip = false, marker = "gemma-4-E2B-it.litertlm",
    )

    val KOKORO = Entry(
        id = "kokoro", title = "Natural voice (Kokoro)", kind = Kind.VOICE,
        downloadBytes = 150_000_000, installedBytes = 182_000_000,
        url = "$PLACEHOLDER: https://your-host.example/models/kokoro-int8-multi-lang-v1_0.zip",
        sha256 = "$PLACEHOLDER: sha256 of the zip",
        target = "kokoro-int8-multi-lang-v1_0", isZip = true, marker = "kokoro-int8-multi-lang-v1_0/model.int8.onnx",
    )

    val PIPER = Entry(
        id = "piper", title = "Light voice (Piper amy)", kind = Kind.VOICE,
        downloadBytes = 25_000_000, installedBytes = 36_000_000,
        url = "$PLACEHOLDER: https://your-host.example/models/vits-piper-en_US-amy-medium-int8.zip",
        sha256 = "$PLACEHOLDER: sha256 of the zip",
        target = "vits-piper-en_US-amy-medium-int8", isZip = true, marker = "vits-piper-en_US-amy-medium-int8/en_US-amy-medium.onnx",
    )

    val ALL = listOf(GEMMA, KOKORO, PIPER)

    fun byId(id: String?) = ALL.firstOrNull { it.id == id }

    /** Real https URL and a 64-hex-digit hash; placeholders are never downloaded. */
    fun isConfigured(e: Entry) =
        e.url.startsWith("https://") && Regex("^[0-9a-f]{64}$").matches(e.sha256.lowercase())
}
