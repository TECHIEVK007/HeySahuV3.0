package ai.sahu.heysahu.tools

/**
 * Common English phrasings → a tool call, before any LLM. Conservative: anything unusual falls through to the
 * LLM (function calling) and then to chat. Args are the user's own phrases; the tools parse them.
 */
object RuleParser {
    private fun r(p: String) = Regex(p)

    private val LEAD = r("^(?:(?:hey )?(?:sahu|sahana)[, ]+)?(?:okay[, ]+|ok[, ]+)?(?:please )?(?:can you |could you |would you |will you )?")
    private val TRAIL = r("(?: please| for me| now)+$")

    private val PLAN_DAY = r("^(?:plan my day|what(?:'s| is| does) my (?:day|schedule)(?: look like)?(?: today)?|what do i have (?:on )?today|what's on (?:my calendar|my schedule) today|my day)$")
    private val TIME = r("^(?:what(?:'s| is) the time|what time is it|tell me the time|time please)")
    private val DATE = r("^(?:what(?:'s| is) (?:the |today's )?date|what day is (?:it|today)|what's today)")
    private val BATTERY = r("\\bbattery\\b")
    private val TORCH_1 = r("^(?:turn|switch|put) (on|off) (?:the |my )?(?:flash ?light|torch)$")
    private val TORCH_2 = r("^(?:turn|switch|put) (?:the |my )?(?:flash ?light|torch) (on|off)$")
    private val TORCH_3 = r("^(?:flash ?light|torch) (on|off)$")
    private val ALARM = r("^(?:(?:set|create|make|add) (?:an? |my )?alarm(?: for| at)?|wake me(?: up)?(?: at| by)?|alarm (?:for|at)) (.+)$")
    private val TIMER = r("^(?:(?:set|start) (?:an? |the )?timer(?: for)?|timer for) (.+)$")
    private val TIMER_2 = r("^(?:set |start )?(?:an? )?(.+?) timer$")
    private val SETTINGS = r("^(?:open |show |go to )?(?:the |my )?(wi ?fi|wifi|internet|bluetooth|volume|sound)(?: settings| panel| controls)?$")
    private val SETTINGS_TOGGLE = r("^(?:turn|switch) (?:on|off) (?:the )?(wi ?fi|wifi|bluetooth)$")
    private val MESSAGE = r("^(?:message|text|sms|send (?:an? )?(?:message|text|sms) to|send) (.+?)(?: (?:saying|that says|to say|that) (.+))?$")
    private val CALL = r("^(?:call|phone|ring|dial|video call) (.+)$")
    private val NAVIGATE = r("^(?:navigate|directions|get directions|drive|take me|get me|show me the way|route me)(?: to)? (.+)$|^how do i get to (.+)$")
    private val CALENDAR = r("^(?:add|create|schedule|put|make)(?: an?)?(?: new)? (?:event|meeting|appointment|calendar event)(?: to my calendar| in my calendar)?(?: called| named| for)? (.+)$|^(?:add|put) (.+?) (?:to|in|on) my calendar$")
    private val OPEN = r("^(?:open|launch|start) (?:the )?(.+?)(?: app)?$")

    private val NOT_A_NAME = setOf("me", "you", "it", "that", "this", "us", "them", "him", "her")

    fun parse(text: String): ToolCall? {
        val t = Parsing.normalize(text).replace(LEAD, "").replace(TRAIL, "").trim()
        if (t.isEmpty()) return null

        if (PLAN_DAY.containsMatchIn(t)) return ToolCall("plan_my_day")
        if (TIME.containsMatchIn(t)) return ToolCall("current_time")
        if (DATE.containsMatchIn(t)) return ToolCall("current_date")
        if (BATTERY.containsMatchIn(t) && t.split(' ').size <= 8) return ToolCall("battery_level")
        (TORCH_1.find(t) ?: TORCH_2.find(t) ?: TORCH_3.find(t))?.let { return ToolCall("flashlight", mapOf("on" to (it.groupValues[1] == "on").toString())) }
        ALARM.find(t)?.let { m ->
            if (Parsing.clockTime(m.groupValues[1]) != null) return ToolCall("set_alarm", mapOf("time" to m.groupValues[1]))
        }
        (TIMER.find(t) ?: TIMER_2.find(t))?.let { m ->
            if (Parsing.duration(m.groupValues[1]) != null) return ToolCall("set_timer", mapOf("duration" to m.groupValues[1]))
        }
        (SETTINGS.find(t) ?: SETTINGS_TOGGLE.find(t))?.let { return ToolCall("open_settings_panel", mapOf("panel" to panel(it.groupValues[1]))) }
        MESSAGE.find(t)?.let { m ->
            val who = m.groupValues[1]
            val body = m.groupValues[2]
            // Without "saying/that", the name is the first word: "text amma i'm late".
            val (name, msg) = if (body.isEmpty() && ' ' in who) who.substringBefore(' ') to who.substringAfter(' ') else who to body
            if (name !in NOT_A_NAME) return ToolCall("message_contact", mapOf("name" to name, "message" to msg))
        }
        CALL.find(t)?.let { m ->
            val name = m.groupValues[1].removePrefix("to ").removeSuffix(" on whatsapp").trim()
            if (name !in NOT_A_NAME && !name.startsWith("me ")) return ToolCall("call_contact", mapOf("name" to name))
        }
        NAVIGATE.find(t)?.let { m ->
            val place = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (place.isNotBlank()) return ToolCall("navigate", mapOf("destination" to place))
        }
        CALENDAR.find(t)?.let { m ->
            return ToolCall("add_calendar_event", mapOf("details" to m.groupValues[1].ifEmpty { m.groupValues[2] }))
        }
        OPEN.find(t)?.let { m -> return ToolCall("open_app", mapOf("app" to m.groupValues[1])) }
        return null
    }

    private fun panel(word: String) = when {
        word.startsWith("wi") || word == "internet" -> "wifi"
        word == "bluetooth" -> "bluetooth"
        else -> "volume"
    }
}
