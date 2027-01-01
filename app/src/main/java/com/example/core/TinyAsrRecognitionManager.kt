package com.example.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.service.PermissionHelper
import io.github.cayde6.tinyasr.Model
import io.github.cayde6.tinyasr.RecognitionEvent
import io.github.cayde6.tinyasr.StreamingRecognizer
import io.github.cayde6.tinyasr.Word
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 100% offline streaming speech recognition engine backed by Telegram TinyASR (Kotlin/JNI).
 * All UI/service callbacks are strictly dispatched on the Android main thread to prevent
 * CalledFromWrongThreadException / Looper crashes. Native Model access is guarded by a Mutex
 * so cancellation or destroy() cannot free native memory while inference is active.
 */
class TinyAsrRecognitionManager(
    private val context: Context,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRecordingFlag = AtomicBoolean(false)
    private val isDestroyed = AtomicBoolean(false)
    private val nativeMutex = Mutex()
    private var captureJob: Job? = null

    private var cachedPack: TinyAsrPack? = null
    private var cachedModel: Model? = null

    private val _state = MutableStateFlow<SpeechUiState>(SpeechUiState.Idle)
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    var onFinalTranscript: ((punctuated: String, raw: String, locale: SpeechLocale) -> Unit)? = null
    var onPartialTranscript: ((text: String) -> Unit)? = null
    var onErrorEvent: ((messageBn: String, messageEn: String) -> Unit)? = null

    fun isPackReady(locale: SpeechLocale): Boolean {
        return TinyAsrModelManager.isPackReady(context, TinyAsrPack.forLocale(locale))
    }

    @SuppressLint("MissingPermission")
    fun startListening(settings: BubbleSettings) {
        if (isDestroyed.get() || isRecordingFlag.get()) return

        if (!PermissionHelper.hasMicrophonePermission(context)) {
            val bn = "মাইক্রোফোন পারমিশন প্রয়োজন।"
            val en = "Microphone permission is required."
            _state.value = SpeechUiState.Error(-1003, bn, en)
            postMain { onErrorEvent?.invoke(bn, en) }
            return
        }

        val pack = TinyAsrPack.forLocale(settings.speechLocale)
        if (!TinyAsrModelManager.isPackReady(context, pack)) {
            val bn = "${pack.labelBn} ডাউনলোড করা নেই। সেটিংস → TinyASR থেকে ডাউনলোড করুন।"
            val en = "${pack.labelEn} is not downloaded yet. Open Settings → TinyASR to download."
            _state.value = SpeechUiState.Error(-1001, bn, en)
            postMain { onErrorEvent?.invoke(bn, en) }
            return
        }

        // Prevent starting while a previous job is still winding down
        val previousJob = captureJob
        _state.value = SpeechUiState.Starting
        isRecordingFlag.set(true)

        captureJob = scope.launch {
            previousJob?.join()
            var audioRecord: AudioRecord? = null
            var recognizer: StreamingRecognizer? = null
            val committedWords = mutableListOf<Word>()
            var lastPartialText = ""

            try {
                // 1. Validate AudioRecord initialization BEFORE allocating native model memory
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
                    throw IllegalStateException("AudioRecord 16kHz mono not supported on this device")
                }
                val bufferSizeBytes = maxOf(minBuf * 2, CHUNK_SAMPLES * 2 * 4)
                val record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes,
                )
                audioRecord = record
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioRecord failed to initialize")
                }

                // 2. Load or reuse cached native TinyASR Model safely under Mutex (threads = 1 is safest)
                recognizer = nativeMutex.withLock {
                    val model = getOrLoadModelLocked(pack)
                    model.makeStreamingRecognizer(language = pack.languageCode)
                }

                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("AudioRecord could not start recording")
                }

                _state.value = SpeechUiState.Listening(rmsDb = 0f, partialText = "")

                val pcmShorts = ShortArray(CHUNK_SAMPLES)
                var hasSpoken = false
                var silentFramesAfterSpeech = 0
                val maxSilentChunks = 9 // ~1.8s pause auto-stop after speaking
                var lastPartialSentMs = 0L

                while (isActive && isRecordingFlag.get()) {
                    val read = record.read(pcmShorts, 0, pcmShorts.size)
                    if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                        throw IllegalStateException("AudioRecord read error ($read)")
                    }
                    if (read <= 0) continue

                    val floats = FloatArray(read)
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val normalized = (pcmShorts[i] / 32768f).coerceIn(-1f, 1f)
                        floats[i] = normalized
                        sumSq += normalized * normalized
                    }
                    val rms = sqrt(sumSq / read.coerceAtLeast(1))
                    val rmsDb = ((20.0 * log10(rms.coerceAtLeast(0.0001))) + 60.0).toFloat().coerceIn(0f, 12f)
                    if (rms > 0.018) {
                        hasSpoken = true
                        silentFramesAfterSpeech = 0
                    } else if (hasSpoken) {
                        silentFramesAfterSpeech++
                    }

                    val activeRecognizer = recognizer ?: break
                    val events = nativeMutex.withLock {
                        activeRecognizer.push(floats)
                    }
                    val displayText = applyEvents(committedWords, events)
                    val now = System.currentTimeMillis()
                    if (displayText.isNotBlank() && displayText != lastPartialText) {
                        lastPartialText = displayText
                        if (now - lastPartialSentMs >= 80L) {
                            lastPartialSentMs = now
                            postMain { onPartialTranscript?.invoke(displayText) }
                        }
                    }
                    _state.value = SpeechUiState.Listening(
                        rmsDb = rmsDb,
                        partialText = lastPartialText,
                    )

                    val sawEou = events.any { it is RecognitionEvent.EndOfUtterance && it.probability >= 0.72 }
                    if (hasSpoken && ((sawEou && silentFramesAfterSpeech >= 4) || silentFramesAfterSpeech >= maxSilentChunks)) {
                        isRecordingFlag.set(false)
                        break
                    }
                }

                // Finalize utterance
                _state.value = SpeechUiState.Processing
                stopRecordSafely(audioRecord)

                val activeRecognizer = recognizer
                val finalEvents = if (activeRecognizer != null) {
                    nativeMutex.withLock { activeRecognizer.finish() }
                } else {
                    emptyList()
                }
                val rawFinal = applyEvents(committedWords, finalEvents).trim()
                    .ifBlank { Word.render(committedWords).trim() }
                    .ifBlank { lastPartialText.trim() }

                if (rawFinal.isEmpty()) {
                    val bn = "কোনো কথা শোনা যায়নি, আবার চেষ্টা করুন।"
                    val en = "No speech detected. Please try again."
                    _state.value = SpeechUiState.Error(-1002, bn, en)
                    postMain { onErrorEvent?.invoke(bn, en) }
                } else {
                    val formatted = AutoPunctuator.process(
                        rawText = rawFinal,
                        preferredLocale = settings.speechLocale,
                        enableAutoPunctuation = settings.autoPunctuation,
                        enableVoiceCommands = settings.voicePunctuationCommands,
                    )
                    _state.value = SpeechUiState.Success(
                        text = formatted,
                        rawText = rawFinal,
                        modeUsed = RecognitionMode.OFFLINE,
                    )
                    postMain { onFinalTranscript?.invoke(formatted, rawFinal, settings.speechLocale) }
                }
            } catch (_: CancellationException) {
                _state.value = SpeechUiState.Idle
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "TinyASR native library unsupported on this device ABI", e)
                val bn = "এই ফোনের প্রসেসরে TinyASR সাপোর্ট নেই। Android স্পিচ ইঞ্জিন ব্যবহার করুন।"
                val en = "TinyASR native library isn't supported on this CPU. Switch to Android SpeechRecognizer."
                _state.value = SpeechUiState.Error(-1005, bn, en)
                postMain { onErrorEvent?.invoke(bn, en) }
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "TinyASR out of memory", e)
                nativeMutex.withLock {
                    runCatching { cachedModel?.close() }
                    cachedModel = null
                    cachedPack = null
                }
                val bn = "মেমরি কম থাকার কারণে TinyASR বন্ধ হয়েছে। অন্য অ্যাপ বন্ধ করে আবার চেষ্টা করুন।"
                val en = "Not enough memory for TinyASR. Close background apps and retry."
                _state.value = SpeechUiState.Error(-1006, bn, en)
                postMain { onErrorEvent?.invoke(bn, en) }
            } catch (e: SecurityException) {
                Log.e(TAG, "Microphone permission denied", e)
                val bn = "মাইক্রোফোন পারমিশন প্রয়োজন।"
                val en = "Microphone permission is required."
                _state.value = SpeechUiState.Error(-1003, bn, en)
                postMain { onErrorEvent?.invoke(bn, en) }
            } catch (e: Throwable) {
                Log.e(TAG, "TinyASR runtime failure", e)
                val detail = e.localizedMessage?.take(80) ?: "Engine error"
                val bn = "অফলাইন ইঞ্জিন ত্রুটি: $detail"
                val en = "Offline engine error: $detail"
                _state.value = SpeechUiState.Error(-1004, bn, en)
                postMain { onErrorEvent?.invoke(bn, en) }
            } finally {
                isRecordingFlag.set(false)
                stopRecordSafely(audioRecord)
                runCatching { audioRecord?.release() }
                if (recognizer != null) {
                    runCatching { recognizer.close() }
                }
            }
        }
    }

    private fun stopRecordSafely(record: AudioRecord?) {
        if (record == null) return
        try {
            if (record.state == AudioRecord.STATE_INITIALIZED &&
                record.recordingState == AudioRecord.RECORDSTATE_RECORDING
            ) {
                record.stop()
            }
        } catch (_: Exception) {
        }
    }

    private fun applyEvents(committed: MutableList<Word>, events: List<RecognitionEvent>): String {
        var openWords: List<Word> = emptyList()
        var tailWords: List<Word> = emptyList()

        for (event in events) {
            when (event) {
                is RecognitionEvent.Commit -> committed += event.words
                is RecognitionEvent.Replace -> {
                    committed.clear()
                    committed += event.words
                }
                is RecognitionEvent.Partial -> {
                    openWords = event.open
                    tailWords = event.tail
                }
                is RecognitionEvent.EndOfUtterance,
                is RecognitionEvent.Unknown -> Unit
            }
        }

        val combined = buildList {
            addAll(committed)
            addAll(openWords)
            addAll(tailWords)
        }
        return Word.render(combined)
    }

    private fun getOrLoadModelLocked(pack: TinyAsrPack): Model {
        if (cachedPack == pack && cachedModel != null) {
            return cachedModel!!
        }
        runCatching { cachedModel?.close() }
        cachedModel = null
        cachedPack = null

        val asrFile = TinyAsrModelManager.getPackFile(context, pack)
        val vadFile = TinyAsrModelManager.getVadFile(context)
        val model = Model(asrFile = asrFile, vadFile = vadFile, threads = 1)
        cachedPack = pack
        cachedModel = model
        return model
    }

    private fun postMain(block: () -> Unit) {
        if (isDestroyed.get()) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post {
                if (!isDestroyed.get()) {
                    block()
                }
            }
        }
    }

    fun stopListening() {
        isRecordingFlag.set(false)
    }

    fun cancel() {
        isRecordingFlag.set(false)
        captureJob?.cancel()
        captureJob = null
        _state.value = SpeechUiState.Idle
    }

    fun resetToIdle() {
        _state.value = SpeechUiState.Idle
    }

    fun destroy() {
        if (!isDestroyed.compareAndSet(false, true)) return
        isRecordingFlag.set(false)
        onFinalTranscript = null
        onPartialTranscript = null
        onErrorEvent = null
        val jobToWait = captureJob
        captureJob = null
        scope.launch {
            runCatching { jobToWait?.cancel() }
            runCatching { jobToWait?.join() }
            nativeMutex.withLock {
                runCatching { cachedModel?.close() }
                cachedModel = null
                cachedPack = null
            }
            scope.cancel()
        }
    }

    companion object {
        private const val TAG = "TinyAsrManager"
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 3_200 // 200 ms mono PCM16 chunks
    }
}
