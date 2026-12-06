package com.mylife.ai.asr

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Records 16 kHz mono 16-bit PCM (what every candidate ASR model expects) and saves it as a WAV file.
 * Test recordings live only in the app's private storage and can be deleted from the test screen.
 */
class PcmRecorder {
    @Volatile private var stopRequested = false

    fun stop() { stopRequested = true }

    /** Records until [stop] or [maxMillis]; reports the level 0..1 while recording. Needs RECORD_AUDIO. */
    @SuppressLint("MissingPermission") // the test screen asks for the permission first
    suspend fun record(maxMillis: Long = 8000, onLevel: (Float) -> Unit = {}): ShortArray = withContext(Dispatchers.IO) {
        stopRequested = false
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE / 5 * 2)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); error("microphone could not be opened (busy?)") }
        val out = ArrayList<Short>(SAMPLE_RATE * 8)
        val buf = ShortArray(SAMPLE_RATE / 10)
        val limit = SAMPLE_RATE * maxMillis / 1000
        try {
            rec.startRecording()
            while (coroutineContext.isActive && !stopRequested && out.size < limit) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                var peak = 0
                for (i in 0 until n) { out.add(buf[i]); peak = maxOf(peak, kotlin.math.abs(buf[i].toInt())) }
                onLevel(peak / 32768f)
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        out.toShortArray()
    }

    companion object {
        const val SAMPLE_RATE = 16000

        fun saveWav(samples: ShortArray, file: File) {
            file.parentFile?.mkdirs()
            val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            samples.forEach { data.putShort(it) }
            RandomAccessFile(file, "rw").use { f ->
                f.setLength(0)
                val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                h.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVE".toByteArray())
                h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(SAMPLE_RATE)
                    .putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
                h.put("data".toByteArray()).putInt(samples.size * 2)
                f.write(h.array())
                f.write(data.array())
            }
        }

        fun loadWav(file: File): ShortArray {
            val bytes = file.readBytes()
            if (bytes.size <= 44) return ShortArray(0)
            val bb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
            return ShortArray((bytes.size - 44) / 2) { bb.short }
        }

        fun toFloat(samples: ShortArray) = FloatArray(samples.size) { samples[it] / 32768f }
    }
}
