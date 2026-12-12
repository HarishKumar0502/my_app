package com.mylife.ai.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

enum class CallState { IDLE, RINGING, IN_CALL }

/**
 * Incoming-call support within what Android allows a normal app:
 * - knows when the phone rings / a call is active (READ_PHONE_STATE),
 * - answers or declines the ringing call when asked by voice (ANSWER_PHONE_CALLS, Android 8+ / 9+).
 *
 * What Android does NOT allow (so Friday does not try): hearing or speaking into the cellular call audio,
 * reading the caller's number without call-log access, or answering calls by itself.
 */
object CallMonitor {
    private val _state = MutableStateFlow(CallState.IDLE)
    val state: StateFlow<CallState> = _state.asStateFlow()

    private var callback: Any? = null

    fun canWatch(context: Context) = granted(context, Manifest.permission.READ_PHONE_STATE)
    fun canAnswer(context: Context) = granted(context, Manifest.permission.ANSWER_PHONE_CALLS)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Starts watching the call state ([state]). Safe to call again; does nothing without the permission. */
    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (callback != null || !canWatch(context)) return
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        val update = { raw: Int ->
            val s = when (raw) {
                TelephonyManager.CALL_STATE_RINGING -> CallState.RINGING
                TelephonyManager.CALL_STATE_OFFHOOK -> CallState.IN_CALL
                else -> CallState.IDLE
            }
            _state.value = s
        }
        try {
            callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                registerModern(context, tm, update)
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) { update(state) }
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                l
            }
        } catch (e: SecurityException) {
            callback = null
        }
    }

    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerModern(context: Context, tm: TelephonyManager, update: (Int) -> Unit): Any {
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) = update(state)
        }
        tm.registerTelephonyCallback(context.mainExecutor, cb)
        return cb
    }

    /**
     * Makes sure the call state is known right now (the wake service may be off). Android reports the current state
     * as soon as the callback is registered, so wait a moment for it.
     */
    private suspend fun watchNow(context: Context): Boolean {
        if (callback == null) {
            start(context)
            if (callback == null) return false
            withTimeoutOrNull(700) { state.first { it != CallState.IDLE } }
        }
        return true
    }

    fun stop(context: Context) {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        val cb = callback ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && cb is TelephonyCallback) {
            tm.unregisterTelephonyCallback(cb)
        } else if (cb is PhoneStateListener) {
            @Suppress("DEPRECATION")
            tm.listen(cb, PhoneStateListener.LISTEN_NONE)
        }
        callback = null
        _state.value = CallState.IDLE
    }

    /** Answers the ringing call and reports only what really happened. */
    @SuppressLint("MissingPermission")
    suspend fun answer(context: Context): String {
        if (!canAnswer(context)) return "Call answer panna SETUP-la \"Calls\" permission kudunga."
        if (!watchNow(context)) return "Call answer panna SETUP-la \"Calls\" permission kudunga."
        if (_state.value != CallState.RINGING) return "Ippo call edhuvum varala."
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return "Indha phone-la call answer panna mudiyala."
        try {
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
        } catch (e: SecurityException) {
            return "Android call answer panna anumathikkala."
        }
        val ok = withTimeoutOrNull(3000) { state.first { it == CallState.IN_CALL } } != null
        return if (ok) "Call answer pannitten." else "Call answer aagala."
    }

    /** Declines the ringing call (Android 9+). */
    @SuppressLint("MissingPermission")
    suspend fun decline(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return "Indha Android version-la call cut panna mudiyadhu."
        if (!canAnswer(context) || !watchNow(context)) return "Call cut panna SETUP-la \"Calls\" permission kudunga."
        if (_state.value == CallState.IDLE) return "Ippo call edhuvum illa."
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return "Indha phone-la call cut panna mudiyala."
        val accepted = try {
            @Suppress("DEPRECATION")
            telecom.endCall()
        } catch (e: SecurityException) {
            return "Android call cut panna anumathikkala."
        }
        if (!accepted) return "Call cut aagala."
        val ok = withTimeoutOrNull(3000) { state.first { it == CallState.IDLE } } != null
        return if (ok) "Call cut pannitten." else "Call cut aagala."
    }
}
