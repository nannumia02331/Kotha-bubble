package com.example.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 100% offline streaming speech recognition engine backed by Telegram TinyASR (Kotlin/JNI).
 * Captures mono 16 kHz PCM16 audio via AudioRecord, normalizes to FloatArray [-1, 1],
 * feeds 200 ms chunks to TinyASR StreamingRecognizer, and emits live partial + final transcripts.
 */
class TinyAsrRecognitionManager(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRecordingFlag = AtomicBoolean(false)
    private var captureJob: Job? = null

    private val modelLock = Any()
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
        if (isRecordingFlag.get()) return
        val pack = TinyAsrPack.forLocale(settings.speechLocale)

        if (!TinyAsrModelManager.isPackReady(context, pack)) {
            val bn = "${pack.labelBn} ডাউনলোড করা নেই। সেটিংস → TinyASR থেকে ডাউনলোড করুন।"
            val en = "${pack.labelEn} is not downloaded yet. Open Settings → TinyASR to download."
            _state.value = SpeechUiState.Error(-1001, bn, en)
            onErrorEvent?.invoke(bn, en)
            return
        }

        _state.value = SpeechUiState.Starting
        isRecordingFlag.set(true)

        captureJob = scope.launch {
            var audioRecord: AudioRecord? = null
            var recognizer: StreamingRecognizer? = null
            val committedWords = mutableListOf<Word>()
            var lastPartialText = ""

            try {
                // 1. Load or reuse cached native TinyASR Model
                val model = getOrLoadModel(pack)

                // 2. Open AudioRecord at 16 kHz mono PCM16
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                val bufferSizeBytes = maxOf(minBuf * 2, CHUNK_SAMPLES * 2 * 4)
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes,
                )
                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioRecord could not initialize")
                }

                recognizer = model.makeStreamingRecognizer(language = pack.languageCode)
                audioRecord.startRecording()
                _state.value = SpeechUiState.Listening(rmsDb = 0f, partialText = "")

                val pcmShorts = ShortArray(CHUNK_SAMPLES)
                var hasSpoken = false
                var silentFramesAfterSpeech = 0
                val maxSilentChunks = 9 // ~1.8s pause auto-stop after speaking

                while (isActive && isRecordingFlag.get()) {
                    val read = audioRecord.read(pcmShorts, 0, pcmShorts.size)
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

                    val events = recognizer.push(floats)
                    val displayText = applyEvents(committedWords, events)
                    if (displayText.isNotBlank()) {
                        lastPartialText = displayText
                        onPartialTranscript?.invoke(displayText)
                    }
                    _state.value = SpeechUiState.Listening(
                        rmsDb = rmsDb,
                        partialText = lastPartialText,
                    )

                    val sawEou = events.any { it is RecognitionEvent.EndOfUtterance && it.probability >= 0.72 }
                    if (hasSpoken && (sawEou && silentFramesAfterSpeech >= 4 || silentFramesAfterSpeech >= maxSilentChunks)) {
                        isRecordingFlag.set(false)
                        break
                    }
                }

                // Finalize utterance
                _state.value = SpeechUiState.Processing
                runCatching { audioRecord.stop() }
                val finalEvents = recognizer.finish()
                val rawFinal = applyEvents(committedWords, finalEvents).trim()
                    .ifBlank { Word.render(committedWords).trim() }
                    .ifBlank { lastPartialText.trim() }

                if (rawFinal.isEmpty()) {
                    val bn = "কোনো কথা শোনা যায়নি, আবার চেষ্টা করুন।"
                    val en = "No speech detected. Please try again."
                    _state.value = SpeechUiState.Error(-1002, bn, en)
                    onErrorEvent?.invoke(bn, en)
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
                    onFinalTranscript?.invoke(formatted, rawFinal, settings.speechLocale)
                }
            } catch (_: CancellationException) {
                _state.value = SpeechUiState.Idle
            } catch (e: SecurityException) {
                val bn = "মাইক্রোফোন পারমিশন প্রয়োজন।"
                val en = "Microphone permission is required."
                _state.value = SpeechUiState.Error(-1003, bn, en)
                onErrorEvent?.invoke(bn, en)
            } catch (e: Throwable) {
                val detail = e.localizedMessage?.take(80) ?: "Engine error"
                val bn = "TinyASR ত্রুটি: $detail"
                val en = "TinyASR error: $detail"
                _state.value = SpeechUiState.Error(-1004, bn, en)
                onErrorEvent?.invoke(bn, en)
            } finally {
                isRecordingFlag.set(false)
                runCatching { recognizer?.close() }
                runCatching {
                    audioRecord?.stop()
                }
                runCatching { audioRecord?.release() }
            }
        }
    }

    private fun applyEvents(committed: MutableList<Word>, events: List<RecognitionEvent>): String {
        var openWords: List<Word> = emptyList()
        var tailWords: List<Word> = emptyList()

        for (event in events) {
            when (event) {
                is RecognitionEvent.Commit -> {
                    committed += event.words
                }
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

    private fun getOrLoadModel(pack: TinyAsrPack): Model = synchronized(modelLock) {
        if (cachedPack == pack && cachedModel != null) {
            return cachedModel!!
        }
        cachedModel?.close()
        cachedModel = null
        cachedPack = null

        val asrFile = TinyAsrModelManager.getPackFile(context, pack)
        val vadFile = TinyAsrModelManager.getVadFile(context)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)
        val model = Model(asrFile = asrFile, vadFile = vadFile, threads = threads)
        cachedPack = pack
        cachedModel = model
        return model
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
        cancel()
        synchronized(modelLock) {
            runCatching { cachedModel?.close() }
            cachedModel = null
            cachedPack = null
        }
        scope.cancel()
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 3_200 // 200 ms mono PCM16 chunks
    }
}
