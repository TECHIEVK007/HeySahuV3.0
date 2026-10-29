package ai.sahu.heysahu.voice

import ai.sahu.heysahu.core.Greeting
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuState
import ai.sahu.heysahu.memory.MemoryStore
import android.content.Context
import ai.sahu.heysahu.core.SahuLog as Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalTime

/** Speaks a short time-of-day greeting on cold start, with the user's name if Sahu remembers it. Main thread. */
object Greeter {
    suspend fun greet(context: Context) {
        try { greetSafely(context) }
        catch (c: kotlinx.coroutines.CancellationException) { throw c }
        catch (t: Throwable) {
            if (t !is Exception && t !is LinkageError) throw t
            ai.sahu.heysahu.core.CrashJournal.record("optional greeting", t)
            SahuBus.set(SahuState.Idle)
        }
    }
    private suspend fun greetSafely(context: Context) {
        val facts = withContext(Dispatchers.IO) { MemoryStore.get(context).recent(50) }.map { it.text }
        val text = Greeting.text(LocalTime.now(), Greeting.nameFrom(facts))
        val tts = VoiceModels.tts(context)
        tts.begin(
            onStart = { SahuBus.set(SahuState.Speaking(text)) },
            onWord = { SahuBus.wordPulse.value++ },
            onLevel = { SahuBus.speakLevel.value = it },
            onEnd = { err ->
                // A voice that isn't ready yet just means no spoken greeting; never an error on screen.
                if (err != null) Log.i("SahuVoice", "greeting skipped: $err")
                SahuBus.speakLevel.value = null
                if (SahuBus.state.value is SahuState.Speaking) SahuBus.set(SahuState.Idle)
            },
        )
        tts.enqueue(text)
        tts.finish()
    }
}
