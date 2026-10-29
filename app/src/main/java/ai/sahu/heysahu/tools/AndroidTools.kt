package ai.sahu.heysahu.tools

import ai.sahu.heysahu.R
import ai.sahu.heysahu.core.AppState
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Starts activities only while the app is visible (Android blocks background starts); otherwise a tap-to-open notification. */
class Launcher(private val context: Context) {
    enum class Result { STARTED, NOTIFIED, NO_APP }

    fun launch(intent: Intent, label: String): Result {
        if (intent.resolveActivity(context.packageManager) == null) return Result.NO_APP
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (AppState.foreground) {
            return try {
                context.startActivity(intent)
                Result.STARTED
            } catch (e: ActivityNotFoundException) {
                Result.NO_APP
            }
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Actions", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(context, label.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(label.hashCode(), NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(label)
            .setContentText("Tap to continue")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build())
        return Result.NOTIFIED
    }

    /** Speech for [r] given what success means for this action. */
    fun speech(r: Result, started: String, what: String): ToolResult = when (r) {
        Result.STARTED -> ToolResult(true, started)
        Result.NOTIFIED -> ToolResult(false, "Android won't let me open that from the background, so I put it in your notifications. Tap it to $what.")
        Result.NO_APP -> ToolResult(false, "There's no app on this phone that can $what.")
    }

    private companion object {
        const val CHANNEL = "actions"
    }
}

fun androidTools(context: Context): ToolRegistry {
    val launcher = Launcher(context)
    return ToolRegistry(
        listOf(
            CurrentTimeTool, CurrentDateTool, BatteryTool(context), FlashlightTool(context),
            SetAlarmTool(launcher), SetTimerTool(launcher), OpenAppTool(context, launcher),
            CallContactTool(context, launcher), MessageContactTool(context, launcher),
            NavigateTool(launcher), AddCalendarEventTool(launcher), OpenSettingsPanelTool(launcher),
            PlanMyDayTool(context),
        )
    )
}

private fun ready(summary: String, run: suspend () -> ToolResult) = Plan.Ready(summary, execute = run)

object CurrentTimeTool : Tool {
    override val name = "current_time"
    override val description = "Tell the current local time."
    override val parameters = emptyList<ToolParam>()
    override val risk = Risk.LOW
    override suspend fun prepare(args: Map<String, String>) = ready("Checking the time") {
        ToolResult(true, "It's ${Parsing.spoken(LocalTime.now())}.")
    }
}

object CurrentDateTool : Tool {
    override val name = "current_date"
    override val description = "Tell today's date and day of the week."
    override val parameters = emptyList<ToolParam>()
    override val risk = Risk.LOW
    override suspend fun prepare(args: Map<String, String>) = ready("Checking the date") {
        ToolResult(true, "Today is ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()))}.")
    }
}

class BatteryTool(private val context: Context) : Tool {
    override val name = "battery_level"
    override val description = "Tell the phone's battery percentage and whether it is charging."
    override val parameters = emptyList<ToolParam>()
    override val risk = Risk.LOW
    override suspend fun prepare(args: Map<String, String>) = ready("Checking the battery") {
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct !in 0..100) ToolResult(false, "I couldn't read the battery level.")
        else ToolResult(true, "Battery is at $pct percent${if (bm.isCharging) " and charging" else ""}.")
    }
}

class FlashlightTool(private val context: Context) : Tool {
    override val name = "flashlight"
    override val description = "Turn the phone's flashlight (torch) on or off."
    override val parameters = listOf(ToolParam("on", "\"true\" to turn on, \"false\" to turn off"))
    override val risk = Risk.LOW
    override suspend fun prepare(args: Map<String, String>): Plan {
        val on = args["on"]?.lowercase() in setOf("true", "on", "1", "yes")
        val cm = context.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return Plan.Fail("This phone doesn't have a flashlight I can use.")
        return ready("Turning the flashlight ${if (on) "on" else "off"}") {
            try {
                cm.setTorchMode(id, on)
                ToolResult(true, "Flashlight ${if (on) "on" else "off"}.")
            } catch (e: Exception) {
                ToolResult(false, "I couldn't switch the flashlight. The camera might be in use.")
            }
        }
    }
}

