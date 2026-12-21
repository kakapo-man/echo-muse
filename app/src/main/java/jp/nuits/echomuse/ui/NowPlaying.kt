package jp.nuits.echomuse.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import jp.nuits.echomuse.skills.MediaAccessService

data class NowPlaying(val title: String, val artist: String, val source: String, val playing: Boolean, val art: Bitmap?)

/**
 * Follows what any app on the device plays, including a phone connected by Bluetooth.
 * Needs the notification access described at [MediaAccessService]; without it nothing is reported.
 * Use from the main thread.
 */
class NowPlayingSource(private val context: Context, private val onChange: (NowPlaying?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, MediaAccessService::class.java)
    private var controllers = emptyList<MediaController>()
    private var shown: MediaController? = null
    private val refresh = Runnable { report() }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = later()
        override fun onMetadataChanged(metadata: MediaMetadata?) = later()
        override fun onSessionDestroyed() = later()
    }
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }

    fun start() {
        try {
            manager.addOnActiveSessionsChangedListener(sessions, listener, main)
            follow(manager.getActiveSessions(listener))
        } catch (_: SecurityException) {
            Log.i("EchoMuse", "now playing is off: no notification access")
        }
    }

    fun stop() {
        manager.removeOnActiveSessionsChangedListener(sessions)
        follow(emptyList())
        main.removeCallbacks(refresh)
    }

    fun togglePlay() {
        val target = shown ?: return
        if (target.playbackState.isPlaying()) target.transportControls.pause() else target.transportControls.play()
    }

    fun next() = shown?.transportControls?.skipToNext()

    fun previous() = shown?.transportControls?.skipToPrevious()

    private fun follow(next: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = next
        controllers.forEach { it.registerCallback(callback, main) }
        later()
    }

    /** A song change arrives as several events; draw once after them. */
    private fun later() {
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, 200)
    }

    private fun report() {
        val now = SystemClock.elapsedRealtime()
        val candidates = controllers.filter { !it.metadata.title().isNullOrBlank() }
        val playing = candidates.firstOrNull { it.playbackState.isPlaying() }
        val target = playing ?: candidates
            .filter { it.playbackState?.state == PlaybackState.STATE_PAUSED }
            .filter { now - (it.playbackState?.lastPositionUpdateTime ?: 0L) < PAUSED_MS }
            .maxByOrNull { it.playbackState?.lastPositionUpdateTime ?: 0L }
        shown = target
        // Nothing announces the end of the time a paused song stays visible.
        if (target != null && playing == null) main.postDelayed(refresh, PAUSED_MS / 4)
        val data = target?.metadata
        onChange(
            if (target == null || data == null) null else NowPlaying(
                title = data.title().orEmpty(),
                artist = data.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: data.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
                source = appName(target.packageName),
                playing = playing != null,
                art = ART_KEYS.firstNotNullOfOrNull(data::getBitmap),
            ),
        )
    }

    private fun appName(packageName: String): String = when (packageName) {
        "com.android.bluetooth" -> "Bluetooth"
        "org.schabi.newpipe" -> "NewPipe"
        "com.amazon.mp3" -> "Amazon Music"
        "com.apple.android.music" -> "Apple Music"
        else -> ""
    }

    private fun MediaMetadata?.title(): String? =
        this?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: this?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

    private fun PlaybackState?.isPlaying() =
        this?.state == PlaybackState.STATE_PLAYING || this?.state == PlaybackState.STATE_BUFFERING

    private companion object {
        /** How long a paused song stays on screen before the weather returns. */
        const val PAUSED_MS = 120_000L
        val ART_KEYS = listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON,
        )
    }
}
