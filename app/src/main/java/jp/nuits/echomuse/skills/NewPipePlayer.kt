package jp.nuits.echomuse.skills

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Plays the sound of a YouTube video in NewPipe without opening its screen, through the media service it
 * offers to car displays. NewPipe accepts apps that hold notification access ([MediaAccessService]).
 */
class NewPipePlayer(private val context: Context) {
    enum class Outcome { PLAYING, FAILED, /** NewPipe is missing or did not let this app in. */ NO_ACCESS }

    private val main = Handler(Looper.getMainLooper())

    /** Blocking; call on an IO thread. */
    @Synchronized
    fun playSound(videoId: String): Outcome {
        val connected = CompletableFuture<MediaController?>()
        val browser = CompletableFuture<MediaBrowser>()
        main.post {
            try {
                lateinit var made: MediaBrowser
                made = MediaBrowser(context, ComponentName(PACKAGE, SERVICE), object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() { connected.complete(MediaController(context, made.sessionToken)) }
                    override fun onConnectionFailed() { connected.complete(null) }
                }, null)
                browser.complete(made)
                made.connect()
            } catch (e: RuntimeException) {
                Log.w(TAG, "newpipe: ${e.javaClass.simpleName}")
                connected.complete(null)
            }
        }
        try {
            val controller = try {
                connected.get(CONNECT_MS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                null
            } ?: return Outcome.NO_ACCESS
            return start(controller, videoId)
        } finally {
            // Once playing, NewPipe keeps itself running.
            main.post { browser.getNow(null)?.disconnect() }
        }
    }

    private fun start(controller: MediaController, videoId: String): Outcome {
        val before = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val sentAt = SystemClock.elapsedRealtime()
        controller.transportControls.playFromMediaId(YouTubeSearch.newPipeMediaId(videoId), Bundle())
        while (SystemClock.elapsedRealtime() - sentAt < START_MS) {
            Thread.sleep(250)
            val state = controller.playbackState ?: continue
            if (state.lastPositionUpdateTime < sentAt) continue
            val title = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            // What played before reports itself too, until the new one replaces it.
            val isNew = title != before || state.position < SystemClock.elapsedRealtime() - sentAt
            if (state.state == PlaybackState.STATE_PLAYING && isNew) {
                Log.i(TAG, "newpipe: sound after ${SystemClock.elapsedRealtime() - sentAt} ms")
                return Outcome.PLAYING
            }
            if (state.state == PlaybackState.STATE_ERROR) {
                Log.w(TAG, "newpipe: ${state.errorMessage}")
                return Outcome.FAILED
            }
        }
        Log.w(TAG, "newpipe: gave up, state=${controller.playbackState?.state}")
        return Outcome.FAILED
    }

    /** While a song is loaded, even paused, NewPipe opens a video without starting it. */
    fun close() {
        context.sendBroadcast(Intent("$PACKAGE.player.MainPlayer.CLOSE").setPackage(PACKAGE))
        Thread.sleep(700)
    }

    companion object {
        const val PACKAGE = "org.schabi.newpipe"
        private const val SERVICE = "org.schabi.newpipe.player.PlayerService"
        private const val TAG = "EchoMuseSkills"
        private const val CONNECT_MS = 8_000L
        private const val START_MS = 20_000L
    }
}
