package com.rea.agent.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VoiceListenState {
    data object Idle : VoiceListenState
    data class Listening(val partialText: String = "") : VoiceListenState
    data class Error(val message: String) : VoiceListenState
}

sealed interface VoiceSpeakState {
    data object Idle : VoiceSpeakState
    data class Speaking(val messageId: String) : VoiceSpeakState
}

interface VoiceEngine {
    val listenState: StateFlow<VoiceListenState>
    val speakState: StateFlow<VoiceSpeakState>
    fun isInlineRecognitionAvailable(): Boolean
    fun createRecognizerIntent(languageTag: String = Locale.getDefault().toLanguageTag()): Intent
    fun startListening(onFinalTranscript: (String) -> Unit)
    fun stopListening()
    fun clearListenError()
    fun speak(messageId: String, markdownText: String)
    fun stopSpeaking()
    fun release()
}

class AndroidVoiceController(
    private val context: Context,
) : VoiceEngine {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _listenState = MutableStateFlow<VoiceListenState>(VoiceListenState.Idle)
    override val listenState: StateFlow<VoiceListenState> = _listenState.asStateFlow()

    private val _speakState = MutableStateFlow<VoiceSpeakState>(VoiceSpeakState.Idle)
    override val speakState: StateFlow<VoiceSpeakState> = _speakState.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsInitialized = false
    private var pendingSpeak: Pair<String, String>? = null
    private var activeFinalUtteranceId: String? = null

    override fun isInlineRecognitionAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun createRecognizerIntent(languageTag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your prompt for REA")
        }

    override fun startListening(onFinalTranscript: (String) -> Unit) {
        mainHandler.post {
            if (!isInlineRecognitionAvailable()) {
                _listenState.value = VoiceListenState.Error(
                    "On-device voice service unavailable. Use system mic dialog instead.",
                )
                return@post
            }
            stopSpeaking()
            destroyRecognizerOnMain()

            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer
            _listenState.value = VoiceListenState.Listening("")

            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        destroyRecognizerOnMain()
                        _listenState.value = if (error == SpeechRecognizer.ERROR_CLIENT) {
                            VoiceListenState.Idle
                        } else {
                            VoiceListenState.Error(SpeechTranscriptMerger.friendlyErrorMessage(error))
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = matches?.firstOrNull().orEmpty().trim()
                        if (partial.isNotEmpty() && _listenState.value is VoiceListenState.Listening) {
                            _listenState.value = VoiceListenState.Listening(partial)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val finalText = matches?.firstOrNull().orEmpty().trim()
                        destroyRecognizerOnMain()
                        _listenState.value = VoiceListenState.Idle
                        if (finalText.isNotEmpty()) {
                            onFinalTranscript(finalText)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                },
            )

            recognizer.startListening(createRecognizerIntent())
        }
    }

    override fun stopListening() {
        mainHandler.post {
            speechRecognizer?.stopListening()
            destroyRecognizerOnMain()
            _listenState.value = VoiceListenState.Idle
        }
    }

    override fun clearListenError() {
        if (_listenState.value is VoiceListenState.Error) {
            _listenState.value = VoiceListenState.Idle
        }
    }

    override fun speak(messageId: String, markdownText: String) {
        val speakable = SpeechTextSanitizer.sanitizeForSpeech(markdownText)
        if (speakable.isEmpty()) return

        mainHandler.post {
            val engine = textToSpeech
            if (engine != null && ttsInitialized) {
                enqueueChunks(engine, messageId, speakable)
                return@post
            }
            pendingSpeak = messageId to speakable
            if (engine == null) {
                var initializedEngine: TextToSpeech? = null
                initializedEngine = TextToSpeech(appContext) { status ->
                    mainHandler.post {
                        if (status == TextToSpeech.SUCCESS) {
                            val activeEngine = initializedEngine
                            if (activeEngine != null) {
                                configureTtsListener(activeEngine)
                                activeEngine.language = Locale.getDefault()
                                ttsInitialized = true
                                val queued = pendingSpeak
                                pendingSpeak = null
                                if (queued != null) {
                                    enqueueChunks(activeEngine, queued.first, queued.second)
                                }
                            }
                        } else {
                            pendingSpeak = null
                            _speakState.value = VoiceSpeakState.Idle
                            initializedEngine?.shutdown()
                            if (textToSpeech === initializedEngine) {
                                textToSpeech = null
                            }
                        }
                    }
                }
                textToSpeech = initializedEngine
            }
        }
    }

    override fun stopSpeaking() {
        mainHandler.post {
            pendingSpeak = null
            activeFinalUtteranceId = null
            textToSpeech?.stop()
            _speakState.value = VoiceSpeakState.Idle
        }
    }

    override fun release() {
        mainHandler.post {
            destroyRecognizerOnMain()
            _listenState.value = VoiceListenState.Idle
            pendingSpeak = null
            activeFinalUtteranceId = null
            textToSpeech?.stop()
            textToSpeech?.shutdown()
            textToSpeech = null
            ttsInitialized = false
            _speakState.value = VoiceSpeakState.Idle
        }
    }

    private fun destroyRecognizerOnMain() {
        runCatching { speechRecognizer?.cancel() }
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    private fun configureTtsListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == activeFinalUtteranceId) {
                        _speakState.value = VoiceSpeakState.Idle
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == activeFinalUtteranceId) {
                        _speakState.value = VoiceSpeakState.Idle
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == activeFinalUtteranceId) {
                        _speakState.value = VoiceSpeakState.Idle
                    }
                }
            },
        )
    }

    private fun enqueueChunks(engine: TextToSpeech, messageId: String, cleanText: String) {
        val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceIn(500, 3_500)
        val chunks = SpeechTextSanitizer.chunkForTts(cleanText, maxChunkChars = maxLen)
        if (chunks.isEmpty()) {
            _speakState.value = VoiceSpeakState.Idle
            return
        }
        engine.stop()
        val finalId = "${messageId}_${UUID.randomUUID()}"
        activeFinalUtteranceId = finalId
        _speakState.value = VoiceSpeakState.Speaking(messageId)
        chunks.forEachIndexed { idx, chunk ->
            val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = if (idx == chunks.lastIndex) finalId else "${finalId}_$idx"
            engine.speak(chunk, queueMode, null, utteranceId)
        }
    }
}
