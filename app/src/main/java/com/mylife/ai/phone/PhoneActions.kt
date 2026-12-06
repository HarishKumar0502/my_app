package com.mylife.ai.phone

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

/**
 * Every phone action goes through a fixed Android API here. There is no way to pass an arbitrary
 * intent action, URI, package or shell command in from the assistant.
 */
class PhoneActions(private val context: Context) {

    fun setFlashlight(on: Boolean): String {
        val cm = context.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Indha phone-la flashlight illa."
        cm.setTorchMode(id, on)
        return if (on) "Torch on pannitten." else "Torch off pannitten."
    }

    fun adjustVolume(direction: String): String {
        val am = context.getSystemService(AudioManager::class.java)
        val adj = when (direction) {
            "up" -> AudioManager.ADJUST_RAISE
            "down" -> AudioManager.ADJUST_LOWER
            else -> AudioManager.ADJUST_MUTE
        }
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, adj, AudioManager.FLAG_SHOW_UI)
        return when (direction) {
            "up" -> "Volume koottitten."
            "down" -> "Volume koraichitten."
            else -> "Mute pannitten."
        }
    }

    fun openApp(spokenName: String): String {
        val pm = context.packageManager
        val wanted = spokenName.lowercase().replace(" ", "")
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString().lowercase().replace(" ", "") }
            .sortedBy { (_, label) -> if (label == wanted) 0 else 1 }
            .firstOrNull { (_, label) -> label == wanted || label.contains(wanted) || (label.length >= 3 && wanted.contains(label)) }
            ?: return "\"$spokenName\" app kidaikkala."
        val intent = pm.getLaunchIntentForPackage(match.first) ?: return "Andha app-a open panna mudiyala."
        return start(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Opening $spokenName.")
    }

    fun openSettings(page: String): String {
        val intent = when (page) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "battery" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            "apps" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        return start(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "$page settings open pannitten.")
    }

    fun setAlarm(hour: Int, minute: Int, label: String): String {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return start(intent, "%02d:%02d-ku alarm vechitten.".format(hour, minute))
    }

    /** Opens the dialer with the number filled in. It never places the call itself. */
    fun openDialer(number: String): String =
        start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            "Dialer open pannitten. Call button neenga press pannunga.")

    private fun start(intent: Intent, success: String): String = try {
        context.startActivity(intent)
        success
    } catch (e: ActivityNotFoundException) {
        "Indha phone-la adhukku app illa."
    } catch (e: SecurityException) {
        "Android permission illama panna mudiyala."
    }
}