class SetAlarmTool(private val launcher: Launcher) : Tool {
    override val name = "set_alarm"
    override val description = "Set an alarm in the clock app."
    override val parameters = listOf(ToolParam("time", "alarm time, e.g. \"7:30 AM\""), ToolParam("label", "optional alarm label", required = false))
    override val risk = Risk.MEDIUM
    override suspend fun prepare(args: Map<String, String>): Plan {
        val t = args["time"]?.let(Parsing::clockTime) ?: return Plan.Fail("I didn't catch the time for the alarm.")
        val at = Parsing.nextOccurrence(t, LocalDateTime.now()).toLocalTime()
        val spoken = Parsing.spoken(at)
        return ready("Setting an alarm for $spoken") {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            args["label"]?.takeIf { it.isNotBlank() }?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            launcher.speech(launcher.launch(intent, "Set alarm for $spoken"), "", "set the alarm")
        }
    }
}

class SetTimerTool(private val launcher: Launcher) : Tool {
    override val name = "set_timer"
    override val description = "Start a countdown timer in the clock app."
    override val parameters = listOf(ToolParam("duration", "length, e.g. \"5 minutes\" or \"1 hour 30 minutes\""))
    override val risk = Risk.MEDIUM
    override suspend fun prepare(args: Map<String, String>): Plan {
        val d = args["duration"]?.let(Parsing::duration) ?: return Plan.Fail("I didn't catch how long the timer should be.")
        if (d.seconds > 24 * 3600) return Plan.Fail("Timers can be at most 24 hours.")
        val spoken = Parsing.spoken(d)
        return ready("Starting a $spoken timer") {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, d.seconds.toInt())
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            launcher.speech(launcher.launch(intent, "Start $spoken timer"), "", "start the timer")
        }
    }
}

class OpenAppTool(private val context: Context, private val launcher: Launcher) : Tool {
    override val name = "open_app"
    override val description = "Open an installed app by name."
    override val parameters = listOf(ToolParam("app", "app name, e.g. \"YouTube\""))
    override val risk = Risk.LOW

    private data class App(val label: String, val pkg: String)

    override suspend fun prepare(args: Map<String, String>): Plan {
        val query = args["app"]?.takeIf { it.isNotBlank() } ?: return Plan.Fail("Which app should I open?")
        val pm = context.packageManager
        // Visible thanks to the MAIN/LAUNCHER <queries> entry; no QUERY_ALL_PACKAGES.
        val apps = withContext(Dispatchers.IO) {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.pkg != context.packageName }
                .distinctBy { it.pkg }
        }
        val pkg = args["package"]
        val matches = if (pkg != null) apps.filter { it.pkg == pkg } else Fuzzy.best(query, apps, { it.label })
        return when {
            matches.isEmpty() -> Plan.Fail("I couldn't find an app called $query.")
            matches.size > 1 -> Plan.Choose(
                "I found ${matches.size}: ${matches.take(4).joinToString(", ") { it.label }}. Which one?",
                matches.take(4).map { Plan.Choose.Option(it.label, mapOf("app" to it.label, "package" to it.pkg)) },
            )
            else -> matches.single().let { app ->
                ready("Opening ${app.label}") {
                    val intent = pm.getLaunchIntentForPackage(app.pkg) ?: return@ready ToolResult(false, "I can't open ${app.label}.")
                    launcher.speech(launcher.launch(intent, "Open ${app.label}"), "Opening ${app.label}.", "open ${app.label}")
                }
            }
        }
    }
}

/** A contact's phone number, from READ_CONTACTS. */
internal data class Phone(val name: String, val number: String, val type: String)

internal fun findPhones(context: Context, query: String): List<Phone> {
    val rows = mutableListOf<Phone>()
    context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
        ),
        null, null, null,
    )?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(0) ?: continue
            val number = c.getString(1) ?: continue
            val type = ContactsContract.CommonDataKinds.Phone.getTypeLabel(context.resources, c.getInt(2), c.getString(3)).toString()
            rows += Phone(name, number, type)
        }
    }
    return Fuzzy.best(query, rows, { it.name }).distinctBy { it.number.filter(Char::isDigit).takeLast(10) }
}

