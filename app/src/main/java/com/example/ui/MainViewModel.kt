package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppLanguage
import com.example.core.AutoPunctuator
import com.example.core.BubbleIconStyle
import com.example.core.BubblePreferencesRepository
import com.example.core.BubbleSettings
import com.example.core.BubbleThemeColor
import com.example.core.CustomIconStorage
import com.example.core.DictationEntry
import com.example.core.PackDownloadState
import com.example.core.RecognitionMode
import com.example.core.RuntimeStatus
import com.example.core.SpeechEngine
import com.example.core.SpeechLocale
import com.example.core.SpeechUiState
import com.example.core.TextDeliveryMode
import com.example.core.ThemePreference
import com.example.core.TinyAsrModelManager
import com.example.core.TinyAsrPack
import com.example.core.VoiceRecognitionManager
import com.example.service.FloatingVoiceService
import com.example.service.PermissionHelper
import com.example.service.VoiceAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionSnapshot(
    val micGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val notificationGranted: Boolean = true,
    val onDeviceAvailable: Boolean = false,
    val recognitionAvailable: Boolean = true,
    val networkConnected: Boolean = false,
    val imeEnabled: Boolean = false,
    val imeSelected: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = BubblePreferencesRepository(appContext)
    private val speechManager = VoiceRecognitionManager(appContext)

    val settings: StateFlow<BubbleSettings> = prefsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, BubbleSettings())

    val history: StateFlow<List<DictationEntry>> = prefsRepo.historyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isBubbleRunning: StateFlow<Boolean> = FloatingVoiceService.isRunning
    val overlayRuntimeStatus: StateFlow<RuntimeStatus> = FloatingVoiceService.runtimeStatus
    val accessibilityConnected: StateFlow<Boolean> = VoiceAccessibilityService.isConnected
    val speechState: StateFlow<SpeechUiState> = speechManager.state
    val tinyAsrPackStates: StateFlow<Map<TinyAsrPack, PackDownloadState>> = TinyAsrModelManager.packStates
    val tinyAsrVadReady: StateFlow<Boolean> = TinyAsrModelManager.vadReady

    private val _permissions = MutableStateFlow(readPermissionSnapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _testPadText = MutableStateFlow("")
    val testPadText: StateFlow<String> = _testPadText.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
        speechManager.onFinalTranscript = { punctuated, _, locale, modeUsed ->
            val current = _testPadText.value
            val separator = when {
                current.isEmpty() -> ""
                current.endsWith("\n") || current.endsWith(" ") -> ""
                else -> " "
            }
            _testPadText.value = current + separator + punctuated
            viewModelScope.launch {
                prefsRepo.addHistoryEntry(
                    text = punctuated,
                    locale = locale,
                    modeUsed = modeUsed,
                    autoPunctuated = settings.value.autoPunctuation,
                )
            }
            speechManager.resetToIdle()
        }
        speechManager.onErrorEvent = { bn, en ->
            val msg = if (settings.value.uiLanguage == AppLanguage.BENGALI) bn else en
            _snackbarMessage.value = msg
        }
    }

    fun refreshPermissions() {
        _permissions.value = readPermissionSnapshot()
    }

    private fun readPermissionSnapshot(): PermissionSnapshot {
        return PermissionSnapshot(
            micGranted = PermissionHelper.hasMicrophonePermission(appContext),
            overlayGranted = PermissionHelper.hasOverlayPermission(appContext),
            accessibilityEnabled = PermissionHelper.isAccessibilityServiceEnabled(appContext),
            notificationGranted = PermissionHelper.hasNotificationPermission(appContext),
            onDeviceAvailable = speechManager.isOnDeviceAvailable(),
            recognitionAvailable = speechManager.isRecognitionAvailable(),
            networkConnected = speechManager.isNetworkConnected(),
            imeEnabled = PermissionHelper.isImeEnabled(appContext),
            imeSelected = PermissionHelper.isImeSelected(appContext),
        )
    }

    fun setTestPadText(text: String) {
        _testPadText.value = text
    }

    fun clearTestPad() {
        _testPadText.value = ""
    }

    fun repunctuateTestPad() {
        val current = _testPadText.value
        if (current.isBlank()) return
        val s = settings.value
        _testPadText.value = AutoPunctuator.process(
            rawText = current,
            preferredLocale = s.speechLocale,
            enableAutoPunctuation = true,
            enableVoiceCommands = s.voicePunctuationCommands,
        )
    }

    fun toggleInAppListening() {
        val currentState = speechManager.state.value
        if (currentState is SpeechUiState.Listening || currentState is SpeechUiState.Starting) {
            speechManager.stopListening()
        } else {
            refreshPermissions()
            speechManager.startListening(settings.value)
        }
    }

    fun cancelInAppListening() {
        speechManager.cancel()
    }

    fun copyToClipboard(text: String, toastMessage: String) {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Kotha Bubble", text))
        _snackbarMessage.value = toastMessage
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun startFloatingBubble() {
        FloatingVoiceService.start(appContext)
    }

    fun stopFloatingBubble() {
        FloatingVoiceService.stop(appContext)
    }

    fun resetFloatingPosition() {
        viewModelScope.launch {
            prefsRepo.savePosition(-1, -1)
        }
        if (isBubbleRunning.value) {
            FloatingVoiceService.resetPosition(appContext)
        }
    }

    fun updateUiLanguage(language: AppLanguage) {
        viewModelScope.launch { prefsRepo.update { it.copy(uiLanguage = language) } }
    }

    fun updateTheme(theme: ThemePreference) {
        viewModelScope.launch { prefsRepo.update { it.copy(themePreference = theme) } }
    }

    fun updateBubbleSize(sizeDp: Float) {
        viewModelScope.launch { prefsRepo.update { it.copy(bubbleSizeDp = sizeDp.coerceIn(28f, 96f)) } }
    }

    fun updateBubbleOpacity(opacity: Float) {
        viewModelScope.launch { prefsRepo.update { it.copy(bubbleOpacity = opacity.coerceIn(0.25f, 1.0f)) } }
    }

    fun updateIconStyle(style: BubbleIconStyle) {
        viewModelScope.launch {
            CustomIconStorage.clear(appContext)
            prefsRepo.update { it.copy(iconStyle = style, customIconPath = null) }
        }
    }

    fun saveCustomIcon(uri: Uri) {
        viewModelScope.launch {
            val savedPath = CustomIconStorage.saveFromUri(appContext, uri)
            if (savedPath != null) {
                prefsRepo.update { it.copy(customIconPath = savedPath) }
                _snackbarMessage.value = if (settings.value.uiLanguage == AppLanguage.BENGALI) {
                    "কাস্টম আইকন সেট হয়েছে!"
                } else {
                    "Custom icon applied!"
                }
            } else {
                _snackbarMessage.value = if (settings.value.uiLanguage == AppLanguage.BENGALI) {
                    "ছবি লোড করা যায়নি।"
                } else {
                    "Could not load image."
                }
            }
        }
    }

    fun clearCustomIcon() {
        viewModelScope.launch {
            CustomIconStorage.clear(appContext)
            prefsRepo.update { it.copy(customIconPath = null) }
        }
    }

    fun updateBubbleColor(color: BubbleThemeColor) {
        viewModelScope.launch { prefsRepo.update { it.copy(bubbleColor = color) } }
    }

    fun updateSpeechLocale(locale: SpeechLocale) {
        viewModelScope.launch { prefsRepo.update { it.copy(speechLocale = locale) } }
    }

    fun updateRecognitionMode(mode: RecognitionMode) {
        viewModelScope.launch { prefsRepo.update { it.copy(recognitionMode = mode) } }
    }

    fun updateSpeechEngine(engine: SpeechEngine) {
        viewModelScope.launch { prefsRepo.update { it.copy(speechEngine = engine) } }
    }

    fun downloadTinyAsrPack(pack: TinyAsrPack) {
        TinyAsrModelManager.downloadPack(appContext, pack)
    }

    fun cancelTinyAsrDownload(pack: TinyAsrPack) {
        TinyAsrModelManager.cancelDownload(pack)
    }

    fun deleteTinyAsrPack(pack: TinyAsrPack) {
        TinyAsrModelManager.deletePack(appContext, pack)
    }

    fun refreshTinyAsrStatus() {
        TinyAsrModelManager.refreshStatus(appContext)
    }

    fun updateAutoPunctuation(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update { it.copy(autoPunctuation = enabled) } }
    }

    fun updateVoiceCommands(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update { it.copy(voicePunctuationCommands = enabled) } }
    }

    fun updateTextDeliveryMode(mode: TextDeliveryMode) {
        viewModelScope.launch {
            prefsRepo.update {
                it.copy(
                    textDeliveryMode = mode,
                    autoCopyClipboard = mode != TextDeliveryMode.DIRECT_ONLY,
                )
            }
        }
    }

    fun updateAutoCopy(enabled: Boolean) {
        viewModelScope.launch {
            val mode = if (enabled) TextDeliveryMode.DIRECT_WITH_FALLBACK else TextDeliveryMode.DIRECT_ONLY
            prefsRepo.update {
                it.copy(
                    textDeliveryMode = mode,
                    autoCopyClipboard = enabled,
                )
            }
        }
    }

    fun updateSnapToEdge(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update { it.copy(snapToEdge = enabled) } }
    }

    fun updateShowPill(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update { it.copy(showTranscriptPill = enabled) } }
    }

    fun updateVibrate(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update { it.copy(vibrateOnTap = enabled) } }
    }

    fun updateShowLangBadge(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.update { it.copy(showLanguageBadge = enabled) } }
    }

    fun deleteHistoryEntry(id: String) {
        viewModelScope.launch { prefsRepo.deleteHistoryEntry(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { prefsRepo.clearHistory() }
    }

    override fun onCleared() {
        speechManager.destroy()
        super.onCleared()
    }
}
