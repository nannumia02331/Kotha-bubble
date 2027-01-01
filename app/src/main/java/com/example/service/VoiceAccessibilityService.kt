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
 * in any app — even while a third-party keyboard is open — without replacing the user's keyboard
 * and without touching the system clipboard.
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
        // Ignore events originating from our own package's floating overlay controls
        val eventPkg = event.packageName?.toString()
        val source = event.source
        if (source != null && source.isEditable) {
            lastFocusedEditable = WeakReference(source)
            return
        }
        val activeFocus = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (activeFocus != null && activeFocus.isEditable) {
            lastFocusedEditable = WeakReference(activeFocus)
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && eventPkg != packageName) {
            val found = rootInActiveWindow?.let { findEditableInTree(it, preferFocused = true) }
            if (found != null) {
                lastFocusedEditable = WeakReference(found)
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
        runCatching { target.refresh() }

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

        // Ensure focus is requested on the editable field before setting text
        if (!target.isFocused) {
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        }

        val success = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (success) {
            val newCursor = (before + insertion).length
            val selArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            lastFocusedEditable = WeakReference(target)
        }
        return success
    }

    private fun findEditableTarget(): AccessibilityNodeInfo? {
        // 1. Currently focused input in active window
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { node ->
            if (node.isEditable && node.isEnabled) return node
        }

        // 2. Currently focused input across all interactive windows
        for (window in windows.orEmpty()) {
            val root = window.root ?: continue
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.isEditable && focused.isEnabled) return focused
        }

        // 3. Cached last-focused editable node if still alive and editable
        val cached = lastFocusedEditable?.get()
        if (cached != null && cached.refresh() && cached.isEditable && cached.isEnabled && cached.isVisibleToUser) {
            return cached
        }

        // 4. Recursive search for a focused editable field (helps Compose/WebView/chat apps)
        rootInActiveWindow?.let { root ->
            findEditableInTree(root, preferFocused = true)?.let { return it }
        }
        for (window in windows.orEmpty()) {
            val root = window.root ?: continue
            findEditableInTree(root, preferFocused = true)?.let { return it }
        }

        // 5. Fallback: any visible enabled editable field in the active window
        rootInActiveWindow?.let { root ->
            findEditableInTree(root, preferFocused = false)?.let { return it }
        }

        return null
    }

    private fun findEditableInTree(
        node: AccessibilityNodeInfo?,
        preferFocused: Boolean,
        depth: Int = 0,
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 18) return null
        if (node.isEditable && node.isEnabled && node.isVisibleToUser) {
            if (!preferFocused || node.isFocused) return node
        }
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val found = findEditableInTree(node.getChild(i), preferFocused, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun Char.isPunctuationMark(): Boolean = this in setOf('.', ',', '?', '!', '।', ':', ';')

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private var instance: WeakReference<VoiceAccessibilityService>? = null

        fun insertText(text: String): Boolean {
            return runCatching {
                instance?.get()?.insertTextInternal(text) ?: false
            }.getOrDefault(false)
        }
    }
}
