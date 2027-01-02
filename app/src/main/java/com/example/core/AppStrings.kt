package com.example.core

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Immutable

@Immutable
data class AppStrings(
    val isBn: Boolean,
) {
    fun t(bn: String, en: String): String = if (isBn) bn else en

    val appName = t("কথা বাবল", "Kotha Bubble")
    val appTagline = t(
        "যেকোনো কিবোর্ডের উপরে ভাসমান বাংলা ও ইংরেজি ভয়েস টাইপিং",
        "Floating Bengali & English voice typing over any keyboard",
    )

    // Tabs
    val tabStudio = t("হোম", "Studio")
    val tabBubble = t("বাবল", "Bubble")
    val tabHistory = t("হিস্টোরি", "History")
    val tabSettings = t("সেটিংস", "Settings")

    // Bubble Control
    val bubbleActive = t("বাবল চালু আছে", "Bubble Active")
    val bubbleInactive = t("বাবল বন্ধ আছে", "Bubble Off")
    val startBubble = t("ফ্লোটিং বাবল চালু করুন", "Launch Floating Bubble")
    val stopBubble = t("বাবল বন্ধ করুন", "Hide Floating Bubble")
    val previewStageTitle = t("লাইভ প্রিভিউ (টেনে সরান)", "Live Preview (Drag Anywhere)")
    val simulatedKeyboardLabel = t("যেকোনো কিবোর্ডের উপরে কাজ করে", "Works right over any keyboard")
    val simulatedInputPlaceholder = t(
        "মেসেজ লিখুন বা বাবলে ট্যাপ করে বলুন…",
        "Type a message or tap the bubble to speak…",
    )

    // Permissions
    val permissionMic = t("মাইক্রোফোন", "Microphone")
    val permissionOverlay = t("অন্য অ্যাপের উপরে দেখানো", "Display Over Apps")
    val permissionAccessibility = t("অটো-টাইপ সেবা", "Auto-Type Service")
    val permissionNotification = t("নোটিফিকেশন", "Notifications")
    val granted = t("চালু", "Ready")
    val needed = t("প্রয়োজন", "Needed")
    val optional = t("ঐচ্ছিক", "Optional")
    val grant = t("চালু করুন", "Enable")

    // Test Pad
    val testPadTitle = t("ভয়েস টাইপিং টেস্ট প্যাড", "Voice Typing Test Pad")
    val testPadHint = t(
        "এখানে বাংলা বা ইংরেজিতে বলুন — স্বয়ংক্রিয় যতিচিহ্নসহ টাইপ হবে।",
        "Speak in Bengali or English — auto-punctuation applies instantly.",
    )
    val tapToSpeak = t("বলতে ট্যাপ করুন", "Tap to Speak")
    val listeningNow = t("শুনছি… বলুন", "Listening… speak now")
    val processingSpeech = t("রূপান্তর হচ্ছে…", "Processing…")
    val clearText = t("মুছুন", "Clear")
    val copyText = t("কপি", "Copy")
    val copiedToast = t("ক্লিপবোর্ডে কপি হয়েছে", "Copied to clipboard")
    val insertedToast = t("টেক্সট বক্সে টাইপ হয়েছে", "Inserted into text box")
    val repunctuate = t("যতিচিহ্ন দিন", "Punctuate")

    // Bubble Customization
    val bubbleSizeTitle = t("বাবলের সাইজ", "Bubble Size")
    val bubbleOpacityTitle = t("অপাসিটি (স্বচ্ছতা)", "Opacity")
    val iconStyleTitle = t("পছন্দের আইকন বেছে নিন", "Choose Bubble Icon")
    val pickCustomIcon = t("গ্যালারি থেকে আইকন", "Pick Custom Icon")
    val resetIcon = t("ডিফল্ট আইকনে ফিরুন", "Use Preset Icon")
    val colorThemeTitle = t("বাবলের রঙ", "Bubble Color")
    val behaviorTitle = t("ব্যবহার ও আচরণ", "Behavior")
    val snapToEdgeTitle = t("স্ক্রিনের পাশে স্ন্যাপ", "Snap to Screen Edge")
    val snapToEdgeDesc = t(
        "বন্ধ থাকলে স্ক্রিনের যেকোনো জায়গায় রাখা যাবে",
        "Turn off to place freely anywhere on screen",
    )
    val showPillTitle = t("লাইভ টেক্সট পিল দেখান", "Show Live Transcript Pill")
    val showPillDesc = t(
        "কথা বলার সময় বাবলের পাশে লেখা দেখাবে",
        "Displays spoken words right beside the bubble",
    )
    val vibrateTitle = t("ট্যাপে হালকা ভাইব্রেশন", "Haptic Tap Feedback")
    val showLangBadgeTitle = t("বাবলে ভাষা ব্যাজ (বাং/EN)", "Language Badge on Bubble")
    val resetPosition = t("অবস্থান রিসেট", "Reset Position")
    val previewBgLight = t("হালকা", "Light")
    val previewBgDark = t("ডার্ক", "Dark")

    // History
    val filterAll = t("সব", "All")
    val historyEmptyTitle = t("এখনও কোনো ভয়েস নোট নেই", "No dictations yet")
    val historyEmptyDesc = t(
        "ফ্লোটিং বাবল বা টেস্ট প্যাড ব্যবহার করে বাংলা বা ইংরেজিতে কথা বলুন, সব এখানে সংরক্ষিত থাকবে।",
        "Use the floating bubble or test pad to dictate in Bengali or English — saved entries appear here.",
    )
    val clearAllHistory = t("সব মুছুন", "Clear All")

    // Settings
    val appLanguageTitle = t("অ্যাপের ভাষা", "App Language")
    val themeTitle = t("থিম মোড", "Appearance")
    val themeSystem = t("সিস্টেম", "System")
    val themeLight = t("হালকা", "Light")
    val themeDark = t("ডার্ক", "Dark")
    val speechLocaleTitle = t("স্পিচ রিকগনিশন ভাষা", "Speech Language")
    val engineModeTitle = t("অফলাইন ও অনলাইন মোড", "Offline & Online Mode")
    val onDeviceAvailable = t("অন-ডিভাইস অফলাইন ইঞ্জিন প্রস্তুত", "On-device offline engine ready")
    val onDeviceMissing = t(
        "অফলাইন প্যাক সেটিংস থেকে ডাউনলোড করুন",
        "Download offline language pack in Speech Settings",
    )
    val openSpeechSettings = t("অফলাইন প্যাক সেটিংস", "Offline Pack Settings")
    val punctuationTitle = t("অটো পাংচুয়েশন", "Auto Punctuation")
    val autoPunctToggle = t("স্বয়ংক্রিয় যতিচিহ্ন (। , ? ! .)", "Smart sentence punctuation (। , ? ! .)")
    val autoPunctDesc = t(
        "বাংলা বাক্যে দাঁড়ি (।), প্রশ্নবোধক (?) ও ইংরেজিতে বড় হাতের অক্ষর ও ফুলস্টপ বসায়",
        "Adds Bengali dari (।), English periods, capitalization, and question marks offline",
    )
    val voiceCommandToggle = t("মুখের কথায় যতিচিহ্ন কমান্ড", "Spoken punctuation commands")
    val voiceCommandDesc = t(
        "যেমন: “দাঁড়ি”, “কমা”, “প্রশ্নবোধক”, “full stop”, “comma”, “new line”",
        "Say “comma”, “full stop”, “question mark”, “new line”, or Bengali equivalents",
    )
    val textDeliveryTitle = t("টেক্সট বসানোর পদ্ধতি", "Text Delivery Mode")
    val autoCopyToggle = t("অটো ক্লিপবোর্ড কপি", "Auto-copy to clipboard")
    val autoCopyDesc = t(
        "অন্য অ্যাপে অটো-টাইপ চালু না থাকলেও স্বয়ংক্রিয়ভাবে কপি হয়ে থাকবে",
        "Copies recognized text automatically when auto-type isn't focused",
    )
    val directOnlyEnableHint = t(
        "সরাসরি ইনপুট ফিল্ডে লিখতে অটো-টাইপ সেবা (Accessibility) চালু করুন",
        "Enable Auto-Type (Accessibility) to insert directly into input fields",
    )
    val tinyAsrTitle = t("TinyASR অফলাইন ল্যাঙ্গুয়েজ প্যাক", "TinyASR Offline Language Packs")
    val tinyAsrSubtitle = t(
        "বাংলা ও ইংরেজি ফাইল একবার ডাউনলোড করে ১০০% ইন্টারনেট ছাড়াই দ্রুত ভয়েস টাইপিং করুন",
        "Download Bengali & English packs once for 100% offline voice typing",
    )
    val tinyAsrEngineTitle = t("স্পিচ ইঞ্জিন", "Speech Engine")
    val downloadLabel = t("ডাউনলোড", "Download")
    val cancelLabel = t("বাতিল", "Cancel")
    val extractingLabel = t("ফাইল প্রস্তুত হচ্ছে…", "Extracting…")
    val readyLabel = t("প্রস্তুত", "Ready")
    val vadReadyLabel = t("Silero VAD প্রস্তুত", "Silero VAD ready")
    val vadAutoDownloadLabel = t("প্রথম প্যাকের সাথে Silero VAD (~2 MB) স্বয়ংক্রিয়ভাবে ডাউনলোড হবে", "Silero VAD (~2 MB) downloads automatically with your first pack")
    val commandSheetTitle = t("ভয়েস কমান্ড তালিকা", "Voice Command Reference")
    val permissionsSectionTitle = t("পারমিশন ও সিস্টেম সেটআপ", "Permissions & Setup")
    val accessibilityInfo = t(
        "প্রচলিত কিবোর্ড পরিবর্তন না করেই WhatsApp, Messenger, Notes ইত্যাদিতে সরাসরি টেক্সট বসাতে অটো-টাইপ (Accessibility) চালু করুন।",
        "Enable Auto-Type (Accessibility) to insert spoken text directly into WhatsApp, Messenger, and Notes without replacing your keyboard.",
    )
    val imeBridgeTitle = t("ইউনিভার্সাল ভয়েস ব্রিজ (যেকোনো অ্যাপে টাইপ)", "Universal Voice Bridge (Type Anywhere)")
    val imeBridgeDesc = t(
        "গেম, Termux, Google Docs ক্যানভাস বা যেসব এডিটরে সাধারণ অটো-টাইপ কাজ করে না, সেখানে কীবোর্ড দিয়ে লেখা যায় এমন সব জায়গায় টাইপ করতে ঐচ্ছিক Kotha Voice Bridge চালু করে বাছাই করুন।",
        "Optional minimal bridge (not a full keyboard) to type anywhere a keyboard cursor works — including games, Termux, and Docs canvas.",
    )
    val imeEnableBtn = t("চালু করুন", "Enable Bridge")
    val imeSwitchBtn = t("ব্রিজ বাছাই করুন", "Pick Bridge")
    val imeActiveLabel = t("সক্রিয়", "Active")
}
