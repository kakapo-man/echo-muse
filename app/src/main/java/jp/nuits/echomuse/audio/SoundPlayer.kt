package jp.nuits.echomuse.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/** Plays one short sound file from memory; music gets quieter meanwhile. A new sound replaces the one playing. */
class SoundPlayer(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()
    private var player: MediaPlayer? = null

    @Volatile
    var isPlaying = false
        private set

    /** A player ready to [start], or null when Android cannot read the file. Blocks. */
    fun prepare(bytes: ByteArray): MediaPlayer? {
        val next = MediaPlayer()
        return try {
            next.setAudioAttributes(attributes)
            next.setDataSource(MemorySource(bytes))
            next.prepare()
            next
        } catch (_: Exception) {
            next.release()
            null
        }
    }

    @Synchronized
    fun start(next: MediaPlayer) {
        stop()
        player = next
        isPlaying = true
        next.setOnCompletionListener { finish(next) }
        next.setOnErrorListener { _, _, _ -> finish(next); true }
        audio.requestAudioFocus(focus)
        next.start()
        main.postDelayed({ finish(next) }, MAX_MS)
    }

    @Synchronized
    fun stop() {
        player?.let { finish(it) }
    }

    @Synchronized
    private fun finish(which: MediaPlayer) {
        if (player !== which) return
        player = null
        isPlaying = false
        which.release()
        audio.abandonAudioFocusRequest(focus)
    }

    private class MemorySource(private val bytes: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = bytes.size.toLong()
        override fun close() = Unit
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }
    }

    companion object {
        const val MAX_MS = 60_000L
    }
}
