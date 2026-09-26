package com.voiceflow.offline.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

enum class VoiceLanguage(val tag: String, val label: String) {
    BENGALI("bn-IN", "বাংলা"),
    HINDI("hi-IN", "हिन्दी"),
    ENGLISH("en-IN", "English"),
}

sealed interface SpeechState {
    data object Listening : SpeechState
    data object Stopped : SpeechState
    data class Error(val message: String) : SpeechState
}

class OfflineSpeechEngine(
    context: Context,
    private val onText: (String) -> Unit,
    private val onState: (SpeechState) -> Unit,
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var language = VoiceLanguage.BENGALI
    private var active = false

    fun start(selectedLanguage: VoiceLanguage) {
        language = selectedLanguage
        active = true
        startRecognition()
    }

    fun stop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        onState(SpeechState.Stopped)
    }

    private fun startRecognition() {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            onState(SpeechState.Error("No Android speech recognizer is available."))
            active = false
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).also { current ->
            current.setRecognitionListener(listener)
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.tag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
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

        override fun onPartialResults(partialResults: Bundle?) {
            // Final results are appended only once. Appending partial results here
            // would duplicate the same phrase as the recognizer refines it.
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}