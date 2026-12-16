package com.androkall.recorder.recording

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Forces call audio onto the loudspeaker so the mic can capture the remote party.
 * Synchronizes with the main thread — previous race left speaker OFF on Xiaomi.
 */
class CallAudioRouteController(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var previousSpeakerphone: Boolean? = null
    private var previousMode: Int? = null
    private var previousVoiceVolume: Int? = null
    private val keepAlive = object : Runnable {
        override fun run() {
            try {
                @Suppress("DEPRECATION")
                if (!audioManager.isSpeakerphoneOn) {
                    audioManager.isSpeakerphoneOn = true
                    Log.i(TAG, "Re-asserted speakerphone ON")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Keep-alive speaker failed: ${e.message}")
            }
            mainHandler.postDelayed(this, KEEP_ALIVE_MS)
        }
    }

    fun enableSpeakerForBothSides() {
        val latch = CountDownLatch(1)
        runOnMain {
            try {
                previousMode = audioManager.mode
                previousSpeakerphone = audioManager.isSpeakerphoneOn
                try {
                    previousVoiceVolume = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
                    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
                    // Raise voice-call stream so remote party is audible on speaker for mic pickup.
                    if (max > 0) {
                        val target = (max * 0.85f).toInt().coerceAtLeast(1)
                        audioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, target, 0)
                    }
                } catch (_: Exception) {
                }

                // MODE_IN_COMMUNICATION plays nicer with AudioRecord on many OEMs (incl. HyperOS).
                try {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                } catch (_: Exception) {
                    try {
                        audioManager.mode = AudioManager.MODE_IN_CALL
                    } catch (_: Exception) {
                    }
                }
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
                Log.i(TAG, "Speakerphone ON mode=${audioManager.mode}")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to enable speakerphone: ${e.message}")
            } finally {
                latch.countDown()
            }
        }
        latch.await(600, TimeUnit.MILLISECONDS)

        // Second assert after telephony stack settles.
        runOnMain {
            try {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            } catch (_: Exception) {
            }
        }
        try {
            Thread.sleep(250)
        } catch (_: InterruptedException) {
        }

        mainHandler.post(keepAlive)
    }

    fun reassertSpeaker() {
        runOnMain {
            try {
                if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION &&
                    audioManager.mode != AudioManager.MODE_IN_CALL
                ) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            } catch (e: Exception) {
                Log.w(TAG, "reassertSpeaker: ${e.message}")
            }
        }
    }

    fun restore() {
        mainHandler.removeCallbacks(keepAlive)
        runOnMain {
            try {
                previousSpeakerphone?.let { wanted ->
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = wanted
                }
                previousVoiceVolume?.let { vol ->
                    runCatching {
                        audioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, vol, 0)
                    }
                }
                previousMode?.let { audioManager.mode = it }
                Log.i(TAG, "Audio route restored")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to restore audio route: ${e.message}")
            } finally {
                previousSpeakerphone = null
                previousMode = null
                previousVoiceVolume = null
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val TAG = "CallAudioRoute"
        private const val KEEP_ALIVE_MS = 1500L
    }
}
