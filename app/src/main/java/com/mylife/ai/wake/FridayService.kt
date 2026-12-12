package com.mylife.ai.wake

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mylife.ai.MainActivity
import com.mylife.ai.MyLifeApp
import com.mylife.ai.phone.CallMonitor
import com.mylife.ai.phone.CallState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Listens for "Hey Friday" in the background, also while the phone is locked, as a microphone
 * foreground service with a permanent notification (Android requires it, and it has a Stop button).
 * On a match (and a voice-lock match, if enrolled) it frees the microphone and opens [WakeActivity]
 * over the lock screen, which takes the actual command.
 */
class FridayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var engine: WakeWordEngine
    private var wakeLock: PowerManager.WakeLock? = null
    private var awake = false
    private val autoResume = Runnable { if (awake) resumeListening() }

    private val app get() = application as MyLifeApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = WakeWordEngine(app.models)
        CallMonitor.start(this)
        scope.launch { CallMonitor.state.drop(1).collect { onCallState(it) } }
    }

    /**
     * Ringing: optionally announce it, and keep listening so "Hey Friday, call edu" can answer it.
     * In a call: Android gives the microphone to the call, so stop listening (also saves battery); resume after.
     */
    private fun onCallState(state: CallState) {
        when (state) {
            CallState.RINGING -> if (app.settings.announceCalls.value) {
                // Do not say the wake word here: Friday's own voice must not wake Friday.
                app.brain.speak("Call varudhu. Edukkanum-na ennai koopidunga.")
            }
            CallState.IN_CALL -> if (_status.value == STATUS_LISTENING || _status.value.startsWith("error")) pauseListening(STATUS_IN_CALL)
            CallState.IDLE -> if (_status.value == STATUS_IN_CALL) resumeListening()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallMonitor.start(this) // no-op if already watching or no permission yet
        when (intent?.action) {
            ACTION_STOP -> { app.settings.setWakeEnabled(false); stopEverything(); return START_NOT_STICKY }
            ACTION_PAUSE -> { pauseListening("paused"); return START_STICKY }
            ACTION_HOLD -> { main.removeCallbacks(autoResume); return START_STICKY }
            ACTION_RESUME -> { if (_status.value != STATUS_OFF) resumeListening(); return START_STICKY }
        }
        if (!goForeground()) return START_NOT_STICKY
        if (_status.value == STATUS_OFF || _status.value.startsWith("error")) {
            _status.value = STATUS_LOADING
            scope.launch {
                try {
                    engine.load()
                    resumeListening()
                } catch (e: Exception) {
                    _status.value = "error: ${e.message ?: "wake model load failed"}"
                }
            }
        }
        return START_STICKY
    }

    private fun goForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, listeningNotification(), type)
        true
    } catch (e: Exception) {
        // Android 14+: a microphone service can only start while Friday is open on screen.
        _status.value = "error: open Friday once to start listening"
        stopSelf()
        false
    }

    private fun resumeListening() {
        main.removeCallbacks(autoResume)
        awake = false
        if (CallMonitor.state.value == CallState.IN_CALL) { pauseListening(STATUS_IN_CALL); return }
        if (!engine.canRun) { _status.value = "error: wake word model not downloaded"; return }
        acquireWakeLock()
        engine.start(onHit = ::onHit, onError = { msg ->
            _status.value = "error: $msg"
            // Mic may be busy for a moment (a call, another recorder): try again shortly.
            main.postDelayed({ if (_status.value.startsWith("error")) resumeListening() }, 5000)
        })
        _status.value = STATUS_LISTENING
    }

    private fun pauseListening(status: String) {
        engine.stop()
        releaseWakeLock()
        _status.value = status
    }

    private fun onHit(hit: WakeHit) {
        if (awake) return
        val settings = app.settings
        val voiceprint = app.voiceprint
        if (settings.voiceLock.value && voiceprint.isEnrolled) {
            val score = voiceprint.score(hit.voice)
            _lastScore.value = score
            if (score == null || score < settings.voiceThreshold.value) return
        }
        awake = true
        pauseListening(STATUS_AWAKE)
        vibrate()
        openWakeScreen()
        // If the voice screen never opens (notification blocked), go back to listening.
        main.postDelayed(autoResume, 20_000)
    }

    private fun openWakeScreen() {
        val intent = Intent(this, WakeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Full-screen notification: shows the voice screen over the lock screen / turns the screen on.
        val n = NotificationCompat.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Friday")
            .setContentText("Kekkuren… sollunga")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(20_000)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(WAKE_NOTIFICATION_ID, n) }
        // With "Display over other apps", open directly even while another app is in use.
        if (Settings.canDrawOverlays(this)) runCatching { startActivity(intent) }
    }

    private fun vibrate() {
        val v = getSystemService(Vibrator::class.java) ?: return
        runCatching { v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Friday:wakeword")
            .apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun listeningNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, FridayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_LISTENING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Friday is listening")
            .setContentText("Say \"Hey Friday\". Audio stays on this phone.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    private fun stopEverything() {
        main.removeCallbacksAndMessages(null)
        engine.release()
        releaseWakeLock()
        _status.value = STATUS_OFF
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        CallMonitor.stop(this)
        main.removeCallbacksAndMessages(null)
        engine.release()
        releaseWakeLock()
        _status.value = STATUS_OFF
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val STATUS_OFF = "off"
        const val STATUS_LOADING = "loading"
        const val STATUS_LISTENING = "listening"
        const val STATUS_AWAKE = "awake"
        const val STATUS_IN_CALL = "paused: phone call"

        private const val ACTION_STOP = "com.mylife.ai.wake.STOP"
        private const val ACTION_PAUSE = "com.mylife.ai.wake.PAUSE"
        private const val ACTION_RESUME = "com.mylife.ai.wake.RESUME"
        private const val ACTION_HOLD = "com.mylife.ai.wake.HOLD"
        private const val CHANNEL_LISTENING = "friday_listening"
        private const val CHANNEL_ALERT = "friday_wake"
        private const val NOTIFICATION_ID = 41
        const val WAKE_NOTIFICATION_ID = 42

        private val _status = MutableStateFlow(STATUS_OFF)
        val status: StateFlow<String> = _status.asStateFlow()

        private val _lastScore = MutableStateFlow<Float?>(null)
        /** Voice match of the last "Hey Friday", to help choose the strictness. */
        val lastScore: StateFlow<Float?> = _lastScore.asStateFlow()

        val isRunning: Boolean get() = _status.value != STATUS_OFF

        /** Call only while Friday is on screen (Android 14+ rule for microphone services). */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, FridayService::class.java))

        fun stop(context: Context) {
            if (isRunning) context.startService(Intent(context, FridayService::class.java).setAction(ACTION_STOP))
        }

        /** Frees the microphone, e.g. while the main screen's mic button is used. */
        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)
        fun hold(context: Context) = send(context, ACTION_HOLD)

        private fun send(context: Context, action: String) {
            if (isRunning) runCatching { context.startService(Intent(context, FridayService::class.java).setAction(action)) }
        }

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_LISTENING, "Hey Friday listening", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERT, "Friday voice screen", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }
}
