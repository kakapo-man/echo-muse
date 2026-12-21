package jp.nuits.echomuse.skills

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.util.Log

/** Music apps whose media session accepts a search. */
enum class MusicApp(val wire: String, val packageName: String) {
    AMAZON("amazon", "com.amazon.mp3"),
    APPLE("apple", "com.apple.android.music");

    companion object {
        fun fromWire(value: String): MusicApp? = entries.firstOrNull { it.wire == value }
    }
}

/**
 * Reads no notifications. Android lets an app control other apps' media sessions only when the user
 * has given it notification access, and that access is tied to a listener service like this one.
 * Grant: `adb shell cmd notification allow_listener jp.nuits.echomuse/.skills.MediaAccessService`
 */
class MediaAccessService : NotificationListenerService()

/** Starts a music app and plays the best match for a search. Blocking; call on an IO thread. */
class MusicAppPlayer(private val context: Context) {
    data class Playing(val title: String, val artist: String)

    /** Null when nothing started in time. Throws [SecurityException] without notification access. */
    @Synchronized
    fun play(app: MusicApp, query: String): Playing? {
        closeOthers(app) // this device cannot hold both apps comfortably
        val existing = session(app)?.playbackState?.state
        if (existing == null || existing == PlaybackState.STATE_NONE) launch(app)

        val started = System.nanoTime()
        var sentAt = 0L
        // The previous song can resume for a moment before the found one replaces it.
        var candidate = ""
        var since = 0L
        while (System.nanoTime() - started < PLAY_MS * MS) {
            Thread.sleep(300)
            val now = System.nanoTime()
            // Look the session up every time: a starting app replaces it, and a dead one ignores commands silently.
            val controller = session(app) ?: continue
            val state = controller.playbackState?.state
            val title = controller.metadata?.title().orEmpty()
            if (sentAt == 0L || (state in IDLE_STATES && now - sentAt >= RESEND_MS * MS)) {
                if (sentAt == 0L && existing == null && now - started < SETTLE_MS * MS) continue
                Log.i(TAG, "${app.wire}: search sent, state=$state")
                controller.transportControls.playFromSearch(query, Bundle())
                sentAt = now
                candidate = ""
            } else if (state != PlaybackState.STATE_PLAYING || title.isEmpty()) {
                candidate = ""
            } else if (title != candidate) {
                candidate = title
                since = now
            } else if (now - since >= STABLE_MS * MS) {
                return Playing(title, controller.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty())
            }
        }
        Log.w(TAG, "${app.wire}: gave up, state=${session(app)?.playbackState?.state}")
        return null
    }

    private fun launch(app: MusicApp) {
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: throw ActivityNotFoundException()
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Ends music apps other than [keep] that are in the background, to free memory. */
    fun closeOthers(keep: MusicApp?) {
        val manager = context.getSystemService(ActivityManager::class.java)
        val others = MusicApp.entries.filter { it != keep }
        // Android does not end an app that still holds its playback service.
        val stopped = try {
            others.mapNotNull(::session).onEach { it.transportControls.stop() }.isNotEmpty()
        } catch (_: SecurityException) {
            false
        }
        if (stopped) Thread.sleep(1_000)
        others.forEach { manager.killBackgroundProcesses(it.packageName) }
    }

    private fun session(app: MusicApp): MediaController? =
        context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessions(ComponentName(context, MediaAccessService::class.java))
            .firstOrNull { it.packageName == app.packageName }

    private fun MediaMetadata.title(): String? =
        getString(MediaMetadata.METADATA_KEY_TITLE) ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

    private companion object {
        const val TAG = "EchoMuseSkills"
        const val MS = 1_000_000L
        const val SETTLE_MS = 5_000L
        const val PLAY_MS = 50_000L
        const val RESEND_MS = 7_000L
        val IDLE_STATES = setOf(null, PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_PAUSED, PlaybackState.STATE_ERROR)
        const val STABLE_MS = 2_500L
    }
}
