package com.androkall.recorder.recording

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import com.androkall.recorder.data.AudioSourceOption
import com.androkall.recorder.data.RecordingsRepository
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Reliable PCM recorder → WAV file.
 * Tries multiple sample rates / audio sources (critical on Xiaomi/HyperOS during calls).
 */
class PcmWavRecorder(private val context: Context) {
    private val recordingsRepository = RecordingsRepository(context)
    private var audioRecord: AudioRecord? = null
    private var outputFile: File? = null
    private var writerThread: Thread? = null
    private val running = AtomicBoolean(false)
    private val totalAudioBytes = AtomicLong(0L)
    private val peakAbsSample = AtomicInteger(0)
    private var activeSampleRate = 16_000
    private var activeSource = MediaRecorder.AudioSource.MIC

    val isRecording: Boolean
        get() = running.get()

    val currentFile: File?
        get() = outputFile

    fun capturedAudioBytes(): Long = totalAudioBytes.get()

    fun peakAbsSample(): Int = peakAbsSample.get()

    /** True when we captured more than near-silence (16-bit PCM). */
    fun hasMeaningfulAudio(minPeak: Int = 400): Boolean = peakAbsSample.get() >= minPeak

    fun start(
        phoneNumber: String?,
        preferredSource: AudioSourceOption = AudioSourceOption.MIC,
        preferBothSides: Boolean = true
    ): File {
        stop()

        val stampFile = recordingsRepository.createOutputFile(phoneNumber)
        val file = File(stampFile.parentFile, stampFile.nameWithoutExtension + ".wav")

        val sources = buildSourceOrder(preferredSource, preferBothSides)
        val sampleRates = intArrayOf(16_000, 8_000, 44_100, 48_000)
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT

        var lastError: Exception? = null
        var record: AudioRecord? = null
        var chosenRate = 16_000
        var chosenSource = MediaRecorder.AudioSource.MIC

        outer@ for (source in sources) {
            for (rate in sampleRates) {
                val minBuf = AudioRecord.getMinBufferSize(rate, channelConfig, audioFormat)
                if (minBuf <= 0) continue
                val bufferSize = (minBuf * 2).coerceAtLeast(minBuf)
                try {
                    val candidate = createAudioRecord(source, rate, channelConfig, audioFormat, bufferSize)
                    if (candidate.state != AudioRecord.STATE_INITIALIZED) {
                        candidate.release()
                        continue
                    }
                    record = candidate
                    chosenRate = rate
                    chosenSource = source
                    Log.i(TAG, "AudioRecord ready source=$source rate=$rate")
                    break@outer
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "AudioRecord source=$source rate=$rate failed: ${e.message}")
                }
            }
        }

        if (record == null) {
            throw lastError ?: IllegalStateException("AudioRecord could not initialize")
        }

        // Placeholder WAV header; sizes finalized on stop.
        FileOutputStream(file).use { out ->
            out.write(ByteArray(44))
        }

