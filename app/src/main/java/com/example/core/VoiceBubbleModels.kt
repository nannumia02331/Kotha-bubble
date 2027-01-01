package com.example.core

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

enum class AppLanguage(val code: String, val label: String) {
    BENGALI("bn", "বাংলা"),
    ENGLISH("en", "EN"),
}

enum class ThemePreference(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
}

enum class SpeechLocale(
    val tag: String,
    val shortBadge: String,
    val displayNameBn: String,
    val displayNameEn: String,
    val isBengali: Boolean,
) {
    BN_BD("bn-BD", "বাং", "বাংলা (বাংলাদেশ)", "Bengali (BD)", true),
    BN_IN("bn-IN", "বাং", "বাংলা (ভারত)", "Bengali (IN)", true),
    EN_US("en-US", "EN", "ইংরেজি (US)", "English (US)", false),
    EN_GB("en-GB", "UK", "ইংরেজি (UK)", "English (UK)", false);

    companion object {
        fun fromTag(tag: String?): SpeechLocale = entries.firstOrNull { it.tag == tag } ?: BN_BD
    }
}

enum class RecognitionMode(
    val key: String,
    val labelBn: String,
    val labelEn: String,
    val descBn: String,
    val descEn: String,
) {
    AUTO(
        "auto",
        "অটো (হাইব্রিড)",
        "Auto (Hybrid)",
        "ইন্টারনেট থাকলে অনলাইন, না থাকলে অফলাইন",
        "Online when connected, offline otherwise",
    ),
    OFFLINE(
        "offline",
        "অফলাইন",
        "Offline",
        "ডিভাইসের অন-ডিভাইস স্পিচ ইঞ্জিন ব্যবহার করে",
        "Uses on-device speech recognition engine",
    ),
    ONLINE(
        "online",
        "অনলাইন",
        "Online",
        "উচ্চ নির্ভুলতার জন্য ক্লাউড স্পিচ রিকগনিশন",
        "Cloud recognition for highest accuracy",
    );

    companion object {
        fun fromKey(key: String?): RecognitionMode = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class BubbleIconStyle(
    val key: String,
    val labelBn: String,
    val labelEn: String,
    val vector: ImageVector,
    val drawableRes: Int,
) {
    MIC("mic", "মাইক", "Mic", Icons.Rounded.Mic, R.drawable.ic_bubble_mic),
    WAVE("wave", "ওয়েভ", "Wave", Icons.Rounded.GraphicEq, R.drawable.ic_bubble_wave),
    VOICE("voice", "কণ্ঠস্বর", "Voice", Icons.Rounded.RecordVoiceOver, R.drawable.ic_bubble_voice),
    TRANSLATE("translate", "ভাষা", "Lang", Icons.Rounded.Translate, R.drawable.ic_bubble_translate),
    SPARK("spark", "স্মার্ট", "Smart", Icons.Rounded.AutoAwesome, R.drawable.ic_bubble_spark),
    HEADSET("headset", "হেডসেট", "Headset", Icons.Rounded.HeadsetMic, R.drawable.ic_bubble_headset),
    SPATIAL("spatial", "অডিও", "Audio", Icons.Rounded.SpatialAudio, R.drawable.ic_bubble_spatial),
    NOTE("note", "নোট", "Note", Icons.Rounded.EditNote, R.drawable.ic_bubble_note);

    companion object {
        fun fromKey(key: String?): BubbleIconStyle = entries.firstOrNull { it.key == key } ?: MIC
    }
}

enum class BubbleThemeColor(
    val key: String,
    val labelBn: String,
    val labelEn: String,
    val primaryHex: Long,
    val accentHex: Long,
    val ringHex: Long,
) {
    TEAL("teal", "টিল", "Teal", 0xFF00796B, 0xFF26A69A, 0xFF80CBC4),
    CORAL("coral", "কোরাল", "Coral", 0xFFE55039, 0xFFFF795E, 0xFFFFB8A8),
    INDIGO("indigo", "ইন্ডিগো", "Indigo", 0xFF344FA1, 0xFF5E7CE2, 0xFFAEBFF5),
    EMERALD("emerald", "এমেরাল্ড", "Emerald", 0xFF0E7C5B, 0xFF29B387, 0xFF9AE3C9),
    AMBER("amber", "অ্যাম্বার", "Amber", 0xFFC86D0E, 0xFFF2992E, 0xFFFCD199),
    OBSIDIAN("obsidian", "অবসিডিয়ান", "Obsidian", 0xFF1F2D33, 0xFF425B66, 0xFF9BB0BA);

    val primaryColor: Color get() = Color(primaryHex)
    val accentColor: Color get() = Color(accentHex)
    val ringColor: Color get() = Color(ringHex)

    companion object {
        fun fromKey(key: String?): BubbleThemeColor = entries.firstOrNull { it.key == key } ?: TEAL
    }
}

enum class TextDeliveryMode(
    val key: String,
    val labelBn: String,
    val labelEn: String,
    val shortBn: String,
    val shortEn: String,
    val descBn: String,
    val descEn: String,
) {
    DIRECT_ONLY(
        key = "direct_only",
        labelBn = "শুধু সরাসরি টাইপ (কপি হবে না)",
        labelEn = "Direct Input Only (No Copy)",
        shortBn = "সরাসরি টাইপ",
        shortEn = "Direct Only",
        descBn = "ক্লিপবোর্ডে কপি না করে সরাসরি ইনপুট ফিল্ডে লেখা বসাবে",
        descEn = "Inserts text directly into the active field without touching clipboard",
    ),
    DIRECT_WITH_FALLBACK(
        key = "direct_fallback",
        labelBn = "সরাসরি টাইপ + ফলব্যাক কপি",
        labelEn = "Direct + Clipboard Fallback",
        shortBn = "টাইপ + কপি",
        shortEn = "Type + Copy",
        descBn = "আগে সরাসরি লেখার চেষ্টা করবে; ইনপুট ফিল্ড না পেলে কপি করবে",
        descEn = "Types directly when focused; copies only if no text box is found",
    ),
    CLIPBOARD_ONLY(
        key = "clipboard_only",
        labelBn = "শুধু ক্লিপবোর্ডে কপি",
        labelEn = "Clipboard Only",
        shortBn = "শুধু কপি",
        shortEn = "Copy Only",
        descBn = "ইনপুট ফিল্ডে না লিখে প্রতিবার ক্লিপবোর্ডে কপি করে রাখবে",
        descEn = "Always copies dictated text to clipboard instead of typing",
    );

    companion object {
        fun fromKey(key: String?): TextDeliveryMode = entries.firstOrNull { it.key == key } ?: DIRECT_ONLY
    }
}

enum class SpeechEngine(
    val key: String,
    val labelBn: String,
    val labelEn: String,
    val descBn: String,
    val descEn: String,
) {
    AUTO_SMART(
        key = "auto_smart",
        labelBn = "স্মার্ট (অফলাইনে TinyASR)",
        labelEn = "Smart (TinyASR Offline)",
        descBn = "অফলাইন মোডে ডাউনলোড করা TinyASR ব্যবহার করে, অনলাইনে Android API",
        descEn = "Uses downloaded TinyASR when offline, Android API when online",
    ),
    TINY_ASR(
        key = "tiny_asr",
        labelBn = "TinyASR (১০০% অফলাইন)",
        labelEn = "TinyASR (100% Offline)",
        descBn = "ইন্টারনেট ছাড়াই ডাউনলোড করা ভাষা ফাইলে দ্রুত টাইপিং",
        descEn = "Runs completely on-device using downloaded TinyASR model packs",
    ),
    ANDROID_NATIVE(
        key = "android_native",
        labelBn = "Android SpeechRecognizer",
        labelEn = "Android SpeechRecognizer",
        descBn = "সিস্টেমের ডিফল্ট স্পিচ রিকগনিশন সেবা ব্যবহার করে",
        descEn = "Uses the system's built-in speech recognition service",
    );

    companion object {
        fun fromKey(key: String?): SpeechEngine = entries.firstOrNull { it.key == key } ?: AUTO_SMART
    }
}

data class BubbleSettings(
    val uiLanguage: AppLanguage = AppLanguage.BENGALI,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val bubbleSizeDp: Float = 62f,
    val bubbleOpacity: Float = 0.92f,
    val iconStyle: BubbleIconStyle = BubbleIconStyle.MIC,
    val customIconPath: String? = null,
    val bubbleColor: BubbleThemeColor = BubbleThemeColor.TEAL,
    val speechLocale: SpeechLocale = SpeechLocale.BN_BD,
    val recognitionMode: RecognitionMode = RecognitionMode.AUTO,
    val speechEngine: SpeechEngine = SpeechEngine.AUTO_SMART,
    val autoPunctuation: Boolean = true,
    val voicePunctuationCommands: Boolean = true,
    val textDeliveryMode: TextDeliveryMode = TextDeliveryMode.DIRECT_ONLY,
    val autoCopyClipboard: Boolean = false,
    val snapToEdge: Boolean = false,
    val showTranscriptPill: Boolean = true,
    val vibrateOnTap: Boolean = true,
    val showLanguageBadge: Boolean = true,
    val bubblePosX: Int = -1,
    val bubblePosY: Int = -1,
)

data class DictationEntry(
    val id: String,
    val text: String,
    val localeTag: String,
    val modeUsed: RecognitionMode,
    val autoPunctuated: Boolean,
    val timestampMs: Long,
) {
    val isBengali: Boolean get() = SpeechLocale.fromTag(localeTag).isBengali
}

sealed class SpeechUiState {
    data object Idle : SpeechUiState()
    data object Starting : SpeechUiState()
    data class Listening(val rmsDb: Float = 0f, val partialText: String = "") : SpeechUiState()
    data object Processing : SpeechUiState()
    data class Success(val text: String, val rawText: String, val modeUsed: RecognitionMode) : SpeechUiState()
    data class Error(val code: Int, val messageBn: String, val messageEn: String) : SpeechUiState()
}

sealed class RuntimeStatus {
    data object Idle : RuntimeStatus()
    data object Listening : RuntimeStatus()
    data object Processing : RuntimeStatus()
    data class Typing(val preview: String) : RuntimeStatus()
    data class Error(val message: String) : RuntimeStatus()
}
