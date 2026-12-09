package app.ezcall.android

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder

/**
 * Experimental direct-HAL backend for API 26–32. Not selected by the production
 * relay until validated on a real handset. Caller must hold authorized capture
 * and routing privileges, own an active cellular call and serialize operations.
 * Never fall back to microphone/speaker or alter the global audio mode.
 */
@SuppressLint("MissingPermission")
internal class LegacyTelephonyAudio private constructor(
    private val manager: AudioManager,
    private val input: AudioRecord,
    private val output: AudioTrack
) : AutoCloseable {
    private var closed = false

    private fun routed(): Boolean = !closed &&
        manager.mode == AudioManager.MODE_IN_CALL &&
        input.recordingState == AudioRecord.RECORDSTATE_RECORDING &&
        output.playState == AudioTrack.PLAYSTATE_PLAYING &&
        LegacyTelephonyRoute.safe(input.routedDevice?.type, output.routedDevice?.type,
            AudioDeviceInfo.TYPE_TELEPHONY)

    @Synchronized fun read(destination: ByteArray): Int {
        require(destination.isNotEmpty() && destination.size % 2 == 0)
        check(routed()) { "Modem route unavailable" }
        val count = input.read(destination, 0, destination.size, AudioRecord.READ_NON_BLOCKING)
        if (!routed()) {
            destination.fill(0)
            error("Modem route lost")
        }
        check(count >= 0) { "Capture failed" }
        return count
    }

    @Synchronized fun write(pcm: ByteArray): Int {
        require(pcm.isNotEmpty() && pcm.size % 2 == 0)
        check(routed()) { "Modem route unavailable" }
        val count = output.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
        check(count >= 0 && routed()) { "Modem route lost or playback failed" }
        return count
    }

    /** Transfer both validated streams to the existing relay lifecycle. */
    @Synchronized fun detach(): Pair<AudioRecord, AudioTrack> {
        check(routed()) { "Modem route lost before handoff" }
        closed = true
        return input to output
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        runCatching { output.pause() }
        runCatching { output.flush() }
        runCatching { output.release() }
        runCatching { input.stop() }
        runCatching { input.release() }
    }

    companion object {
        fun openCompatible(manager: AudioManager, sdk: Int): LegacyTelephonyAudio {
            for (rate in ExperimentalDirectPolicy.candidateRates(sdk)) {
                check(manager.mode == AudioManager.MODE_IN_CALL)
                try {
                    return open(manager, sdk, rate)
                } catch (denied: SecurityException) {
                    throw denied
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw interrupted
                } catch (_: IllegalArgumentException) {
                    // Unsupported format; try the next rate.
                } catch (_: IllegalStateException) {
                    // open() has released both streams before a retry.
                } catch (_: UnsupportedOperationException) {
                    // Vendor does not implement this format.
                }
            }
            error("No compatible modem sample rate")
        }

        /**
         * Opens only explicitly exposed modem endpoints; silence is the only
         * playback during the probe. No external audio is accepted until both
         * actual routes report TELEPHONY. This is not proof of audible uplink.
         */
        fun open(manager: AudioManager, sdk: Int, sampleRate: Int): LegacyTelephonyAudio {
            require(sdk in 26..32 && sampleRate in setOf(8000, 16000, 48000))
            check(manager.mode == AudioManager.MODE_IN_CALL)
            val rx = manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .singleOrNull { it.type == AudioDeviceInfo.TYPE_TELEPHONY }
                ?: error("No unique modem RX endpoint")
            val tx = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .singleOrNull { it.type == AudioDeviceInfo.TYPE_TELEPHONY }
                ?: error("No unique modem TX endpoint")
            val captureBytes = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT)
            val playbackBytes = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT)
            check(captureBytes > 0 && playbackBytes > 0)
            val captureFormat = AudioFormat.Builder().setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            val playbackFormat = AudioFormat.Builder().setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            var record: AudioRecord? = null
            var track: AudioTrack? = null
            try {
                val input = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_DOWNLINK)
                    .setAudioFormat(captureFormat).setBufferSizeInBytes(maxOf(captureBytes, sampleRate / 5)).build()
                record = input
                check(input.state == AudioRecord.STATE_INITIALIZED && input.setPreferredDevice(rx))
                val output = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(playbackFormat).setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(playbackBytes, sampleRate / 5)).build()
                track = output
                check(output.state == AudioTrack.STATE_INITIALIZED && output.setPreferredDevice(tx))
                check(input.sampleRate == sampleRate && output.sampleRate == sampleRate)
                input.startRecording()
                output.play()
                val silence = ByteArray(sampleRate / 50 * 2)
                check(output.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING) >= 0)
                val backend = LegacyTelephonyAudio(manager, input, output)
                repeat(10) {
                    if (backend.routed()) return backend
                    Thread.sleep(25)
                }
                error("Actual modem RX/TX routes not confirmed")
            } catch (failure: Throwable) {
                runCatching { track?.pause() }
                runCatching { track?.flush() }
                runCatching { track?.release() }
                runCatching { record?.stop() }
                runCatching { record?.release() }
                throw failure
            }
        }
    }
}

internal object LegacyTelephonyRoute {
    // A null/unknown route is deliberately not treated as modem audio.
    fun safe(inputType: Int?, outputType: Int?, telephonyType: Int): Boolean =
        inputType == telephonyType && outputType == telephonyType
}
