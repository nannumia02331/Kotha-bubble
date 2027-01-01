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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Unified speech recognition manager combining:
 * 1) TinyASR (100% offline streaming Kotlin/JNI engine with downloadable bn/en model packs)
 * 2) Android native SpeechRecognizer (Online cloud + On-Device offline fallback)
 */
class VoiceRecognitionManager(
    private val context: Context,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var speechRecognizer: SpeechRecognizer? = null
    private val tinyAsrManager = TinyAsrRecognitionManager(context)

    private var activeSettings: BubbleSettings = BubbleSettings()
    private var activeModeUsed: RecognitionMode = RecognitionMode.AUTO
    private var usingTinyAsr = false
    private var triedFallback = false

    private val _state = MutableStateFlow<SpeechUiState>(SpeechUiState.Idle)
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    var onFinalTranscript: ((punctuated: String, raw: String, locale: SpeechLocale, modeUsed: RecognitionMode) -> Unit)? = null
    var onPartialTranscript: ((text: String) -> Unit)? = null
    var onErrorEvent: ((messageBn: String, messageEn: String) -> Unit)? = null

    init {
        TinyAsrModelManager.refreshStatus(context)

        tinyAsrManager.onPartialTranscript = { text ->
            if (usingTinyAsr) {
                mainHandler.post {
                    if (usingTinyAsr) onPartialTranscript?.invoke(text)
                }
            }
        }
        tinyAsrManager.onFinalTranscript = { punctuated, raw, locale ->
            if (usingTinyAsr) {
                mainHandler.post {
                    if (usingTinyAsr) {
                        onFinalTranscript?.invoke(punctuated, raw, locale, RecognitionMode.OFFLINE)
                    }
                }
            }
        }
        tinyAsrManager.onErrorEvent = { bn, en ->
            if (usingTinyAsr) {
                mainHandler.post {
                    if (usingTinyAsr) onErrorEvent?.invoke(bn, en)
                }
            }
        }

        scope.launch {
            tinyAsrManager.state.collect { tinyState ->
                if (usingTinyAsr) {
                    _state.value = tinyState
                }
            }
        }
    }

    fun isRecognitionAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context) || isOnDeviceAvailable() || isAnyTinyAsrReady()
    }

    fun isAnyTinyAsrReady(): Boolean {
        return TinyAsrPack.entries.any { TinyAsrModelManager.isPackReady(context, it) }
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
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    fun startListening(settings: BubbleSettings) {
        activeSettings = settings
        triedFallback = false
        TinyAsrModelManager.refreshStatus(context)

        val tinyPackReady = tinyAsrManager.isPackReady(settings.speechLocale)
        val onlineAvailable = isNetworkConnected()

        val shouldUseTinyAsr = when (settings.speechEngine) {
            SpeechEngine.TINY_ASR -> true
            SpeechEngine.ANDROID_NATIVE -> false
            SpeechEngine.AUTO_SMART -> when (settings.recognitionMode) {
                RecognitionMode.OFFLINE -> tinyPackReady
                RecognitionMode.AUTO -> !onlineAvailable && tinyPackReady
                RecognitionMode.ONLINE -> false
            }
        }

        if (shouldUseTinyAsr) {
            usingTinyAsr = true
            releaseRecognizerOnly()
            tinyAsrManager.startListening(settings)
            return
        }

        usingTinyAsr = false
        val resolvedMode = when (settings.recognitionMode) {
            RecognitionMode.OFFLINE -> RecognitionMode.OFFLINE
            RecognitionMode.ONLINE -> RecognitionMode.ONLINE
            RecognitionMode.AUTO -> if (onlineAvailable) RecognitionMode.ONLINE else RecognitionMode.OFFLINE
        }
        startNativeInternal(resolvedMode, settings)
    }

    private fun startNativeInternal(mode: RecognitionMode, settings: BubbleSettings) {
        mainHandler.post {
            releaseRecognizerOnly()
            activeModeUsed = mode
            _state.value = SpeechUiState.Starting

            if (!SpeechRecognizer.isRecognitionAvailable(context) && !isOnDeviceAvailable()) {
                if (tinyAsrManager.isPackReady(settings.speechLocale)) {
                    usingTinyAsr = true
                    tinyAsrManager.startListening(settings)
                    return@post
                }
                val bn = "ডিভাইসে স্পিচ রিকগনিশন সেবা পাওয়া যায়নি। সেটিংস → TinyASR থেকে অফলাইন প্যাক ডাউনলোড করুন।"
                val en = "Speech service unavailable. Download an offline TinyASR pack in Settings."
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
        if (mode == RecognitionMode.OFFLINE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isOnDeviceAvailable()) {
            try {
                return SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } catch (_: Exception) {
                // Fall back to standard SpeechRecognizer on ROMs where on-device creation fails
            }
        }
        return SpeechRecognizer.createSpeechRecognizer(context)
    }

    fun stopListening() {
        if (usingTinyAsr) {
            tinyAsrManager.stopListening()
            return
        }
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
        if (usingTinyAsr) {
            tinyAsrManager.cancel()
        }
        mainHandler.post {
            releaseRecognizerOnly()
            _state.value = SpeechUiState.Idle
        }
    }

    fun resetToIdle() {
        if (usingTinyAsr) {
            tinyAsrManager.resetToIdle()
        }
        _state.value = SpeechUiState.Idle
    }

    fun destroy() {
        onFinalTranscript = null
        onPartialTranscript = null
        onErrorEvent = null
        tinyAsrManager.destroy()
        mainHandler.post {
            releaseRecognizerOnly()
            _state.value = SpeechUiState.Idle
        }
        scope.cancel()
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
                // Auto fallback to TinyASR offline if network/native fails
                val canFallbackToTiny = settings.speechEngine == SpeechEngine.AUTO_SMART &&
                    !triedFallback &&
                    tinyAsrManager.isPackReady(settings.speechLocale) &&
                    (error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_SERVER)

                if (canFallbackToTiny) {
                    triedFallback = true
                    usingTinyAsr = true
                    releaseRecognizerOnly()
                    tinyAsrManager.startListening(settings)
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
            "ইন্টারনেট নেই। সেটিংস → TinyASR থেকে অফলাইন প্যাক ডাউনলোড করুন।" to "No internet. Download an offline TinyASR pack in Settings."
        SpeechRecognizer.ERROR_NO_MATCH ->
            "কথা বোঝা যায়নি, স্পষ্ট করে আবার বলুন।" to "Didn't catch that. Please try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            "স্পিচ ইঞ্জিন ব্যস্ত, এক মুহূর্ত পর চেষ্টা করুন।" to "Speech engine is busy. Try again shortly."
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            "সার্ভারের সাথে সংযোগ বিচ্ছিন্ন হয়েছে।" to "Speech server disconnected."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "সময় শেষ — কিছু বলা হয়নি।" to "Timed out — no speech heard."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "অফলাইন প্যাক পাওয়া যায়নি। TinyASR থেকে ডাউনলোড করুন।" to "Offline pack unavailable. Download via TinyASR in Settings."
        else ->
            "ত্রুটি কোড $error — আবার চেষ্টা করুন।" to "Error code $error — please try again."
    }
}
