package com.example.core

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

private const val HF_COMMIT = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
private const val HF_BASE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$HF_COMMIT/models"

enum class TinyAsrPack(
    val id: String,
    val languageCode: String,
    val fileName: String,
    val remoteGzName: String,
    val approxSizeBytes: Long,
    val labelBn: String,
    val labelEn: String,
    val descBn: String,
    val descEn: String,
) {
    BENGALI(
        id = "bn",
        languageCode = "bn",
        fileName = "bn.tzf",
        remoteGzName = "bn.tzf.gz",
        approxSizeBytes = 35_834_382L,
        labelBn = "বাংলা অফলাইন প্যাক",
        labelEn = "Bengali Offline Pack",
        descBn = "বাংলা ভয়েস টাইপিং (~৩৬ MB)",
        descEn = "Dedicated Bengali model (~36 MB)",
    ),
    ENGLISH(
        id = "en",
        languageCode = "en",
        fileName = "en-ru-uk.tzf",
        remoteGzName = "en-ru-uk.tzf.gz",
        approxSizeBytes = 33_400_935L,
        labelBn = "ইংরেজি অফলাইন প্যাক",
        labelEn = "English Offline Pack",
        descBn = "ইংরেজি ভয়েস টাইপিং (~৩৩ MB)",
        descEn = "English pack (~33 MB)",
    );

    val downloadUrl: String get() = "$HF_BASE_URL/$remoteGzName"

    companion object {
        fun forLocale(locale: SpeechLocale): TinyAsrPack {
            return if (locale.isBengali) BENGALI else ENGLISH
        }
    }
}

sealed class PackDownloadState {
    data object NotDownloaded : PackDownloadState()
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : PackDownloadState()
    data object Extracting : PackDownloadState()
    data class Ready(val sizeBytes: Long) : PackDownloadState()
    data class Error(val messageBn: String, val messageEn: String) : PackDownloadState()
}

/**
 * Singleton manager for downloading, decompressing (GZIP), verifying, and deleting
 * official Telegram TinyASR INT4 language packs + Silero VAD model into internal storage.
 */
object TinyAsrModelManager {
    private const val MODEL_DIR_NAME = "tinyasr/0.3.0"
    private const val VAD_FILE_NAME = "silero_vad.onnx"
    private const val VAD_REMOTE_GZ = "silero_vad.onnx.gz"
    private const val VAD_APPROX_BYTES = 1_936_861L
    private const val VAD_URL = "$HF_BASE_URL/$VAD_REMOTE_GZ"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<TinyAsrPack, Job>()

    private val _packStates = MutableStateFlow<Map<TinyAsrPack, PackDownloadState>>(
        TinyAsrPack.entries.associateWith { PackDownloadState.NotDownloaded },
    )
    val packStates: StateFlow<Map<TinyAsrPack, PackDownloadState>> = _packStates.asStateFlow()

    private val _vadReady = MutableStateFlow(false)
    val vadReady: StateFlow<Boolean> = _vadReady.asStateFlow()

    private const val MIN_VAD_BYTES = 1_000_000L
    private const val MIN_PACK_BYTES = 15_000_000L

    fun getModelDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, MODEL_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getVadFile(context: Context): File = File(getModelDir(context), VAD_FILE_NAME)

    fun getPackFile(context: Context, pack: TinyAsrPack): File = File(getModelDir(context), pack.fileName)

    fun refreshStatus(context: Context) {
        val appCtx = context.applicationContext
        val vadFile = getVadFile(appCtx)
        val isVadOk = vadFile.exists() && vadFile.length() > MIN_VAD_BYTES
        _vadReady.value = isVadOk

        _packStates.update { current ->
            val next = current.toMutableMap()
            TinyAsrPack.entries.forEach { pack ->
                if (activeJobs[pack]?.isActive == true) return@forEach
                val file = getPackFile(appCtx, pack)
                next[pack] = if (isVadOk && file.exists() && file.length() > MIN_PACK_BYTES) {
                    PackDownloadState.Ready(file.length())
                } else {
                    PackDownloadState.NotDownloaded
                }
            }
            next
        }
    }

    fun isPackReady(context: Context, pack: TinyAsrPack): Boolean {
        val vad = getVadFile(context)
        val model = getPackFile(context, pack)
        return vad.exists() && vad.length() > MIN_VAD_BYTES && model.exists() && model.length() > MIN_PACK_BYTES
    }

