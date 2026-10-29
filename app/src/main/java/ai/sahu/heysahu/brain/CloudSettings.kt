package ai.sahu.heysahu.brain

import ai.sahu.heysahu.BuildConfig
import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.DeviceProfile
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class BrainMode {
    ON_DEVICE, AUTO, CLOUD_ONLY;

    companion object {
        /** Never chosen: phones that can run Gemma stay on device; others use Auto (with Sahu Cloud when built in). */
        fun default(tier: BrainTier) = if (tier == BrainTier.FULL_LOCAL) ON_DEVICE else AUTO
    }
}

/** Where a reply came from; [label] is shown in the status pill. */
enum class ReplySource(val label: String) { ON_DEVICE("on device"), SAHU_CLOUD("Sahu Cloud"), OPENROUTER("OpenRouter") }

enum class CloudProvider(val source: ReplySource) {
    OPENROUTER(ReplySource.OPENROUTER),
    SAHU_CLOUD(ReplySource.SAHU_CLOUD);

    companion object {
        const val OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"

        /** OpenRouter only with explicit free model IDs, so a paid model is never used by accident. */
        fun isFreeOpenRouterModel(id: String) = id.isNotBlank() && id.trim().endsWith(":free") && ' ' !in id.trim()

        /** Sahu Cloud: any https URL (http only for local testing on the same machine). */
        fun isValidBaseUrl(url: String) = Regex("^https://[^\\s/]+(/\\S*)?$").matches(url.trim()) ||
            Regex("^http://(localhost|127\\.0\\.0\\.1|10\\.0\\.2\\.2)(:\\d+)?(/\\S*)?$").matches(url.trim())

        /** The server picks the real model; this name is only sent to the built-in Sahu Cloud. */
        const val BUILT_IN_SAHU_MODEL = "sahu"

        /**
         * Sahu Cloud from the user's fields, falling back to the built-in server ([builtInUrl], blank if none):
         * blank URL/model → built-in; no token → the random [installId], but only for the built-in server.
         */
        fun sahuCloudConfig(url: String, model: String, token: String?, builtInUrl: String, installId: String): CloudConfig? {
            val builtIn = builtInUrl.trim().trimEnd('/')
            val base = url.ifBlank { builtIn }
            if (!isValidBaseUrl(base)) return null
            val isBuiltIn = base == builtIn
            val m = model.ifBlank { if (isBuiltIn) BUILT_IN_SAHU_MODEL else return null }
            val key = token ?: installId.takeIf { isBuiltIn } ?: return null
            return CloudConfig(SAHU_CLOUD, base, m, key)
        }

        /** The saved default cloud brain; never chosen → the built-in Sahu Cloud when this build has one. */
        fun defaultCloud(saved: String?, hasBuiltIn: Boolean): CloudProvider? = when (saved) {
            null -> if (hasBuiltIn) SAHU_CLOUD else null
            else -> entries.firstOrNull { it.name == saved } // "NONE" → null
        }
    }
}

/** Everything the router and the cloud brain need; secrets already decrypted. Never log this. */
data class CloudConfig(
    val provider: CloudProvider,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
) {
    override fun toString() = "CloudConfig($provider, $baseUrl, $model, key=<redacted>)"
}

data class CloudPrefs(
    val mode: BrainMode = BrainMode.AUTO,
    val cloudDefault: CloudProvider? = null,
    val openRouterModel: String = "",
    val sahuUrl: String = "",
    val sahuModel: String = "",
    val shareMemories: Boolean = false,
    /** Masked secrets for display ("••••abcd"); null when none saved. */
    val openRouterKeyHint: String? = null,
    val sahuTokenHint: String? = null,
)

