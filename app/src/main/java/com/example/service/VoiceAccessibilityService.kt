package com.example.service

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Inserts dictated Bengali and English text directly into the currently focused editable field
 * in any app — even while a third-party keyboard is open — without replacing the user's keyboard.
 */
class VoiceAccessibilityService : AccessibilityService() {

    private var lastFocusedEditable: WeakReference<AccessibilityNodeInfo>? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = WeakReference(this)
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val source = event.source ?: return
        if (source.isEditable) {
            lastFocusedEditable = WeakReference(source)
        } else {
            val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.isEditable) {
                lastFocusedEditable = WeakReference(focused)
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        _isConnected.value = false
        instance = null
        lastFocusedEditable = null
        super.onDestroy()
    }

    private fun insertTextInternal(textToInsert: String): Boolean {
        val cleaned = textToInsert.trim()
        if (cleaned.isEmpty()) return false

        val target = findEditableTarget() ?: return false

        val existing = if (target.isShowingHintText) "" else (target.text?.toString().orEmpty())
        val selStart = target.textSelectionStart.takeIf { it in 0..existing.length } ?: existing.length
        val selEnd = target.textSelectionEnd.takeIf { it in selStart..existing.length } ?: selStart

        val before = existing.substring(0, selStart)
        val after = existing.substring(selEnd)
        val needsLeadingSpace = before.isNotEmpty() && !before.last().isWhitespace() && !cleaned.first().isPunctuationMark()
        val needsTrailingSpace = after.isNotEmpty() && !after.first().isWhitespace()

        val insertion = buildString {
            if (needsLeadingSpace) append(' ')
            append(cleaned)
            if (needsTrailingSpace) append(' ')
        }

        val updated = before + insertion + after
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        val success = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (success) {
            val newCursor = (before + insertion).length
            val selArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
        }
        return success
    }

    private fun findEditableTarget(): AccessibilityNodeInfo? {
        // Prefer currently focused input in active window
        val activeFocus = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (activeFocus != null && activeFocus.isEditable) return activeFocus

        // Fallback to any interactive window's focused input
        for (window in windows.orEmpty()) {
            val focused = window.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.isEditable) return focused
        }

        // Last resort: cached editable node
        val cached = lastFocusedEditable?.get()
        if (cached != null && cached.isEditable && cached.refresh()) {
            return cached
        }
        return null
    }

    private fun Char.isPunctuationMark(): Boolean = this in setOf('.', ',', '?', '!', '।', ':', ';')

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private var instance: WeakReference<VoiceAccessibilityService>? = null

        fun insertText(text: String): Boolean {
            return instance?.get()?.insertTextInternal(text) ?: false
        }
    }
}
