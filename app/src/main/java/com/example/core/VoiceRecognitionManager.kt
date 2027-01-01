package com.example.core

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Native Android SpeechRecognizer wrapper supporting:
 * - Online cloud recognition
 * - Offline on-device recognition (API 31+ createOnDeviceSpeechRecognizer + EXTRA_PREFER_OFFLINE)
 * - Auto (Hybrid) mode switching based on connectivity and graceful fallback
 * - Real-time RMS audio level & partial results
 */
class VoiceRecognitionManager(
    private val context: Context,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var activeSettings: BubbleSettings = BubbleSettings()
    private var activeModeUsed: RecognitionMode = RecognitionMode.AUTO
    private var triedFallback = false

    private val _state = MutableStateFlow<SpeechUiState>(SpeechUiState.Idle)
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    var onFinalTranscript: ((punctuated: String, raw: String, locale: SpeechLocale, modeUsed: RecognitionMode) -> Unit)? = null
    var onPartialTranscript: ((text: String) -> Unit)? = null
    var onErrorEvent: ((messageBn: String, messageEn: String) -> Unit)? = null

    fun isRecognitionAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context) || isOnDeviceAvailable()
    }

    fun isOnDeviceAvailable(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun startListening(settings: BubbleSettings) {
        activeSettings = settings
        triedFallback = false
        val resolvedMode = when (settings.recognitionMode) {
            RecognitionMode.OFFLINE -> RecognitionMode.OFFLINE
            RecognitionMode.ONLINE -> RecognitionMode.ONLINE
            RecognitionMode.AUTO -> if (isNetworkConnected()) RecognitionMode.ONLINE else RecognitionMode.OFFLINE
        }
        startInternal(resolvedMode, settings)
    }

    private fun startInternal(mode: RecognitionMode, settings: BubbleSettings) {
        mainHandler.post {
            releaseRecognizerOnly()
            activeModeUsed = mode
            _state.value = SpeechUiState.Starting

            if (!isRecognitionAvailable()) {
                val bn = "ডিভাইসে স্পিচ রিকগনিশন সেবা পাওয়া যায়নি।"
                val en = "Speech recognition service is not available on this device."
                _state.value = SpeechUiState.Error(SpeechRecognizer.ERROR_CLIENT, bn, en)
                onErrorEvent?.invoke(bn, en)
                return@post
            }

            try {
                val recognizer = createRecognizerForMode(mode)
                speechRecognizer = recognizer
                recognizer.setRecognitionListener(createListener(settings))

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, settings.speechLocale.tag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, settings.speechLocale.tag)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, mode == RecognitionMode.OFFLINE)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                }
                recognizer.startListening(intent)
            } catch (e: SecurityException) {
                val bn = "মাইক্রোফোন পারমিশন দেওয়া হয়নি।"
                val en = "Microphone permission is required."
                _state.value = SpeechUiState.Error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, bn, en)
                onErrorEvent?.invoke(bn, en)
            } catch (e: Exception) {
                val bn = "ভয়েস ইঞ্জিন চালু করা যায়নি: ${e.localizedMessage ?: "অজানা ত্রুটি"}"
                val en = "Unable to start speech engine: ${e.localizedMessage ?: "Unknown error"}"
                _state.value = SpeechUiState.Error(SpeechRecognizer.ERROR_CLIENT, bn, en)
                onErrorEvent?.invoke(bn, en)
            }
        }
    }

    private fun createRecognizerForMode(mode: RecognitionMode): SpeechRecognizer {
        return if (mode == RecognitionMode.OFFLINE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isOnDeviceAvailable()) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
    }

    fun stopListening() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
                _state.value = SpeechUiState.Processing
            } catch (_: Exception) {
                _state.value = SpeechUiState.Idle
            }
        }
    }

    fun cancel() {
        mainHandler.post {
            releaseRecognizerOnly()
            _state.value = SpeechUiState.Idle
        }
    }

    fun resetToIdle() {
        _state.value = SpeechUiState.Idle
    }

    fun destroy() {
        mainHandler.post {
            releaseRecognizerOnly()
            _state.value = SpeechUiState.Idle
        }
    }

    private fun releaseRecognizerOnly() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    private fun createListener(settings: BubbleSettings): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = SpeechUiState.Listening(rmsDb = 0f, partialText = "")
            }

            override fun onBeginningOfSpeech() {
                if (_state.value !is SpeechUiState.Listening) {
                    _state.value = SpeechUiState.Listening(rmsDb = 2f, partialText = "")
                }
            }

            override fun onRmsChanged(rmsdB: Float) {
                val current = _state.value
                if (current is SpeechUiState.Listening) {
                    _state.value = current.copy(rmsDb = rmsdB.coerceIn(0f, 12f))
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _state.value = SpeechUiState.Processing
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val partial = matches?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) {
                    _state.value = SpeechUiState.Listening(
                        rmsDb = (_state.value as? SpeechUiState.Listening)?.rmsDb ?: 0f,
                        partialText = partial,
                    )
                    onPartialTranscript?.invoke(partial)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val raw = matches?.firstOrNull().orEmpty().trim()
                if (raw.isEmpty()) {
                    val bn = "কোনো কথা শোনা যায়নি, আবার চেষ্টা করুন।"
                    val en = "No speech detected. Please try again."
                    _state.value = SpeechUiState.Error(SpeechRecognizer.ERROR_NO_MATCH, bn, en)
                    onErrorEvent?.invoke(bn, en)
                    return
                }
                val formatted = AutoPunctuator.process(
                    rawText = raw,
                    preferredLocale = settings.speechLocale,
                    enableAutoPunctuation = settings.autoPunctuation,
                    enableVoiceCommands = settings.voicePunctuationCommands,
                )
                _state.value = SpeechUiState.Success(
                    text = formatted,
                    rawText = raw,
                    modeUsed = activeModeUsed,
                )
                onFinalTranscript?.invoke(formatted, raw, settings.speechLocale, activeModeUsed)
            }

            override fun onError(error: Int) {
                // Auto fallback from offline <-> online once in AUTO mode
                val shouldFallback = settings.recognitionMode == RecognitionMode.AUTO &&
                    !triedFallback &&
                    (error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_SERVER)

                if (shouldFallback) {
                    triedFallback = true
                    val fallbackMode = if (activeModeUsed == RecognitionMode.ONLINE) {
                        RecognitionMode.OFFLINE
                    } else {
                        RecognitionMode.ONLINE
                    }
                    startInternal(fallbackMode, settings)
                    return
                }

                val (bn, en) = mapError(error)
                _state.value = SpeechUiState.Error(error, bn, en)
                onErrorEvent?.invoke(bn, en)
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
    }

    private fun mapError(error: Int): Pair<String, String> = when (error) {
        SpeechRecognizer.ERROR_AUDIO ->
            "অডিও রেকর্ডিং ত্রুটি হয়েছে।" to "Audio recording error."
        SpeechRecognizer.ERROR_CLIENT ->
            "ভয়েস রিকগনিশন ক্লায়েন্ট ত্রুটি।" to "Speech recognition client error."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "মাইক্রোফোন পারমিশন প্রয়োজন।" to "Microphone permission is required."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "ইন্টারনেট সংযোগ নেই। অফলাইন মোড চেষ্টা করুন।" to "Network unavailable. Try Offline mode."
        SpeechRecognizer.ERROR_NO_MATCH ->
            "কথা বোঝা যায়নি, স্পষ্ট করে আবার বলুন।" to "Didn't catch that. Please try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            "স্পিচ ইঞ্জিন ব্যস্ত, এক মুহূর্ত পর চেষ্টা করুন।" to "Speech engine is busy. Try again shortly."
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            "সার্ভারের সাথে সংযোগ বিচ্ছিন্ন হয়েছে।" to "Speech server disconnected."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "সময় শেষ — কিছু বলা হয়নি।" to "Timed out — no speech heard."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "এই ভাষার অফলাইন প্যাক পাওয়া যায়নি। সেটিংস থেকে ডাউনলোড করুন।" to "Language pack unavailable offline. Download in Speech Settings."
        else ->
            "ত্রুটি কোড $error — আবার চেষ্টা করুন।" to "Error code $error — please try again."
    }
}
