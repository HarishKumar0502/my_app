package com.mylife.ai.phone

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.mylife.ai.nlu.AppMatcher

/**
 * Every phone action goes through a fixed Android API here. There is no way to pass an arbitrary
 * intent action, URI, package or shell command in from the assistant.
 */
class PhoneActions(private val context: Context) {

    /**
     * How activities are started. The voice screen over the lock screen swaps this for one that asks
     * Android to unlock first (fingerprint/PIN), because other apps cannot open on top of the lock screen.
     */
    @Volatile var launcher: (Intent) -> Unit = ::defaultLaunch

    fun defaultLaunch(intent: Intent) = context.startActivity(intent)

    /**
     * "YouTube la Anirudh song podu". Tries the play-from-search action first (players that support it start
     * playing), then the app's own search, then the YouTube website.
     */
    fun playMedia(query: String, app: String): String {
        val pkg = when (app) {
            "youtube_music" -> "com.google.android.apps.youtube.music"
            "spotify" -> "com.spotify.music"
            else -> "com.google.android.youtube"
        }
        val pm = context.packageManager
        val candidates = listOf(
            Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(SearchManager.QUERY, query)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .setPackage(pkg),
            Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, query).setPackage(pkg),
            Intent(Intent.ACTION_VIEW, Uri.parse(
                if (app == "youtube_music") "https://music.youtube.com/search?q=" + Uri.encode(query)
                else "https://www.youtube.com/results?search_query=" + Uri.encode(query)
            )),
        )
        val intent = candidates.firstOrNull { it.resolveActivity(pm) != null } ?: candidates.last()
        val appName = when (app) { "youtube_music" -> "YouTube Music"; "spotify" -> "Spotify"; else -> "YouTube" }
        return start(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "$appName-la \"$query\" podren.")
    }

    fun setFlashlight(on: Boolean): String {
        val cm = context.getSystemService(CameraManager::class.java)
        return try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Indha phone-la flashlight illa."
            cm.setTorchMode(id, on)
            if (on) "Torch on pannitten." else "Torch off pannitten."
        } catch (e: CameraAccessException) {
            // Another app (camera) holds the flash: report it instead of claiming success.
            "Torch-a ippo use panna mudiyala. Camera vera app-la open-aa irukka?"
        } catch (e: IllegalArgumentException) {
            "Torch-a ippo use panna mudiyala."
        }
    }

    fun adjustVolume(direction: String): String {
        val am = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val before = am.getStreamVolume(stream)
        val adj = when (direction) {
            "up" -> AudioManager.ADJUST_RAISE
            "down" -> AudioManager.ADJUST_LOWER
            else -> AudioManager.ADJUST_MUTE
        }
        try {
            am.adjustStreamVolume(stream, adj, AudioManager.FLAG_SHOW_UI)
        } catch (e: SecurityException) {
            return "Do Not Disturb on-la irukkuradhala volume maatha mudiyala."
        }
        val after = am.getStreamVolume(stream)
        // Verify the level really changed before saying so.
        return when (direction) {
            "up" -> if (after > before) "Volume koottitten." else if (after >= am.getStreamMaxVolume(stream)) "Volume already full-aa irukku." else "Volume maaralai."
            "down" -> if (after < before) "Volume koraichitten." else if (after == 0) "Volume already zero." else "Volume maaralai."
            else -> if (am.isStreamMute(stream)) "Mute pannitten." else "Mute aagala."
        }
    }

    fun openApp(spokenName: String): String {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        val pkg = AppMatcher.best(spokenName, apps) ?: return "\"$spokenName\" app indha phone-la kidaikkala."
        val label = apps.first { it.first == pkg }.second
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return "Andha app-a open panna mudiyala."
        return start(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Opening $label.")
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
        // The Clock app sets the alarm and shows it; Friday cannot read it back, so it says it asked the Clock app.
        return start(intent, "Clock app-ku %02d:%02d alarm set panna sollitten. Screen-la check pannunga.".format(hour, minute))
    }

    suspend fun answerCall(): String = CallMonitor.answer(context)
    suspend fun rejectCall(): String = CallMonitor.decline(context)

    /** Opens the dialer with the number filled in. It never places the call itself. */
    fun openDialer(number: String): String =
        start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            "Dialer open pannitten. Call button neenga press pannunga.")

    private fun start(intent: Intent, success: String): String = try {
        launcher(intent)
        success
    } catch (e: ActivityNotFoundException) {
        "Indha phone-la adhukku app illa."
    } catch (e: SecurityException) {
        "Android permission illama panna mudiyala."
    }
}
