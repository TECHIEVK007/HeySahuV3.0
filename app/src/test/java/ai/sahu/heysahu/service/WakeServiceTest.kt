package ai.sahu.heysahu.service

import ai.sahu.heysahu.core.*
import ai.sahu.heysahu.voice.*
import android.Manifest
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WakeServiceTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private var controller: org.robolectric.android.controller.ServiceController<WakeService>? = null
    private class Session : VoiceSession {
        override val isWaiting = true
        override var wakeEnabled = false
        var started = false; var stopped = false; var failStop = false
        override fun start() { started = true }
        override fun stop() { stopped = true; if (failStop) throw UnsatisfiedLinkError("synthetic stop failure") }
        override fun talk(startConversation: Boolean) { }
        override fun inject(text: String) { }
        override fun answer(yes: Boolean) { }
    }
    private val session = Session()
    @Before fun setup() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        SahuBus.state.value = SahuState.Idle
        WakeService.pipelineFactory = { _, _, _, _ -> session }
    }
    @After fun cleanup() {
        controller?.destroy()
        WakeService.stopActive(app)
        WakeService.pipelineFactory = ::VoicePipeline
    }
    private fun requestedIntent(): Intent {
        WakeService.setWake(app, true)
        return shadowOf(app).nextStartedService
    }
    private fun deliver(intent: Intent) {
        controller = Robolectric.buildService(WakeService::class.java).create()
        controller!!.get().onStartCommand(intent, 0, 1)
    }
    @Test fun constructorLinkageFailureIsRecordedInsteadOfEscapingServiceCallback() {
        WakeService.pipelineFactory = { _, _, _, _ -> throw UnsatisfiedLinkError("synthetic model load failure") }
        deliver(requestedIntent())
        assertTrue(SahuBus.state.value is SahuState.Error)
        assertTrue(CrashJournal.read(app).contains("microphone service start"))
        assertTrue(CrashJournal.read(app).contains("UnsatisfiedLinkError"))
        java.io.File("build/reports/diagnostics/service-fault-injection.txt").apply {
            parentFile?.mkdirs(); writeText("SYNTHETIC FAULT INJECTION — NOT A PHONE CRASH LOG\n" + CrashJournal.read(app))
        }
    }
    @Test fun stopLinkageFailureCannotEscapeOnDestroy() {
        deliver(requestedIntent()); assertTrue(session.started)
        session.failStop = true
        controller!!.destroy(); controller = null
        assertTrue(session.stopped); assertFalse(SahuBus.wakeRunning.value)
    }
    @Test fun revokedPermissionDoesNotConstructARecordingPipeline() {
        val intent = requestedIntent()
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        deliver(intent)
        assertFalse(session.started); assertTrue(SahuBus.state.value is SahuState.Error)
    }
    @Test fun cancelBeforeQueuedStartDeliveryNeverStartsRecording() {
        val queued = requestedIntent()
        WakeService.setWake(app, false)
        deliver(queued)
        assertFalse(session.started); assertFalse(SahuBus.wakeRunning.value)
    }
    @Test fun normalStartAndStopResetVisibleState() {
        deliver(requestedIntent()); assertTrue(session.started)
        controller!!.destroy(); controller = null
        assertTrue(session.stopped); assertFalse(SahuBus.wakeRunning.value); assertEquals(0f, SahuBus.amplitude.value)
    }
    @Test fun disablingActiveWakeDoesNotSendAnAndroidBackgroundStartCommand() {
        deliver(requestedIntent())
        assertNull(shadowOf(app).nextStartedService)
        WakeService.setWake(app, false)
        assertNull(shadowOf(app).nextStartedService)
        assertFalse(session.wakeEnabled)
        assertFalse(SahuBus.wakeRunning.value)
    }

}