/** Brain settings. Plain values in SharedPreferences; keys and tokens encrypted with an Android Keystore AES-GCM key. */
class CloudSettings private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("brain_settings", Context.MODE_PRIVATE)
    private val secrets = SecretStore(prefs)
    private val tier = DeviceProfile.read(context).tier
    private val _state = MutableStateFlow(load())
    val state: StateFlow<CloudPrefs> = _state.asStateFlow()

    fun setMode(mode: BrainMode) = save { putString("mode", mode.name) }
    fun setCloudDefault(p: CloudProvider?) = save { putString("cloud_default", p?.name ?: "NONE") }
    fun setOpenRouterModel(id: String) = save { putString("or_model", id.trim()) }
    fun setSahuUrl(url: String) = save { putString("sahu_url", url.trim().trimEnd('/')) }
    fun setSahuModel(m: String) = save { putString("sahu_model", m.trim()) }
    fun setShareMemories(on: Boolean) = save { putBoolean("share_memories", on) }

    fun saveSecret(provider: CloudProvider, value: String) {
        secrets.put(secretName(provider), value.trim())
        _state.value = load()
    }

    fun removeSecret(provider: CloudProvider) {
        secrets.remove(secretName(provider))
        _state.value = load()
    }

    /** "Delete all data": settings and encrypted keys. */
    fun clear() {
        prefs.edit().clear().apply()
        _state.value = load()
    }

    /** Ready-to-use config for [provider], or null if it isn't fully set up (or the OpenRouter model isn't free). */
    fun config(provider: CloudProvider): CloudConfig? {
        val p = _state.value
        val key = secrets.get(secretName(provider))
        return when (provider) {
            CloudProvider.OPENROUTER -> p.openRouterModel.takeIf(CloudProvider::isFreeOpenRouterModel)
                ?.let { CloudConfig(provider, CloudProvider.OPENROUTER_BASE_URL, it, key ?: return null) }
            CloudProvider.SAHU_CLOUD -> CloudProvider.sahuCloudConfig(p.sahuUrl, p.sahuModel, key, BuildConfig.SAHU_CLOUD_URL, installId())
        }
    }

    /** Random per-install ID; the built-in Sahu Cloud limits requests per ID. Not tied to the device or the user. */
    private fun installId(): String = prefs.getString("install_id", null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("install_id", it).apply() }

    private fun secretName(p: CloudProvider) = if (p == CloudProvider.OPENROUTER) "openrouter_key" else "sahu_token"

    private fun save(edit: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(edit).apply()
        _state.value = load()
    }

    private fun load() = CloudPrefs(
        mode = prefs.getString("mode", null)?.let { runCatching { BrainMode.valueOf(it) }.getOrNull() } ?: BrainMode.default(tier),
        cloudDefault = CloudProvider.defaultCloud(prefs.getString("cloud_default", null), BuildConfig.SAHU_CLOUD_URL.isNotBlank()),
        openRouterModel = prefs.getString("or_model", "").orEmpty(),
        sahuUrl = prefs.getString("sahu_url", "").orEmpty(),
        sahuModel = prefs.getString("sahu_model", "").orEmpty(),
        shareMemories = prefs.getBoolean("share_memories", false),
        openRouterKeyHint = secrets.hint("openrouter_key"),
        sahuTokenHint = secrets.hint("sahu_token"),
    )

    companion object {
        @Volatile private var instance: CloudSettings? = null
        fun get(context: Context): CloudSettings = instance ?: synchronized(this) {
            instance ?: CloudSettings(context.applicationContext).also { instance = it }
        }
    }
}

/** AES-256-GCM with a non-exportable Android Keystore key; stores base64(iv ‖ ciphertext) in prefs. */
private class SecretStore(private val prefs: SharedPreferences) {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    fun put(name: String, value: String) {
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val blob = c.iv + c.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("secret_$name", Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    fun get(name: String): String? {
        val blob = prefs.getString("secret_$name", null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        return try {
            val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12)) }
            String(c.doFinal(blob, 12, blob.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            null // key lost (e.g. restored to a new device): treat as not set
        }
    }

    fun remove(name: String) = prefs.edit().remove("secret_$name").apply()

    /** Only the last 4 characters, for "saved" UI. */
    fun hint(name: String): String? = get(name)?.let { "••••" + it.takeLast(4) }

    private companion object {
        const val ALIAS = "sahu_cloud_secrets"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
