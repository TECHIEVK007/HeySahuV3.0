package ai.sahu.heysahu.service

import ai.sahu.heysahu.R
import ai.sahu.heysahu.wake.SherpaWakeEngine
import ai.sahu.heysahu.wake.WakeEvents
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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Microphone foreground service for wake-word spotting.
 * Android 14+ only allows a microphone FGS to start while the app is visible, so only the UI starts it.
 */
class WakeService : Service() {
    private val engine by lazy { SherpaWakeEngine(applicationContext) }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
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
            WakeEvents.errors.tryEmit("Can't start listening right now")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!WakeEvents.running.value) {
            WakeEvents.running.value = true
            engine.start(
                onWake = { vibrate(); WakeEvents.detections.tryEmit(it) },
                onError = { WakeEvents.errors.tryEmit(it); stopSelf() },
            )
        }
        // Not sticky: a system restart would be a background start, which Android 14+ forbids for the mic.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        engine.stop()
        WakeEvents.running.value = false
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
            .setContentTitle("Sahu is listening for Hey Sahu / Sahana")
            .setContentText("On device · audio never leaves your phone")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        }
        vibrator.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    companion object {
        private const val TAG = "SahuWake"
        private const val CHANNEL_ID = "wake"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "ai.sahu.heysahu.STOP_WAKE"

        /** Call only from visible UI. */
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, WakeService::class.java))
        fun stop(context: Context) = context.stopService(Intent(context, WakeService::class.java))
    }
}
