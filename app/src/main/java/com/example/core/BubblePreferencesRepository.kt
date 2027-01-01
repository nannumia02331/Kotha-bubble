package com.example.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.bubbleDataStore: DataStore<Preferences> by preferencesDataStore(name = "kotha_bubble_prefs")

class BubblePreferencesRepository(private val context: Context) {

    private object Keys {
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val THEME_PREF = stringPreferencesKey("theme_pref")
        val BUBBLE_SIZE = floatPreferencesKey("bubble_size_dp")
        val BUBBLE_OPACITY = floatPreferencesKey("bubble_opacity")
        val ICON_STYLE = stringPreferencesKey("icon_style")
        val CUSTOM_ICON_PATH = stringPreferencesKey("custom_icon_path")
        val BUBBLE_COLOR = stringPreferencesKey("bubble_color")
        val SPEECH_LOCALE = stringPreferencesKey("speech_locale")
        val RECOGNITION_MODE = stringPreferencesKey("recognition_mode")
        val SPEECH_ENGINE = stringPreferencesKey("speech_engine")
        val AUTO_PUNCTUATION = booleanPreferencesKey("auto_punctuation")
        val VOICE_COMMANDS = booleanPreferencesKey("voice_commands")
        val TEXT_DELIVERY_MODE = stringPreferencesKey("text_delivery_mode")
        val AUTO_COPY = booleanPreferencesKey("auto_copy")
        val SNAP_TO_EDGE = booleanPreferencesKey("snap_to_edge")
        val SHOW_PILL = booleanPreferencesKey("show_pill")
        val VIBRATE_ON_TAP = booleanPreferencesKey("vibrate_on_tap")
        val SHOW_LANG_BADGE = booleanPreferencesKey("show_lang_badge")
        val POS_X = intPreferencesKey("bubble_pos_x")
        val POS_Y = intPreferencesKey("bubble_pos_y")
        val HISTORY_JSON = stringPreferencesKey("dictation_history_json")
    }

    val settingsFlow: Flow<BubbleSettings> = context.bubbleDataStore.data.map { prefs ->
        val mode = TextDeliveryMode.fromKey(prefs[Keys.TEXT_DELIVERY_MODE])
        BubbleSettings(
            uiLanguage = if (prefs[Keys.UI_LANGUAGE] == AppLanguage.ENGLISH.code) {
                AppLanguage.ENGLISH
            } else {
                AppLanguage.BENGALI
            },
            themePreference = ThemePreference.entries.firstOrNull { it.key == prefs[Keys.THEME_PREF] }
                ?: ThemePreference.SYSTEM,
            bubbleSizeDp = (prefs[Keys.BUBBLE_SIZE] ?: 62f).coerceIn(44f, 96f),
            bubbleOpacity = (prefs[Keys.BUBBLE_OPACITY] ?: 0.92f).coerceIn(0.25f, 1.0f),
            iconStyle = BubbleIconStyle.fromKey(prefs[Keys.ICON_STYLE]),
            customIconPath = prefs[Keys.CUSTOM_ICON_PATH]?.takeIf { it.isNotBlank() },
            bubbleColor = BubbleThemeColor.fromKey(prefs[Keys.BUBBLE_COLOR]),
            speechLocale = SpeechLocale.fromTag(prefs[Keys.SPEECH_LOCALE]),
            recognitionMode = RecognitionMode.fromKey(prefs[Keys.RECOGNITION_MODE]),
            speechEngine = SpeechEngine.fromKey(prefs[Keys.SPEECH_ENGINE]),
            autoPunctuation = prefs[Keys.AUTO_PUNCTUATION] ?: true,
            voicePunctuationCommands = prefs[Keys.VOICE_COMMANDS] ?: true,
            textDeliveryMode = mode,
            autoCopyClipboard = mode != TextDeliveryMode.DIRECT_ONLY,
            snapToEdge = prefs[Keys.SNAP_TO_EDGE] ?: false,
            showTranscriptPill = prefs[Keys.SHOW_PILL] ?: true,
            vibrateOnTap = prefs[Keys.VIBRATE_ON_TAP] ?: true,
            showLanguageBadge = prefs[Keys.SHOW_LANG_BADGE] ?: true,
            bubblePosX = prefs[Keys.POS_X] ?: -1,
            bubblePosY = prefs[Keys.POS_Y] ?: -1,
        )
    }

    val historyFlow: Flow<List<DictationEntry>> = context.bubbleDataStore.data.map { prefs ->
        parseHistory(prefs[Keys.HISTORY_JSON])
    }

