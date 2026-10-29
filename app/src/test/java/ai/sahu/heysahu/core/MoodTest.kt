package ai.sahu.heysahu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class MoodTest {
    @Test fun emotionRules() {
        assertEquals(Emotion.STRESSED, EmotionRules.classify("I'm so stressed about this deadline"))
        assertEquals(Emotion.SAD, EmotionRules.classify("I feel lonely tonight"))
        assertEquals(Emotion.SAD, EmotionRules.classify("I'm not happy with how today went"))
        assertEquals(Emotion.EXCITED, EmotionRules.classify("Guess what, I got the job"))
        assertEquals(Emotion.HAPPY, EmotionRules.classify("Thanks, that was a great day"))
        assertEquals(Emotion.NEUTRAL, EmotionRules.classify("What's the capital of France"))
        assertEquals(Emotion.NEUTRAL, EmotionRules.classify("slow down and sit down")) // "down" alone isn't sad
        assertTrue(EmotionRules.worthModelCheck("I feel weird today"))
        assertFalse(EmotionRules.worthModelCheck("set a timer"))
        assertEquals(Emotion.STRESSED, Emotion.fromTag("Stressed."))
        assertNull(Emotion.fromTag("purple"))
    }

    @Test fun moodsAreBoundedAndSleepyAtNight() {
        assertEquals(Mood.CARING, Moods.forEmotion(Emotion.SAD))
        assertEquals(Mood.CARING, Moods.forEmotion(Emotion.STRESSED))
        assertEquals(Mood.EXCITED, Moods.forEmotion(Emotion.EXCITED))
        assertEquals(Mood.SLEEPY, Moods.effective(Mood.HAPPY, LocalTime.of(23, 30)))
        assertEquals(Mood.SLEEPY, Moods.effective(Mood.NEUTRAL, LocalTime.of(4, 59)))
        assertEquals(Mood.CARING, Moods.effective(Mood.CARING, LocalTime.of(2, 0))) // caring wins at night
        assertEquals(Mood.HAPPY, Moods.effective(Mood.HAPPY, LocalTime.of(5, 0)))
    }

    @Test fun greeting() {
        assertEquals("Vamsi", Greeting.nameFrom(listOf("you like tea", "your name is vamsi")))
        assertEquals("Vamsi", Greeting.nameFrom(listOf("your name is Vamsi Krishna.")))
        assertEquals("Sai", Greeting.nameFrom(listOf("you like to be called sai")))
        assertNull(Greeting.nameFrom(listOf("your sister's name is priya"))) // someone else's name
        assertEquals("Good morning, Vamsi! What's on your mind?", Greeting.text(LocalTime.of(8, 0), "Vamsi"))
        assertEquals("Good evening! What's on your mind?", Greeting.text(LocalTime.of(19, 0), null))
        assertEquals("Hey! It's late. Anything on your mind?", Greeting.text(LocalTime.of(1, 0), null))
    }
}
