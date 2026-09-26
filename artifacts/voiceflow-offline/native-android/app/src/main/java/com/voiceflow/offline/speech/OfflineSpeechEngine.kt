package com.voiceflow.offline.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.voiceflow.offline.whisper.WhisperEngineJava

enum class VoiceLanguage(val tag: String, val label: String) {
    BENGALI("bn-IN", "বাংলা"),
    HINDI("hi-IN", "हिन्दी"),
    ENGLISH("en-IN", "English"),

    ;

    companion object {
        fun fromTag(tag: String?): VoiceLanguage =
            entries.firstOrNull { it.tag == tag } ?: BENGALI
    }
}

sealed interface SpeechState {
    data object Loading : SpeechState
    data object Listening : SpeechState
    data object Processing : SpeechState
    data object Stopped : SpeechState
    data class Error(val message: String) : SpeechState
}

/**
 * Uses the bundled multilingual Whisper model first. Android's own recognizer
 * is only a fallback for devices that cannot initialize the TFLite runtime.
 */
class OfflineSpeechEngine(
    context: Context,
    private val onText: (String) -> Unit,
    private val onState: (SpeechState) -> Unit,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var language = VoiceLanguage.BENGALI
    private var active = false
    private var whisper: WhisperOfflineRecognizer? = null
    private var nativeFallback: NativeSpeechRecognizer? = null

    fun start(selectedLanguage: VoiceLanguage) {
        if (active) return
        language = selectedLanguage
        active = true
        onState(SpeechState.Loading)

        whisper = WhisperOfflineRecognizer(
            context = appContext,
            onText = { text -> onText(VoicePunctuationNormalizer.normalize(text, language)) },
            onState = onState,
            onUnavailable = {
                mainHandler.post {
                    if (active) startNativeFallback()
                }
            },
        ).also { it.start() }
    }

    fun stop() {
        active = false
        mainHandler.removeCallbacksAndMessages(null)
        whisper?.stop()
        nativeFallback?.stop()
        whisper = null
        nativeFallback = null
        onState(SpeechState.Stopped)
    }

    private fun startNativeFallback() {
        if (!active) return
        nativeFallback?.stop()
        nativeFallback = NativeSpeechRecognizer(
            context = appContext,
            language = language,
            onText = { text -> onText(VoicePunctuationNormalizer.normalize(text, language)) },
            onState = onState,
        ).also { it.start() }
    }
}

private class NativeSpeechRecognizer(
    context: Context,
    private val language: VoiceLanguage,
    private val onText: (String) -> Unit,
    private val onState: (SpeechState) -> Unit,
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false

    fun start() {
        active = true
        startRecognition()
    }

    fun stop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun startRecognition() {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            active = false
            onState(SpeechState.Error("No offline Android speech recognizer is available."))
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).also {
            it.setRecognitionListener(listener)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.tag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            recognizer?.startListening(intent)
            onState(SpeechState.Listening)
        } catch (_: SecurityException) {
            active = false
            onState(SpeechState.Error("Microphone permission is required."))
        } catch (error: Throwable) {
            scheduleRestart(error.message ?: "Speech recognizer could not start.")
        }
    }

    private fun scheduleRestart(message: String) {
        if (!active) return
        onState(SpeechState.Error(message))
        handler.postDelayed({ startRecognition() }, 350L)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            onState(SpeechState.Listening)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() {
            scheduleRestart("Listening…")
        }

        override fun onError(error: Int) {
            if (!active) return
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                active = false
                onState(SpeechState.Error("Microphone permission is required."))
            } else {
                scheduleRestart("Reconnecting microphone…")
            }
        }

        override fun onResults(results: Bundle?) {
            val transcript = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (transcript.isNotBlank()) onText(transcript)
            if (active) scheduleRestart("Listening…")
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

private class WhisperOfflineRecognizer(
    private val context: Context,
    private val onText: (String) -> Unit,
    private val onState: (SpeechState) -> Unit,
    private val onUnavailable: () -> Unit,
) {
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private var recorder: android.media.AudioRecord? = null
    private var engine: WhisperEngineJava? = null

    fun start() {
        running.set(true)
        executor.execute {
            try {
                val modelPath = copyAsset("whisper-tiny.tflite")
                val vocabPath = copyAsset("filters_vocab_multilingual.bin")
                onState(SpeechState.Loading)
                engine = WhisperEngineJava(context)
                if (engine?.initialize(modelPath, vocabPath, true) != true) {
                    throw IllegalStateException("Whisper model initialization failed.")
                }
                recordAndTranscribe()
            } catch (error: Throwable) {
                if (running.get()) {
                    onState(SpeechState.Error("Whisper unavailable: ${error.message ?: "initialization failed"}"))
                    onUnavailable()
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        try {
            recorder?.stop()
        } catch (_: IllegalStateException) {
            // The recorder may not have entered RECORDSTATE_RECORDING yet.
        }
        recorder?.release()
        recorder = null
        engine?.deinitialize()
        engine = null
        executor.shutdownNow()
    }

    private fun recordAndTranscribe() {
        val sampleRate = 16_000
        val chunkSamples = sampleRate * 10
        val minBuffer = android.media.AudioRecord.getMinBufferSize(
            sampleRate,
            android.media.AudioFormat.CHANNEL_IN_MONO,
            android.media.AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) throw IllegalStateException("Audio recorder is unavailable.")

        val audioRecord = android.media.AudioRecord(
            android.media.MediaRecorder.AudioSource.MIC,
            sampleRate,
            android.media.AudioFormat.CHANNEL_IN_MONO,
            android.media.AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, sampleRate),
        )
        recorder = audioRecord
        audioRecord.startRecording()
        onState(SpeechState.Listening)

        val readBuffer = ShortArray(2048)
        val chunk = FloatArray(chunkSamples)
        var chunkSize = 0
        while (running.get()) {
            val count = audioRecord.read(readBuffer, 0, readBuffer.size)
            if (count <= 0) continue
            for (index in 0 until count) {
                if (chunkSize == chunk.size) {
                    transcribe(chunk)
                    chunkSize = 0
                }
                chunk[chunkSize++] = readBuffer[index] / 32768f
            }
        }
        if (chunkSize > sampleRate / 2) transcribe(chunk.copyOf(chunkSize))
    }

    private fun transcribe(samples: FloatArray) {
        if (!running.get()) return
        onState(SpeechState.Processing)
        val result = engine?.transcribeBuffer(samples).orEmpty().trim()
        if (result.isNotBlank()) onText(result)
        if (running.get()) onState(SpeechState.Listening)
    }

    private fun copyAsset(name: String): String {
        val modelDir = java.io.File(context.filesDir, "models").apply { mkdirs() }
        val target = java.io.File(modelDir, name)
        if (!target.exists() || target.length() == 0L) {
            context.assets.open(name).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return target.absolutePath
    }
}