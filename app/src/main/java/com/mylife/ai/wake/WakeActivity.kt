package com.mylife.ai.wake

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.mylife.ai.MyLifeApp
import com.mylife.ai.ui.ArcReactor
import com.mylife.ai.ui.FridayTheme
import com.mylife.ai.ui.Hud
import com.mylife.ai.ui.OrbState
import com.mylife.ai.voice.VoiceSession

/**
 * Opens over the lock screen after "Hey Friday", listens for the command, answers, and closes itself.
 * Things that need another app (YouTube, WhatsApp, dialer) first ask Android to unlock:
 * apps cannot be shown on top of the lock screen without the owner's fingerprint/PIN.
 */
class WakeActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var session: VoiceSession
    private val app get() = application as MyLifeApp
    private var launchedApp = false
    private var waitingForUnlock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        getSystemService(NotificationManager::class.java).cancel(FridayService.WAKE_NOTIFICATION_ID)
        FridayService.hold(this)

        val brain = app.brain
        brain.phone.launcher = ::launchFromLockScreen
        session = VoiceSession(this, brain, lifecycleScope)
        session.onTurnFinished = { heard, awaiting ->
            when {
                waitingForUnlock -> Unit // finish after the fingerprint/PIN prompt
                launchedApp -> finish()
                awaiting -> session.listen() // Friday asked yes/no: keep listening
                else -> main.postDelayed({ finish() }, if (heard) 1500 else 600)
            }
        }

        setContent {
            FridayTheme {
                val state by session.state.collectAsState()
                val level by session.level.collectAsState()
                val heard by session.heard.collectAsState()
                val reply by session.reply.collectAsState()
                Column(
                    Modifier.fillMaxSize().background(Hud.Background).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("F.R.I.D.A.Y", style = Hud.title)
                    Text(
                        when (state) {
                            OrbState.LISTENING -> "LISTENING"
                            OrbState.THINKING -> "PROCESSING"
                            OrbState.SPEAKING -> "RESPONDING"
                            OrbState.IDLE -> "STANDBY"
                        },
                        style = Hud.label,
                    )
                    Spacer(Modifier.height(24.dp))
                    ArcReactor(state, level, Modifier.size(260.dp).clickable { session.listen() })
                    Spacer(Modifier.height(24.dp))
                    if (heard.isNotBlank()) Text("“$heard”", color = Hud.Text, fontSize = 18.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    if (reply.isNotBlank()) Text(reply, color = Hud.Cyan, fontSize = 16.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(32.dp))
                    TextButton(onClick = { finish() }) { Text("CLOSE", style = Hud.label.copy(color = Hud.TextDim)) }
                }
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            // Give the wake-word recorder a moment to release the microphone.
            main.postDelayed({ session.listen() }, 250)
        } else {
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        getSystemService(NotificationManager::class.java).cancel(FridayService.WAKE_NOTIFICATION_ID)
        FridayService.hold(this)
        session.listen()
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Opens another app; when the phone is locked, Android asks for fingerprint/PIN first. */
    private fun launchFromLockScreen(intent: Intent) {
        launchedApp = true
        val km = getSystemService(KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            waitingForUnlock = true
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { runCatching { startActivity(intent) }; finish() }
                override fun onDismissCancelled() = finish()
                override fun onDismissError() = finish()
            })
        } else {
            startActivity(intent)
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        session.stop()
        session.destroy()
        val brain = app.brain
        brain.phone.launcher = { brain.phone.defaultLaunch(it) }
        // The lock-screen conversation is over: forget it (nothing of it is stored).
        brain.endSession()
        FridayService.resume(this)
        super.onDestroy()
    }
}
