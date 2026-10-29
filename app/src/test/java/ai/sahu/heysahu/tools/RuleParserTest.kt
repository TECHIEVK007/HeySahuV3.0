package ai.sahu.heysahu.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuleParserTest {
    private fun call(text: String) = RuleParser.parse(text)

    @Test fun alarmsAndTimers() {
        assertEquals(ToolCall("set_alarm", mapOf("time" to "7 am")), call("Set an alarm for 7 am"))
        assertEquals(ToolCall("set_alarm", mapOf("time" to "seven thirty am")), call("SET AN ALARM FOR SEVEN THIRTY A M"))
        assertEquals(ToolCall("set_alarm", mapOf("time" to "six")), call("wake me up at six"))
        assertEquals(ToolCall("set_timer", mapOf("duration" to "5 minutes")), call("set a timer for 5 minutes"))
        assertEquals(ToolCall("set_timer", mapOf("duration" to "ten minute")), call("Hey Sahu, ten minute timer please"))
        assertNull(call("set an alarm")) // no time: let the LLM ask
    }

    @Test fun infoAndToggles() {
        assertEquals(ToolCall("current_time"), call("What time is it?"))
        assertEquals(ToolCall("current_date"), call("what's the date"))
        assertEquals(ToolCall("battery_level"), call("how much battery do i have"))
        assertEquals(ToolCall("flashlight", mapOf("on" to "true")), call("Turn on the flashlight"))
        assertEquals(ToolCall("flashlight", mapOf("on" to "false")), call("torch off"))
        assertEquals(ToolCall("flashlight", mapOf("on" to "true")), call("switch the flash light on"))
    }

    @Test fun contacts() {
        assertEquals(ToolCall("call_contact", mapOf("name" to "amma")), call("Call Amma"))
        assertEquals(ToolCall("call_contact", mapOf("name" to "ravi kumar")), call("please call ravi kumar"))
        assertEquals(ToolCall("message_contact", mapOf("name" to "amma", "message" to "i'm running late")), call("Message Amma saying I'm running late"))
        assertEquals(ToolCall("message_contact", mapOf("name" to "amma", "message" to "i'm running late")), call("text amma i'm running late"))
        assertEquals(ToolCall("message_contact", mapOf("name" to "priya", "message" to "see you soon")), call("send a message to Priya that see you soon"))
        assertNull(call("call me later"))
        assertNull(call("text me"))
    }

    @Test fun appsSettingsAndPlaces() {
        assertEquals(ToolCall("open_app", mapOf("app" to "youtube")), call("Open YouTube"))
        assertEquals(ToolCall("open_app", mapOf("app" to "whatsapp")), call("launch the whatsapp app"))
        assertEquals(ToolCall("open_settings_panel", mapOf("panel" to "wifi")), call("open wifi settings"))
        assertEquals(ToolCall("open_settings_panel", mapOf("panel" to "bluetooth")), call("turn on bluetooth"))
        assertEquals(ToolCall("open_settings_panel", mapOf("panel" to "volume")), call("volume"))
        assertEquals(ToolCall("navigate", mapOf("destination" to "the airport")), call("Navigate to the airport"))
        assertEquals(ToolCall("navigate", mapOf("destination" to "mg road")), call("how do I get to MG Road"))
        assertEquals(ToolCall("add_calendar_event", mapOf("details" to "dentist tomorrow at 5 pm")), call("add an event dentist tomorrow at 5 pm"))
    }

    @Test fun chatIsNotAnAction() {
        assertNull(call("I love you"))
        assertNull(call("tell me a joke"))
        assertNull(call("how was your day"))
        assertNull(call(""))
    }
}