/** Shared by call/message: permission, lookup, "which one?", then a HIGH-risk plan for one number. */
private suspend fun contactPlan(context: Context, args: Map<String, String>, verb: String, onReady: (Phone) -> Plan): Plan {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
        return Plan.NeedsPermission(Manifest.permission.READ_CONTACTS, "I need access to your contacts to find people to $verb.")
    }
    val name = args["name"]?.takeIf { it.isNotBlank() } ?: return Plan.Fail("Who should I $verb?")
    args["number"]?.let { return onReady(Phone(args["display"] ?: name, it, args["type"].orEmpty())) }
    val phones = withContext(Dispatchers.IO) { findPhones(context, name) }
    return when {
        phones.isEmpty() -> Plan.Fail("I couldn't find $name in your contacts.")
        phones.size == 1 -> onReady(phones.single())
        else -> phones.take(4).let { top ->
            Plan.Choose(
                "I found ${top.size}: ${top.joinToString(", ") { "${it.name}, ${it.type.lowercase()}" }}. Which one?",
                top.map {
                    Plan.Choose.Option(
                        "${it.name} ${it.type}",
                        args + mapOf("number" to it.number, "display" to it.name, "type" to it.type),
                    )
                },
            )
        }
    }
}

class CallContactTool(private val context: Context, private val launcher: Launcher) : Tool {
    override val name = "call_contact"
    override val description = "Call someone from the user's contacts. Opens the dialer with the number; the user presses call."
    override val parameters = listOf(ToolParam("name", "contact name, e.g. \"Amma\""))
    override val risk = Risk.HIGH
    override suspend fun prepare(args: Map<String, String>) = contactPlan(context, args, "call") { p ->
        Plan.Ready(
            "Call ${p.name}",
            ConfirmCard("Call ${p.name}?", listOf(p.number, p.type).filter { it.isNotBlank() }.joinToString(" · "), ConfirmCard.Kind.CALL),
        ) {
            // ACTION_DIAL, never ACTION_CALL: the user always presses the call button themselves.
            val r = launcher.launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", p.number, null)), "Call ${p.name}")
            launcher.speech(r, "I've opened the dialer with ${p.name}'s number. Press call when you're ready.", "call ${p.name}")
        }
    }
}

class MessageContactTool(private val context: Context, private val launcher: Launcher) : Tool {
    override val name = "message_contact"
    override val description = "Write a text message to someone from the user's contacts. Opens the messaging app prefilled; the user presses send."
    override val parameters = listOf(ToolParam("name", "contact name"), ToolParam("message", "message text", required = false))
    override val risk = Risk.HIGH
    override suspend fun prepare(args: Map<String, String>) = contactPlan(context, args, "message") { p ->
        val body = args["message"].orEmpty().trim()
        Plan.Ready(
            "Message ${p.name}",
            ConfirmCard("Message ${p.name}?", if (body.isNotEmpty()) "“$body”" else p.number, ConfirmCard.Kind.MESSAGE),
        ) {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", p.number, null)).putExtra("sms_body", body)
            launcher.speech(launcher.launch(intent, "Message ${p.name}"), "I've opened a message to ${p.name}. Press send when you're ready.", "message ${p.name}")
        }
    }
}

class NavigateTool(private val launcher: Launcher) : Tool {
    override val name = "navigate"
    override val description = "Show directions to a place in the maps app."
    override val parameters = listOf(ToolParam("destination", "place or address"))
    override val risk = Risk.MEDIUM
    override suspend fun prepare(args: Map<String, String>): Plan {
        val dest = args["destination"]?.trim()?.takeIf { it.isNotEmpty() } ?: return Plan.Fail("Where do you want to go?")
        return ready("Getting directions to $dest") {
            launcher.speech(launcher.launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))), "Directions to $dest"), "", "show directions")
        }
    }
}