    suspend fun update(transform: (BubbleSettings) -> BubbleSettings) {
        context.bubbleDataStore.edit { prefs ->
            val currentMode = TextDeliveryMode.fromKey(prefs[Keys.TEXT_DELIVERY_MODE])
            val current = BubbleSettings(
                uiLanguage = if (prefs[Keys.UI_LANGUAGE] == AppLanguage.ENGLISH.code) {
                    AppLanguage.ENGLISH
                } else {
                    AppLanguage.BENGALI
                },
                themePreference = ThemePreference.entries.firstOrNull { it.key == prefs[Keys.THEME_PREF] }
                    ?: ThemePreference.SYSTEM,
                bubbleSizeDp = (prefs[Keys.BUBBLE_SIZE] ?: 62f).coerceIn(44f, 96f),
                bubbleOpacity = (prefs[Keys.BUBBLE_OPACITY] ?: 0.92f).coerceIn(0.25f, 1.0f),
                iconStyle = BubbleIconStyle.fromKey(prefs[Keys.ICON_STYLE]),
                customIconPath = prefs[Keys.CUSTOM_ICON_PATH]?.takeIf { it.isNotBlank() },
                bubbleColor = BubbleThemeColor.fromKey(prefs[Keys.BUBBLE_COLOR]),
                speechLocale = SpeechLocale.fromTag(prefs[Keys.SPEECH_LOCALE]),
                recognitionMode = RecognitionMode.fromKey(prefs[Keys.RECOGNITION_MODE]),
                speechEngine = SpeechEngine.fromKey(prefs[Keys.SPEECH_ENGINE]),
                autoPunctuation = prefs[Keys.AUTO_PUNCTUATION] ?: true,
                voicePunctuationCommands = prefs[Keys.VOICE_COMMANDS] ?: true,
                textDeliveryMode = currentMode,
                autoCopyClipboard = currentMode != TextDeliveryMode.DIRECT_ONLY,
                snapToEdge = prefs[Keys.SNAP_TO_EDGE] ?: false,
                showTranscriptPill = prefs[Keys.SHOW_PILL] ?: true,
                vibrateOnTap = prefs[Keys.VIBRATE_ON_TAP] ?: true,
                showLanguageBadge = prefs[Keys.SHOW_LANG_BADGE] ?: true,
                bubblePosX = prefs[Keys.POS_X] ?: -1,
                bubblePosY = prefs[Keys.POS_Y] ?: -1,
            )
            val next = transform(current)
            prefs[Keys.UI_LANGUAGE] = next.uiLanguage.code
            prefs[Keys.THEME_PREF] = next.themePreference.key
            prefs[Keys.BUBBLE_SIZE] = next.bubbleSizeDp.coerceIn(44f, 96f)
            prefs[Keys.BUBBLE_OPACITY] = next.bubbleOpacity.coerceIn(0.25f, 1.0f)
            prefs[Keys.ICON_STYLE] = next.iconStyle.key
            if (next.customIconPath.isNullOrBlank()) {
                prefs.remove(Keys.CUSTOM_ICON_PATH)
            } else {
                prefs[Keys.CUSTOM_ICON_PATH] = next.customIconPath
            }
            prefs[Keys.BUBBLE_COLOR] = next.bubbleColor.key
            prefs[Keys.SPEECH_LOCALE] = next.speechLocale.tag
            prefs[Keys.RECOGNITION_MODE] = next.recognitionMode.key
            prefs[Keys.SPEECH_ENGINE] = next.speechEngine.key
            prefs[Keys.AUTO_PUNCTUATION] = next.autoPunctuation
            prefs[Keys.VOICE_COMMANDS] = next.voicePunctuationCommands
            prefs[Keys.TEXT_DELIVERY_MODE] = next.textDeliveryMode.key
            prefs[Keys.AUTO_COPY] = next.textDeliveryMode != TextDeliveryMode.DIRECT_ONLY
            prefs[Keys.SNAP_TO_EDGE] = next.snapToEdge
            prefs[Keys.SHOW_PILL] = next.showTranscriptPill
            prefs[Keys.VIBRATE_ON_TAP] = next.vibrateOnTap
            prefs[Keys.SHOW_LANG_BADGE] = next.showLanguageBadge
            prefs[Keys.POS_X] = next.bubblePosX
            prefs[Keys.POS_Y] = next.bubblePosY
        }
    }

    suspend fun savePosition(x: Int, y: Int) {
        context.bubbleDataStore.edit { prefs ->
            prefs[Keys.POS_X] = x
            prefs[Keys.POS_Y] = y
        }
    }

    suspend fun addHistoryEntry(
        text: String,
        locale: SpeechLocale,
        modeUsed: RecognitionMode,
        autoPunctuated: Boolean,
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        context.bubbleDataStore.edit { prefs ->
            val current = parseHistory(prefs[Keys.HISTORY_JSON]).toMutableList()
            current.add(
                index = 0,
                element = DictationEntry(
                    id = UUID.randomUUID().toString(),
                    text = cleaned,
                    localeTag = locale.tag,
                    modeUsed = modeUsed,
                    autoPunctuated = autoPunctuated,
                    timestampMs = System.currentTimeMillis(),
                ),
            )
            val capped = current.take(MAX_HISTORY)
            prefs[Keys.HISTORY_JSON] = encodeHistory(capped)
        }
    }

    suspend fun deleteHistoryEntry(id: String) {
        context.bubbleDataStore.edit { prefs ->
            val filtered = parseHistory(prefs[Keys.HISTORY_JSON]).filterNot { it.id == id }
            prefs[Keys.HISTORY_JSON] = encodeHistory(filtered)
        }
    }

    suspend fun clearHistory() {
        context.bubbleDataStore.edit { prefs ->
            prefs.remove(Keys.HISTORY_JSON)
        }
    }

    private fun parseHistory(json: String?): List<DictationEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        DictationEntry(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            text = obj.optString("text", ""),
                            localeTag = obj.optString("localeTag", SpeechLocale.BN_BD.tag),
                            modeUsed = RecognitionMode.fromKey(obj.optString("modeUsed")),
                            autoPunctuated = obj.optBoolean("autoPunctuated", true),
                            timestampMs = obj.optLong("timestampMs", 0L),
                        ),
                    )
                }
            }.filter { it.text.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeHistory(list: List<DictationEntry>): String {
        val array = JSONArray()
        for (item in list) {
            val obj = JSONObject()
                .put("id", item.id)
                .put("text", item.text)
                .put("localeTag", item.localeTag)
                .put("modeUsed", item.modeUsed.key)
                .put("autoPunctuated", item.autoPunctuated)
                .put("timestampMs", item.timestampMs)
            array.put(obj)
        }
        return array.toString()
    }

    companion object {
        private const val MAX_HISTORY = 40
    }
}
