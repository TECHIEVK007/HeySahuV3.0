package ai.sahu.heysahu.service

import ai.sahu.heysahu.R
import ai.sahu.heysahu.core.AppState
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuState
import ai.sahu.heysahu.voice.VoicePipeline
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import ai.sahu.heysahu.core.SahuLog as Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Microphone foreground service running the voice pipeline (wake word → ASR → reply).
 * Android 14+ only allows a microphone FGS to start while the app is visible, so only the UI starts it.
 */
class WakeService : Service() {
    private var pipeline: ai.sahu.heysahu.voice.VoiceSession? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        active = this
        ai.sahu.heysahu.core.CrashJournal.mark("service command=${intent?.action?.substringAfterLast('.')}")
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ANSWER -> {
                val p = pipeline
                if (p != null) p.answer(intent.getBooleanExtra(EXTRA_YES, false)) else SahuBus.confirmCard.value = null
                return START_NOT_STICKY
            }
            ACTION_WAKE_OFF -> {
                disableWake()
                return START_NOT_STICKY
            }
        }
        if (intent?.action == ACTION_WAKE_ON && !wakeRequested) {
            stopSelf() // stale queued start: consent was withdrawn before Android delivered it
            return START_NOT_STICKY
        }
        // ACTION_TALK / ACTION_WAKE_ON: both need the mic in the foreground.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            SahuBus.set(SahuState.Error("Microphone permission is not allowed"))
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        } catch (e: Exception) { // e.g. started while the app wasn't visible on Android 14+
            Log.w(TAG, "startForeground refused", e)
            SahuBus.set(SahuState.Error("Can't start listening right now"))
            stopSelf()
            return START_NOT_STICKY
        }
        ai.sahu.heysahu.core.recoverOperation("microphone service start", { message ->
            SahuBus.set(SahuState.Error(message)); stopSelf()
        }) {
        val p = pipeline ?: pipelineFactory(
            applicationContext,
            { SahuBus.lastWake.value = it; vibrate() },
            { stopSelf() },
            { SahuBus.set(SahuState.Error(it)); stopSelf() },
        ).also {
            pipeline = it
            it.start()
        }
        when (intent?.action) {
            ACTION_WAKE_ON -> {
                p.wakeEnabled = true
                SahuBus.wakeRunning.value = true
                AppState.reschedule()
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
            }
            ACTION_TALK -> p.talk(startConversation = intent.getBooleanExtra(EXTRA_CONVERSATION, false))
            ACTION_INJECT -> intent.getStringExtra(EXTRA_TEXT)?.let(p::inject)
        }
        }
        // Not sticky: a system restart would be a background start, which Android 14+ forbids for the mic.
        return START_NOT_STICKY
    }

    /** Disabling never starts a service from an ON_STOP/background callback. Main thread only. */
    private fun disableWake() {
        SahuBus.wakeRunning.value = false
        SahuBus.wakeReady.value = false
        SahuBus.amplitude.value = 0f
        AppState.reschedule()
        pipeline?.wakeEnabled = false
        if (pipeline == null || pipeline?.isWaiting == true) stopSelf()
    }

    override fun onDestroy() {
        if (active === this) active = null
        ai.sahu.heysahu.core.recoverOperation("microphone service stop", { SahuBus.set(SahuState.Error(it)) }) { pipeline?.stop() }
        pipeline = null
        SahuBus.wakeRunning.value = false
        SahuBus.wakeReady.value = false
        SahuBus.confirmCard.value = null
        AppState.reschedule()
        SahuBus.amplitude.value = 0f
        if (SahuBus.state.value !is SahuState.Error) SahuBus.set(SahuState.Idle)
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Wake word", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(if (SahuBus.wakeRunning.value) "Sahu is listening for Hey Sahu / Sahana" else "Sahu is listening")
            .setContentText("On device · audio never leaves your phone")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun vibrate() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
            }
            if (vibrator?.hasVibrator() == true) vibrator.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { ai.sahu.heysahu.core.CrashJournal.record("optional wake haptic", e) }
    }

    companion object {
        private var active: WakeService? = null
        @Volatile private var wakeRequested = false
        internal var pipelineFactory: (Context, (ai.sahu.heysahu.wake.WakeDetection) -> Unit, () -> Unit, (String) -> Unit) -> ai.sahu.heysahu.voice.VoiceSession = ::VoicePipeline

        /** Main thread: stop generation before data or model files are removed. */
        fun stopActive(context: Context) {
            wakeRequested = false
            ai.sahu.heysahu.core.recoverOperation("stop active microphone", { SahuBus.set(SahuState.Error(it)) }) { active?.pipeline?.stop() }
            active?.pipeline = null
            active = null
            context.stopService(Intent(context, WakeService::class.java))
            SahuBus.wakeRunning.value = false
            SahuBus.wakeReady.value = false
            SahuBus.amplitude.value = 0f
        }

        private const val TAG = "SahuWake"
        private const val CHANNEL_ID = "wake"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "ai.sahu.heysahu.STOP"
        private const val ACTION_TALK = "ai.sahu.heysahu.TALK"
        private const val ACTION_WAKE_ON = "ai.sahu.heysahu.WAKE_ON"
        private const val ACTION_WAKE_OFF = "ai.sahu.heysahu.WAKE_OFF"
        private const val ACTION_ANSWER = "ai.sahu.heysahu.ANSWER"
        private const val ACTION_INJECT = "ai.sahu.heysahu.INJECT"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_CONVERSATION = "conversation"

        /** "Let's talk": a continuous conversation until silence or "bye". Visible UI only. */
        fun startConversation(context: Context) = ContextCompat.startForegroundService(
            context, Intent(context, WakeService::class.java).setAction(ACTION_TALK).putExtra(EXTRA_CONVERSATION, true),
        )

        /** Handle [text] as a spoken request (card buttons, e.g. "plan my day"). Visible UI only. */
        fun inject(context: Context, text: String) = ContextCompat.startForegroundService(
            context, Intent(context, WakeService::class.java).setAction(ACTION_INJECT).putExtra(EXTRA_TEXT, text),
        )
        private const val EXTRA_YES = "yes"

        /** Yes/No tapped on the confirm card. The service is running whenever a card is shown. */
        fun answer(context: Context, yes: Boolean) =
            context.startService(Intent(context, WakeService::class.java).setAction(ACTION_ANSWER).putExtra(EXTRA_YES, yes))

        /** Start one spoken turn now. Call only from visible UI (Android 14+ mic FGS rule). */
        fun talk(context: Context) = ContextCompat.startForegroundService(context, Intent(context, WakeService::class.java).setAction(ACTION_TALK))

        /** Turn wake-word listening on (visible UI only) or off. */
        fun setWake(context: Context, on: Boolean) {
            wakeRequested = on
            ai.sahu.heysahu.core.CrashJournal.mark(if (on) "wake requested" else "wake cancelled")
            val intent = Intent(context, WakeService::class.java).setAction(if (on) ACTION_WAKE_ON else ACTION_WAKE_OFF)
            if (on) {
                ContextCompat.startForegroundService(context, intent)
            } else if (active != null) {
                active?.disableWake()
            } else {
                context.stopService(Intent(context, WakeService::class.java)) // cancel a start still pending in Android
                SahuBus.wakeRunning.value = false
                SahuBus.wakeReady.value = false
                SahuBus.amplitude.value = 0f
            }
        }
    }
}
