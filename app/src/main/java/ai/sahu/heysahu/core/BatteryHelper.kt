package ai.sahu.heysahu.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import ai.sahu.heysahu.core.SahuLog as Log

/** Many phones stop background apps aggressively; this opens the right screen per manufacturer, with plain steps. */
object BatteryHelper {
    enum class Oem(val label: String) {
        XIAOMI("Xiaomi / Redmi / POCO"),
        OPPO_ONEPLUS_REALME("OPPO / OnePlus / realme"),
        VIVO("vivo / iQOO"),
        SAMSUNG("Samsung"),
        HUAWEI("Huawei / Honor"),
        OTHER("your phone"),
    }

    fun oemFor(manufacturer: String, brand: String = ""): Oem {
        val m = "$manufacturer $brand".lowercase()
        return when {
            listOf("xiaomi", "redmi", "poco").any { it in m } -> Oem.XIAOMI
            listOf("oppo", "oneplus", "realme").any { it in m } -> Oem.OPPO_ONEPLUS_REALME
            listOf("vivo", "iqoo").any { it in m } -> Oem.VIVO
            "samsung" in m -> Oem.SAMSUNG
            listOf("huawei", "honor").any { it in m } -> Oem.HUAWEI
            else -> Oem.OTHER
        }
    }

    fun steps(oem: Oem): List<String> = when (oem) {
        Oem.XIAOMI -> listOf("Turn on Autostart for HeySahu.", "Then in Battery saver, choose “No restrictions” for HeySahu.")
        Oem.OPPO_ONEPLUS_REALME -> listOf("Allow HeySahu to auto-launch / run in background.", "In Battery, set HeySahu to “Allow background activity”.")
        Oem.VIVO -> listOf("Allow HeySahu in Background power consumption (or High background power).", "Turn on Auto-start for HeySahu.")
        Oem.SAMSUNG -> listOf("Open Battery › Background usage limits.", "Make sure HeySahu is not in Sleeping or Deep sleeping apps.")
        Oem.HUAWEI -> listOf("In App launch, turn off “Manage automatically” for HeySahu.", "Then allow Auto-launch and Run in background.")
        Oem.OTHER -> listOf("Find HeySahu in the list.", "Choose “Don't optimise” or “Unrestricted”.")
    }

    /** OEM screens first (they move between OS versions, so several candidates), then Android's own settings. */
    private fun candidates(oem: Oem): List<ComponentName> = when (oem) {
        Oem.XIAOMI -> listOf(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        Oem.OPPO_ONEPLUS_REALME -> listOf(
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            ComponentName("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
        )
        Oem.VIVO -> listOf(
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
        )
        Oem.SAMSUNG -> listOf(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"))
        Oem.HUAWEI -> listOf(
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        )
        Oem.OTHER -> emptyList()
    }

    fun isUnrestricted(context: Context) =
        try { context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true }
        catch (e: Exception) { CrashJournal.record("battery status", e); false }

    /** Opens the best available screen. Returns false only if nothing could be opened. */
    fun open(context: Context, oem: Oem): Boolean {
        val intents = candidates(oem).map { Intent().setComponent(it) } +
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) +
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: Exception) { // not on this phone / not exported
                Log.i("SahuBattery", "can't open ${i.component ?: i.action}: ${e.javaClass.simpleName}")
            }
        }
        return false
    }
}
