package jp.nuits.echomuse.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** One spoken request, recorded until the speaker falls silent. Not thread safe. */
class VoiceNote(private val sampleRate: Int) {
    enum class Progress { LISTENING, DONE, NOTHING_HEARD }

    private val pcm = ByteArrayOutputStream()
    private var elapsedMs = 0L
    private var loudMs = 0L
    private var quietMs = 0L
    var heardSpeech = false
        private set

    fun feed(samples: ShortArray, count: Int): Progress {
        val bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0.0
        for (i in 0 until count) {
            bytes.putShort(samples[i])
            sum += samples[i].toDouble() * samples[i]
        }
        pcm.write(bytes.array())
        val ms = count * 1000L / sampleRate
        elapsedMs += ms
        // The tap on the button is a short click at the start.
        val loud = elapsedMs > TAP_MS && sqrt(sum / count.coerceAtLeast(1)) >= SPEECH_RMS
        loudMs = if (loud) loudMs + ms else 0L
        quietMs = if (loud) 0L else quietMs + ms
        if (loudMs >= SPEECH_MS) heardSpeech = true
        return when {
            elapsedMs >= MAX_MS -> if (heardSpeech) Progress.DONE else Progress.NOTHING_HEARD
            heardSpeech && quietMs >= END_SILENCE_MS -> Progress.DONE
            !heardSpeech && elapsedMs >= NO_SPEECH_MS -> Progress.NOTHING_HEARD
            else -> Progress.LISTENING
        }
    }

    /** 16-bit mono. */
    fun wav(): ByteArray {
        val data = pcm.toByteArray()
        return ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(data.size).put(data).array()
    }

    private companion object {
        const val SPEECH_RMS = 120.0 // as in SpeechActivity
        const val SPEECH_MS = 80L
        const val TAP_MS = 200L
        const val END_SILENCE_MS = 1_800L
        const val NO_SPEECH_MS = 7_000L
        const val MAX_MS = 30_000L // 1.4 MB; Muse takes at most 2 MiB
    }
}