class AddCalendarEventTool(private val launcher: Launcher) : Tool {
    override val name = "add_calendar_event"
    override val description = "Start a new calendar event (opens the calendar to review and save)."
    override val parameters = listOf(ToolParam("details", "what and when, e.g. \"dentist tomorrow at 5 pm\""))
    override val risk = Risk.MEDIUM
    override suspend fun prepare(args: Map<String, String>): Plan {
        val details = args["details"]?.takeIf { it.isNotBlank() } ?: return Plan.Fail("What should the event be?")
        val ev = Parsing.event(details, LocalDateTime.now())
        val whenText = ev.start?.let { " for ${it.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))} at ${Parsing.spoken(it.toLocalTime())}" }.orEmpty()
        return ready("Opening a new calendar event, ${ev.title}$whenText") {
            val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, ev.title)
            ev.start?.let {
                val ms = it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ms).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ms + 3_600_000)
            }
            launcher.speech(launcher.launch(intent, "New event: ${ev.title}"), "Tap save to keep it.", "add the event")
        }
    }
}

class OpenSettingsPanelTool(private val launcher: Launcher) : Tool {
    override val name = "open_settings_panel"
    override val description = "Show Wi-Fi, Bluetooth or volume controls (apps can't toggle these directly)."
    override val parameters = listOf(ToolParam("panel", "\"wifi\", \"bluetooth\" or \"volume\""))
    override val risk = Risk.LOW
    override suspend fun prepare(args: Map<String, String>): Plan {
        val (action, label) = when (args["panel"]?.lowercase()) {
            "wifi", "wi-fi", "internet" ->
                (if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS) to "Wi-Fi"
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth"
            "volume", "sound" -> (if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS) to "volume"
            else -> return Plan.Fail("I can show Wi-Fi, Bluetooth or volume settings.")
        }
        return ready("Opening $label settings") {
            launcher.speech(launcher.launch(Intent(action), "$label settings"), "Here are your $label settings.", "open $label settings")
        }
    }
}

/** Process-wide agent, so a pending confirmation survives the voice service restarting. Main thread. */
object Actions {
    private var agent: ActionAgent? = null
    private var registry: ToolRegistry? = null

    fun registry(context: Context): ToolRegistry = registry ?: androidTools(context.applicationContext).also { registry = it }
    fun agent(context: Context): ActionAgent = agent ?: ActionAgent(registry(context)).also { agent = it }
}

/** Reads today's remaining calendar events and the next alarm, then says a short plan. */
class PlanMyDayTool(private val context: Context) : Tool {
    override val name = "plan_my_day"
    override val description = "Summarise the user's remaining calendar events today and their next alarm."
    override val parameters = emptyList<ToolParam>()
    override val risk = Risk.LOW

    override suspend fun prepare(args: Map<String, String>): Plan {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return Plan.NeedsPermission(Manifest.permission.READ_CALENDAR, "I need to read your calendar to plan your day.")
        }
        return Plan.Ready("Checking your day") {
            val now = LocalDateTime.now()
            val events = withContext(Dispatchers.IO) { todayEvents(now) }
            val alarm = context.getSystemService(android.app.AlarmManager::class.java)?.nextAlarmClock?.triggerTime
                ?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), ZoneId.systemDefault()) }
            ToolResult(true, DayPlan.speech(events, alarm, now))
        }
    }

    private fun todayEvents(now: LocalDateTime): List<DayPlan.Event> {
        val zone = ZoneId.systemDefault()
        val start = now.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val end = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val out = mutableListOf<DayPlan.Event>()
        CalendarContract.Instances.query(
            context.contentResolver,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY),
            start, end,
        )?.use { c ->
            while (c.moveToNext()) {
                val allDay = c.getInt(3) == 1
                out += DayPlan.Event(
                    title = c.getString(0)?.takeIf { it.isNotBlank() } ?: "an event",
                    start = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(1)), zone),
                    end = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(2)), zone),
                    allDay = allDay,
                )
            }
        }
        return out
    }
}