    fun downloadPack(context: Context, pack: TinyAsrPack) {
        val appCtx = context.applicationContext
        if (activeJobs[pack]?.isActive == true) return

        val job = scope.launch {
            val modelDir = getModelDir(appCtx)
            val vadFile = getVadFile(appCtx)
            val vadGzTmp = File(modelDir, "$VAD_REMOTE_GZ.tmp")
            val vadTmp = File(modelDir, "$VAD_FILE_NAME.tmp")

            val packFile = getPackFile(appCtx, pack)
            val packGzTmp = File(modelDir, "${pack.remoteGzName}.tmp")
            val packTmp = File(modelDir, "${pack.fileName}.tmp")

            try {
                val needVad = !(vadFile.exists() && vadFile.length() > MIN_VAD_BYTES)
                val totalExpected = pack.approxSizeBytes + if (needVad) VAD_APPROX_BYTES else 0L
                var downloadedBefore = 0L

                // 1. Download Silero VAD first if missing
                if (needVad) {
                    updateState(pack, PackDownloadState.Downloading(0f, 0L, totalExpected))
                    downloadFileWithProgress(
                        urlString = VAD_URL,
                        destFile = vadGzTmp,
                        onProgress = { bytes, _ ->
                            val combined = bytes
                            val prog = (combined.toFloat() / totalExpected.toFloat()).coerceIn(0f, 0.99f)
                            updateState(pack, PackDownloadState.Downloading(prog, combined, totalExpected))
                        },
                    )
                    updateState(pack, PackDownloadState.Extracting)
                    gunzipFile(vadGzTmp, vadTmp, minOutputBytes = MIN_VAD_BYTES)
                    if (vadFile.exists()) vadFile.delete()
                    if (!vadTmp.renameTo(vadFile)) {
                        vadTmp.copyTo(vadFile, overwrite = true)
                        vadTmp.delete()
                    }
                    vadGzTmp.delete()
                    _vadReady.value = true
                    downloadedBefore = VAD_APPROX_BYTES
                }

                // 2. Download the TinyASR language pack (.tzf.gz)
                updateState(pack, PackDownloadState.Downloading(
                    progress = (downloadedBefore.toFloat() / totalExpected.toFloat()).coerceIn(0f, 0.99f),
                    downloadedBytes = downloadedBefore,
                    totalBytes = totalExpected,
                ))
                downloadFileWithProgress(
                    urlString = pack.downloadUrl,
                    destFile = packGzTmp,
                    onProgress = { bytes, serverTotal ->
                        val effectiveTotal = if (serverTotal > 0L) serverTotal + downloadedBefore else totalExpected
                        val combined = downloadedBefore + bytes
                        val prog = (combined.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 0.99f)
                        updateState(pack, PackDownloadState.Downloading(prog, combined, effectiveTotal))
                    },
                )

                // 3. Decompress GZIP atomically
                updateState(pack, PackDownloadState.Extracting)
                gunzipFile(packGzTmp, packTmp, minOutputBytes = MIN_PACK_BYTES)
                if (packFile.exists()) packFile.delete()
                if (!packTmp.renameTo(packFile)) {
                    packTmp.copyTo(packFile, overwrite = true)
                    packTmp.delete()
                }
                packGzTmp.delete()

                updateState(pack, PackDownloadState.Ready(packFile.length()))
            } catch (_: CancellationException) {
                vadGzTmp.delete()
                vadTmp.delete()
                packGzTmp.delete()
                packTmp.delete()
                updateState(pack, PackDownloadState.NotDownloaded)
            } catch (e: Exception) {
                vadGzTmp.delete()
                vadTmp.delete()
                packGzTmp.delete()
                packTmp.delete()
                val detail = e.localizedMessage?.take(80) ?: "Network error"
                updateState(
                    pack,
                    PackDownloadState.Error(
                        messageBn = "ডাউনলোড ব্যর্থ হয়েছে: $detail",
                        messageEn = "Download failed: $detail",
                    ),
                )
            } finally {
                activeJobs.remove(pack)
            }
        }
        activeJobs[pack] = job
    }

    fun cancelDownload(pack: TinyAsrPack) {
        activeJobs[pack]?.cancel()
        activeJobs.remove(pack)
        updateState(pack, PackDownloadState.NotDownloaded)
    }

    fun deletePack(context: Context, pack: TinyAsrPack) {
        cancelDownload(pack)
        val file = getPackFile(context, pack)
        if (file.exists()) file.delete()
        refreshStatus(context)
    }

    private fun updateState(pack: TinyAsrPack, state: PackDownloadState) {
        _packStates.update { current ->
            current.toMutableMap().apply { put(pack, state) }
        }
    }

    private suspend fun downloadFileWithProgress(
        urlString: String,
        destFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        var currentUrl = urlString
        var redirects = 0
        var connection: HttpURLConnection

        while (true) {
            val url = URL(currentUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "KothaBubble-Android/1.0")
            }
            connection.connect()
            val code = connection.responseCode
            if (code in 300..399 && redirects < 8) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect location missing ($code)")
                }
                currentUrl = URL(url, location).toString()
                redirects++
            } else {
                break
            }
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val totalLength = connection.contentLengthLong
            BufferedInputStream(connection.inputStream, 32 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(destFile), 32 * 1024).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalRead = 0L
                    var lastReportMs = 0L
                    while (isActive) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        totalRead += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs > 120L) {
                            onProgress(totalRead, totalLength)
                            lastReportMs = now
                        }
                    }
                    if (!isActive) throw CancellationException("Download cancelled")
                    output.flush()
                    if (totalLength > 0L && totalRead != totalLength) {
                        throw IllegalStateException("Incomplete download ($totalRead / $totalLength bytes)")
                    }
                    onProgress(totalRead, totalLength)
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun gunzipFile(gzFile: File, outFile: File, minOutputBytes: Long) = withContext(Dispatchers.IO) {
        GZIPInputStream(BufferedInputStream(FileInputStream(gzFile), 32 * 1024)).use { gzipIn ->
            BufferedOutputStream(FileOutputStream(outFile), 32 * 1024).use { out ->
                val buffer = ByteArray(32 * 1024)
                while (isActive) {
                    val read = gzipIn.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                }
                if (!isActive) throw CancellationException("Extraction cancelled")
                out.flush()
            }
        }
        if (outFile.length() < minOutputBytes) {
            outFile.delete()
            throw IllegalStateException("Extracted model file is incomplete (${outFile.length()} bytes)")
        }
    }
}