        audioRecord = record
        outputFile = file
        totalAudioBytes.set(0L)
        peakAbsSample.set(0)
        activeSampleRate = chosenRate
        activeSource = chosenSource
        running.set(true)

        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            running.set(false)
            record.release()
            audioRecord = null
            throw IllegalStateException("AudioRecord failed to enter RECORDING state")
        }

        val bufferSize = (AudioRecord.getMinBufferSize(chosenRate, channelConfig, audioFormat) * 2)
            .coerceAtLeast(2048)

        writerThread = thread(name = "pcm-wav-writer", isDaemon = true) {
            val buf = ByteArray(bufferSize)
            try {
                FileOutputStream(file, true).use { out ->
                    while (running.get()) {
                        val read = record.read(buf, 0, buf.size)
                        if (read > 0) {
                            out.write(buf, 0, read)
                            totalAudioBytes.addAndGet(read.toLong())
                            updatePeak(buf, read)
                        } else if (read < 0) {
                            Log.w(TAG, "AudioRecord.read error=$read")
                            break
                        }
                    }
                    out.flush()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Writer failed", e)
            }
        }

        Log.i(TAG, "PCM recording started source=$chosenSource rate=$chosenRate → ${file.absolutePath}")
        return file
    }

    /**
     * If the first seconds are near-silent, tear down and retry with a rotated source.
     * Returns the (possibly new) output file.
     */
    fun restartIfSilent(
        phoneNumber: String?,
        preferredSource: AudioSourceOption,
        preferBothSides: Boolean,
        minPeak: Int = 400
    ): File? {
        if (!isRecording) return null
        if (hasMeaningfulAudio(minPeak)) {
            Log.i(TAG, "Audio OK peak=${peakAbsSample.get()} — keep current capture")
            return outputFile
        }
        Log.w(TAG, "Near-silent capture peak=${peakAbsSample.get()} source=$activeSource — retrying")
        val number = phoneNumber
        val silent = stop()
        silent?.delete()
        // Rotate away from whatever produced silence (usually MIC blocked during call).
        val fallback = when (preferredSource) {
            AudioSourceOption.MIC, AudioSourceOption.BOTH_SIDES -> AudioSourceOption.VOICE_RECOGNITION
            AudioSourceOption.VOICE_RECOGNITION -> AudioSourceOption.CAMCORDER
            AudioSourceOption.CAMCORDER -> AudioSourceOption.VOICE_COMMUNICATION
            else -> AudioSourceOption.MIC
        }
        return try {
            start(number, fallback, preferBothSides)
        } catch (e: Exception) {
            Log.e(TAG, "Silent restart failed", e)
            null
        }
    }

    fun stop(): File? {
        if (!running.getAndSet(false) && audioRecord == null) {
            return outputFile?.takeIf { it.exists() && it.length() > 44L }
        }
        running.set(false)
        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord.stop: ${e.message}")
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        try {
            writerThread?.join(2500)
        } catch (_: Exception) {
        }
        writerThread = null

        val file = outputFile
        outputFile = null
        if (file == null || !file.exists()) return null

        val audioBytes = totalAudioBytes.get()
        return try {
            writeWavHeader(file, audioBytes, sampleRate = activeSampleRate, channels = 1, bitsPerSample = 16)
            val kept = file.takeIf { it.length() > 44L && audioBytes > 0L }
            Log.i(
                TAG,
                "PCM stop bytes=$audioBytes peak=${peakAbsSample.get()} source=$activeSource " +
                    "file=${kept?.absolutePath} size=${kept?.length()}"
            )
            kept
        } catch (e: Exception) {
            Log.e(TAG, "WAV header failed", e)
            null
        }
    }

    private fun createAudioRecord(
        source: Int,
        sampleRate: Int,
        channelConfig: Int,
        audioFormat: Int,
        bufferSize: Int
    ): AudioRecord {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(audioFormat)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelConfig)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .build()
        } else {
            @Suppress("DEPRECATION")
            AudioRecord(source, sampleRate, channelConfig, audioFormat, bufferSize)
        }
    }

    private fun buildSourceOrder(preferred: AudioSourceOption, preferBothSides: Boolean): List<Int> {
        val preferredInt = preferred.toMediaSource()
        // MIC / VOICE_RECOGNITION first — most reliable with speakerphone on Xiaomi.
        val reliable = mutableListOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.DEFAULT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            reliable += MediaRecorder.AudioSource.UNPROCESSED
        }
        // VOICE_CALL last — usually blocked on modern OEMs, but try when user wants both sides.
        if (preferBothSides || preferred == AudioSourceOption.VOICE_CALL || preferred == AudioSourceOption.BOTH_SIDES) {
            reliable += MediaRecorder.AudioSource.VOICE_CALL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    val downlink = MediaRecorder.AudioSource::class.java
                        .getField("VOICE_DOWNLINK").getInt(null)
                    val uplink = MediaRecorder.AudioSource::class.java
                        .getField("VOICE_UPLINK").getInt(null)
                    reliable += downlink
                    reliable += uplink
                } catch (_: Exception) {
                }
            }
        }
        return (listOf(preferredInt) + reliable).distinct()
    }

    private fun AudioSourceOption.toMediaSource(): Int = when (this) {
        AudioSourceOption.BOTH_SIDES -> MediaRecorder.AudioSource.MIC
        AudioSourceOption.VOICE_CALL -> MediaRecorder.AudioSource.VOICE_CALL
        AudioSourceOption.VOICE_COMMUNICATION -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
        AudioSourceOption.MIC -> MediaRecorder.AudioSource.MIC
        AudioSourceOption.VOICE_RECOGNITION -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        AudioSourceOption.CAMCORDER -> MediaRecorder.AudioSource.CAMCORDER
    }

    private fun updatePeak(buf: ByteArray, length: Int) {
        var peak = peakAbsSample.get()
        var i = 0
        while (i + 1 < length) {
            val sample = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xff)).toShort().toInt()
            val abs = if (sample < 0) -sample else sample
            if (abs > peak) peak = abs
            i += 2
        }
        // Atomic max
        while (true) {
            val cur = peakAbsSample.get()
            if (peak <= cur || peakAbsSample.compareAndSet(cur, peak)) break
        }
    }

    private fun writeWavHeader(
        file: File,
        audioBytes: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val raf = RandomAccessFile(file, "rw")
        raf.seek(0)
        raf.writeBytes("RIFF")
        writeIntLE(raf, (36 + audioBytes).toInt())
        raf.writeBytes("WAVE")
        raf.writeBytes("fmt ")
        writeIntLE(raf, 16)
        writeShortLE(raf, 1) // PCM
        writeShortLE(raf, channels.toShort())
        writeIntLE(raf, sampleRate)
        writeIntLE(raf, byteRate)
        writeShortLE(raf, (channels * bitsPerSample / 8).toShort())
        writeShortLE(raf, bitsPerSample.toShort())
        raf.writeBytes("data")
        writeIntLE(raf, audioBytes.toInt())
        raf.close()
    }

    private fun writeIntLE(raf: RandomAccessFile, value: Int) {
        raf.write(value and 0xff)
        raf.write(value shr 8 and 0xff)
        raf.write(value shr 16 and 0xff)
        raf.write(value shr 24 and 0xff)
    }

    private fun writeShortLE(raf: RandomAccessFile, value: Short) {
        val v = value.toInt()
        raf.write(v and 0xff)
        raf.write(v shr 8 and 0xff)
    }

    companion object {
        private const val TAG = "PcmWavRecorder"
    }
}
