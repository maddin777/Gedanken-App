package de.martin.gedanken.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

class PhoneMicrophone : Microphone {

    /** Die Erlaubnis fragt MicStarter vorher ab. Fehlt sie doch, wirft Android oder das Öffnen scheitert. */
    @SuppressLint("MissingPermission")
    override fun open(): OpenMicrophone {
        val record = try {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(BUFFER_SECONDS * SAMPLE_RATE * 2)
                .build()
        } catch (e: UnsupportedOperationException) {
            throw IllegalStateException("Kein Mikrofon mit $SAMPLE_RATE Hz", e)
        }
        try {
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Aufnahme beginnt nicht" }
        } catch (e: IllegalStateException) {
            record.release()
            throw e
        }
        return object : OpenMicrophone {
            override fun read(into: ByteArray) = record.read(into, 0, into.size, AudioRecord.READ_NON_BLOCKING)
            override fun close() = record.release()
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        /** Reicht auch, wenn der Hauptthread einmal hängt. */
        private const val BUFFER_SECONDS = 5
    }
}
