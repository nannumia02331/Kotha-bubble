package com.example.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Optional ultra-minimal voice-bridge InputMethodService (NOT a traditional QWERTY keyboard).
 *
 * When selected via Android's keyboard switcher, it provides direct InputConnection.commitText()
 * so Kotha Bubble's floating voice button can type literally everywhere a keyboard can type —
 * including games, terminals (Termux/SSH), Google Docs canvas, Figma, and custom editors where
 * AccessibilityService cannot reach — without touching the system clipboard.
 */
class KothaVoiceImeService : InputMethodService() {

    private var statusLabel: TextView? = null

    override fun onCreate() {
        super.onCreate()
        instance = WeakReference(this)
    }

    override fun onDestroy() {
        _isInputActive.value = false
        instance = null
        statusLabel = null
        super.onDestroy()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        _isInputActive.value = true
        updateStatusText()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        _isInputActive.value = false
        super.onFinishInputView(finishingInput)
    }

    override fun onCreateInputView(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#FF0F1E22"))
            setPadding(dp(12), dp(10), dp(12), dp(14))
        }

        // Switch back to any normal keyboard (Gboard, Ridmik, etc.) in 1 tap
        bar.addView(
            makeChip(
                label = "🌐",
                bgHex = "#FF22363C",
                contentDesc = "Switch keyboard",
            ) {
                vibrateTap()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
            },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(8) },
        )

        // Tap-to-speak button — triggers FloatingVoiceService if running, else opens app
        val micChip = makeChip(
            label = "🎤  কথা বলুন / Speak",
            bgHex = "#FF00796B",
            contentDesc = "Start or stop voice typing",
        ) {
            vibrateTap()
            if (FloatingVoiceService.isRunning.value) {
                runCatching {
                    startService(
                        Intent(this, FloatingVoiceService::class.java)
                            .setAction(FloatingVoiceService.ACTION_START_LISTENING),
                    )
                }
            } else if (PermissionHelper.hasOverlayPermission(this) &&
                PermissionHelper.hasMicrophonePermission(this)
            ) {
                FloatingVoiceService.start(this)
            } else {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
        statusLabel = micChip
        bar.addView(
            micChip,
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) },
        )

        // Backspace
        bar.addView(
            makeChip(
                label = "⌫",
                bgHex = "#FF22363C",
                contentDesc = "Backspace",
            ) {
                vibrateTap()
                val ic = currentInputConnection ?: return@makeChip
                val selected = runCatching { ic.getSelectedText(0) }.getOrNull()
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(1, 0)
                }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(6) },
        )

        // Enter / Send
        bar.addView(
            makeChip(
                label = "↵",
                bgHex = "#FF3E5C9A",
                contentDesc = "Enter or Send",
            ) {
                vibrateTap()
                val ic = currentInputConnection ?: return@makeChip
                val actionId = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                    ?: EditorInfo.IME_ACTION_UNSPECIFIED
                val handled = if (actionId != EditorInfo.IME_ACTION_NONE &&
                    actionId != EditorInfo.IME_ACTION_UNSPECIFIED
                ) {
                    runCatching { ic.performEditorAction(actionId) }.getOrDefault(false)
                } else {
                    false
                }
                if (!handled) {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )

        return bar
    }

    private fun updateStatusText() {
        statusLabel?.text = if (FloatingVoiceService.isRunning.value) {
            "🎤  বলতে ট্যাপ করুন / Speak"
        } else {
            "🎤  বাবল চালু করে বলুন"
        }
    }

    private fun commitTextInternal(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        val ic = currentInputConnection ?: return false

        val beforeChar = runCatching { ic.getTextBeforeCursor(1, 0)?.toString().orEmpty() }.getOrDefault("")
        val afterChar = runCatching { ic.getTextAfterCursor(1, 0)?.toString().orEmpty() }.getOrDefault("")
        val needsLeadingSpace = beforeChar.isNotEmpty() &&
            !beforeChar.last().isWhitespace() &&
            cleaned.first() !in setOf('.', ',', '?', '!', '।', ':', ';')
        val needsTrailingSpace = afterChar.isNotEmpty() && !afterChar.first().isWhitespace()

        val insertion = buildString {
            if (needsLeadingSpace) append(' ')
            append(cleaned)
            if (needsTrailingSpace) append(' ')
        }

        return runCatching { ic.commitText(insertion, 1) }.getOrDefault(false)
    }

    private fun makeChip(
        label: String,
        bgHex: String,
        contentDesc: String,
        onClick: () -> Unit,
    ): TextView {
        return TextView(this).apply {
            text = label
            contentDescription = contentDesc
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            includeFontPadding = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun vibrateTap() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(18L)
                }
            }
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    companion object {
        private val _isInputActive = MutableStateFlow(false)
        val isInputActive: StateFlow<Boolean> = _isInputActive.asStateFlow()

        private var instance: WeakReference<KothaVoiceImeService>? = null

        fun commitText(text: String): Boolean {
            return runCatching {
                instance?.get()?.commitTextInternal(text) ?: false
            }.getOrDefault(false)
        }
    }
}
