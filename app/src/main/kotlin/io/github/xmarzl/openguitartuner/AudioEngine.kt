package io.github.xmarzl.openguitartuner

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

/** Records from the microphone and reports the detected pitch on the main thread. */
class AudioEngine(
    lowRange: Boolean,
    /** Set to listen for whole strums instead of single notes: the strings' target pitches. */
    private val strumTargets: FloatArray? = null,
    private val onStrumStart: () -> Unit = {},
    private val onStrum: (List<Float?>) -> Unit = {},
    private val onPitch: (Float?) -> Unit = {},
) {

    // Bass notes have long periods: they need a longer window and a lower filter cut-off.
    private val window = if (lowRange) 8192 else 4096
    private val minFrequency = if (lowRange) 27f else 55f
    private val highPass = if (lowRange) 0.99716f else 0.9943f // one-pole, ≈ 20 / 40 Hz at 44.1 kHz


    @Volatile
    private var running = false
    private var worker: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Returns false if the microphone could not be opened. Requires RECORD_AUDIO. */
    fun start(): Boolean {
        if (running) return true
        val record = openRecord() ?: return false
        running = true
        worker = thread(name = "tuner-audio") { loop(record) }
        return true
    }

    fun stop() {
        running = false
        worker?.join(500)
        worker = null
        mainHandler.removeCallbacksAndMessages(null)
    }

    @SuppressLint("MissingPermission")
    private fun openRecord(): AudioRecord? {
        val minSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minSize <= 0) return null
        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val record = try {
                AudioRecord(
                    source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minSize, window * 4)
                )
            } catch (e: IllegalArgumentException) {
                continue
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        return null
    }

    private fun loop(record: AudioRecord) {
        val strumAnalyzer = strumTargets?.let { StrumAnalyzer(SAMPLE_RATE, it) }
        val strumCapture = StrumCapture(StrumAnalyzer.LENGTH)
        val hop = FloatArray(HOP)
        val detector = PitchDetector(SAMPLE_RATE, window, minFrequency)
        val chunk = ShortArray(HOP)
        val samples = FloatArray(window)
        val recent = FloatArray(3)
        var recentCount = 0
        var missed = 0
        var previousIn = 0f
        var previousOut = 0f
        try {
            record.startRecording()
            while (running) {
                var read = 0
                while (read < HOP && running) {
                    val n = record.read(chunk, read, HOP - read)
                    if (n <= 0) return
                    read += n
                }
                if (!running) break
                System.arraycopy(samples, HOP, samples, 0, window - HOP)
                // The high-pass removes DC offset and handling rumble, which would otherwise
                // drown the quiet thin strings.
                for (i in 0 until HOP) {
                    val x = chunk[i] / 32768f
                    previousOut = highPass * (previousOut + x - previousIn)
                    previousIn = x
                    samples[window - HOP + i] = previousOut
                }

                if (strumAnalyzer != null) {
                    samples.copyInto(hop, 0, window - HOP, window)
                    val wasCapturing = strumCapture.isCapturing
                    val chord = strumCapture.feed(hop)
                    if (strumCapture.isCapturing && !wasCapturing) {
                        mainHandler.post { if (running) onStrumStart() }
                    }
                    if (chord != null) {
                        val cents = strumAnalyzer.analyze(chord)
                        mainHandler.post { if (running) onStrum(cents) }
                    }
                    continue
                }

                val pitch = detector.detect(samples)
                val result: Float?
                if (pitch == null) {
                    // Keep the last reading on screen through short dropouts while a note decays.
                    missed++
                    if (missed < HOLD_FRAMES) continue
                    recentCount = 0
                    result = null
                } else {
                    missed = 0
                    // Median of the last three readings suppresses single outliers.
                    recent[recentCount % 3] = pitch
                    recentCount++
                    result = if (recentCount < 3) pitch else median(recent[0], recent[1], recent[2])
                }
                mainHandler.post { if (running) onPitch(result) }
            }
        } finally {
            try {
                record.stop()
            } catch (e: IllegalStateException) {
                // never started
            }
            record.release()
        }
    }

    private fun median(a: Float, b: Float, c: Float) = maxOf(minOf(a, b), minOf(maxOf(a, b), c))

    private companion object {
        const val SAMPLE_RATE = 44100
        const val HOP = 2048
        const val HOLD_FRAMES = 20 // ≈ 0.9 s
    }
}
