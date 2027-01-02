package com.example.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Inserts dictated Bengali and English text directly into the currently focused editable field
 * in any app — even while a third-party keyboard is open — without replacing the user's keyboard.
 *
 * Uses ACTION_SET_TEXT first (zero clipboard access). For rich/custom/WebView editors that reject
 * ACTION_SET_TEXT (e.g., Chrome, Docs, Word, Notion, Flutter/React Native inputs), falls back to
 * ACTION_PASTE with automatic save-and-restore of the user's original clipboard content.
 */
class VoiceAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFocusedEditable: WeakReference<AccessibilityNodeInfo>? = null

    private var savedClipBeforeTempPaste: ClipData? = null
    private var hasSavedClip = false
    private var restoreClipRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = WeakReference(this)
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val source = runCatching { event.source }.getOrNull()

        // Ignore our own floating overlay bubble/pill/menu, while still allowing typing into our Test Pad activity
        if (source != null) {
            val winType = runCatching { source.window?.type }.getOrNull()
            if (winType == AccessibilityWindowInfo.TYPE_SYSTEM ||
                winType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
                winType == AccessibilityWindowInfo.TYPE_INPUT_METHOD
            ) {
                return
            }
            if (isEditableCandidate(source)) {
                lastFocusedEditable = WeakReference(source)
                return
            }
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
            ) {
                val nested = findEditableInTree(source, preferFocused = true, depth = 0)
                if (nested != null) {
                    lastFocusedEditable = WeakReference(nested)
                    return
                }
            }
        }

        val activeFocus = runCatching { rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (activeFocus != null && isEditableCandidate(activeFocus)) {
            lastFocusedEditable = WeakReference(activeFocus)
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val found = runCatching { rootInActiveWindow?.let { findEditableInTree(it, preferFocused = true) } }.getOrNull()
            if (found != null) {
                lastFocusedEditable = WeakReference(found)
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        restoreClipRunnable?.let { mainHandler.removeCallbacks(it) }
        if (hasSavedClip) {
            restoreClipboardNow()
        }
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

        val rawText = target.text?.toString().orEmpty()
        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            target.hintText?.toString().orEmpty()
        } else {
            ""
        }
        val existing = if (target.isShowingHintText || (hintText.isNotEmpty() && rawText == hintText)) {
            ""
        } else {
            rawText
        }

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

        // 1. Primary path: try target node (and up to 2 parents for WebView/custom wrappers)
        if (trySetTextOrPaste(target, before, insertion, after)) {
            lastFocusedEditable = WeakReference(target)
            return true
        }

        // Try parent wrapper nodes (common in WebView, Compose, React Native, Google Docs)
        var parentNode = runCatching { target.parent }.getOrNull()
        var hops = 0
        while (parentNode != null && hops < 2) {
            if (trySetTextOrPaste(parentNode, before, insertion, after)) {
                lastFocusedEditable = WeakReference(parentNode)
                return true
            }
            parentNode = runCatching { parentNode.parent }.getOrNull()
            hops++
        }

        // 3. Final retry: request input focus and try ACTION_SET_TEXT once more
        if (runCatching { target.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }.getOrDefault(false)) {
            val updated = before + insertion + after
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
            }
            if (runCatching { target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)) {
                lastFocusedEditable = WeakReference(target)
                return true
            }
        }

        return false
    }

    private fun trySetTextOrPaste(
        node: AccessibilityNodeInfo,
        before: String,
        insertion: String,
        after: String,
    ): Boolean {
        val actions = runCatching { node.actionList }.getOrDefault(emptyList())
        val supportsSetText = actions.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
        val supportsPaste = actions.any { it.id == AccessibilityNodeInfo.ACTION_PASTE }

        // Primary path: ACTION_SET_TEXT (zero clipboard interaction)
        if (supportsSetText || !supportsPaste) {
            val updated = before + insertion + after
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
            }
            val setOk = runCatching {
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }.getOrDefault(false)

            if (setOk) {
                val newCursor = (before + insertion).length
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
                }
                runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs) }
                return true
            }
        }

        // Fallback for rich/WebView/custom editors that reject ACTION_SET_TEXT (never touch password fields)
        if (!runCatching { node.isPassword }.getOrDefault(false)) {
            if (pasteWithClipboardRestore(node, insertion)) {
                return true
            }
        }
        return false
    }

    private fun pasteWithClipboardRestore(target: AccessibilityNodeInfo, text: String): Boolean {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        return try {
            restoreClipRunnable?.let { mainHandler.removeCallbacks(it) }
            if (!hasSavedClip) {
                savedClipBeforeTempPaste = runCatching { cm.primaryClip }.getOrNull()
                hasSavedClip = true
            }
            cm.setPrimaryClip(ClipData.newPlainText("Kotha Bubble", text))
            val pasted = runCatching {
                target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }.getOrDefault(false)

            val delayMs = if (pasted) 280L else 0L
            val r = Runnable { restoreClipboardNow() }
            restoreClipRunnable = r
            if (delayMs > 0L) {
                mainHandler.postDelayed(r, delayMs)
            } else {
                r.run()
            }
            pasted
        } catch (_: Exception) {
            restoreClipboardNow()
            false
        }
    }

    private fun restoreClipboardNow() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val prev = savedClipBeforeTempPaste
        hasSavedClip = false
        savedClipBeforeTempPaste = null
        restoreClipRunnable = null
        if (cm == null) return
        runCatching {
            if (prev != null) {
                cm.setPrimaryClip(prev)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    private fun findEditableTarget(): AccessibilityNodeInfo? {
        val isKeyboardOpen = runCatching {
            windows.orEmpty().any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrDefault(false)

        // 1. Currently focused input in active window (accept even custom non-editable nodes when keyboard is open)
        runCatching { rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.let { node ->
            if (isEditableCandidate(node) || (isKeyboardOpen && runCatching { node.isEnabled }.getOrDefault(false))) {
                return node
            }
        }

        // 2. Currently focused input across interactive app windows (skip keyboard & floating overlay windows)
        val appWindows = runCatching {
            windows.orEmpty()
                .filter {
                    it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        it.type != AccessibilityWindowInfo.TYPE_SYSTEM &&
                        it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                }
                .sortedByDescending { (if (it.isActive) 2 else 0) + (if (it.isFocused) 1 else 0) }
        }.getOrDefault(emptyList())

        for (window in appWindows) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            val focused = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
            if (focused != null && (isEditableCandidate(focused) || (isKeyboardOpen && runCatching { focused.isEnabled }.getOrDefault(false)))) {
                return focused
            }
        }

        // 3. Cached last-focused editable node if still alive and visible
        val cached = lastFocusedEditable?.get()
        if (cached != null &&
            runCatching { cached.refresh() }.getOrDefault(false) &&
            isEditableCandidate(cached) &&
            runCatching { cached.isVisibleToUser }.getOrDefault(false)
        ) {
            return cached
        }

        // 4. Recursive search for a focused editable field (helps Compose/WebView/Flutter/chat apps)
        runCatching { rootInActiveWindow }.getOrNull()?.let { root ->
            findEditableInTree(root, preferFocused = true)?.let { return it }
        }
        for (window in appWindows) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            findEditableInTree(root, preferFocused = true)?.let { return it }
        }

        // 5. Fallback: any visible enabled editable field in the active window or top app window
        runCatching { rootInActiveWindow }.getOrNull()?.let { root ->
            findEditableInTree(root, preferFocused = false)?.let { return it }
        }
        for (window in appWindows) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            findEditableInTree(root, preferFocused = false)?.let { return it }
        }

        return null
    }

    private fun isEditableCandidate(node: AccessibilityNodeInfo): Boolean {
        if (!runCatching { node.isEnabled }.getOrDefault(false)) return false
        if (runCatching { node.isEditable }.getOrDefault(false)) return true
        if (runCatching { node.inputType != 0 }.getOrDefault(false)) return true
        val actions = runCatching { node.actionList }.getOrDefault(emptyList())
        if (actions.any {
                it.id == AccessibilityNodeInfo.ACTION_SET_TEXT ||
                    it.id == AccessibilityNodeInfo.ACTION_PASTE
            }
        ) {
            return true
        }
        val cls = runCatching { node.className?.toString().orEmpty() }.getOrDefault("")
        return cls.contains("EditText", ignoreCase = true) ||
            cls.contains("TextInput", ignoreCase = true)
    }

    private fun findEditableInTree(
        node: AccessibilityNodeInfo?,
        preferFocused: Boolean,
        depth: Int = 0,
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 22) return null
        val isVisible = runCatching { node.isVisibleToUser }.getOrDefault(false)
        if (isVisible && isEditableCandidate(node)) {
            if (!preferFocused || runCatching { node.isFocused }.getOrDefault(false)) return node
        }
        val childCount = runCatching { node.childCount }.getOrDefault(0)
        for (i in 0 until childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull()
            val found = findEditableInTree(child, preferFocused, depth + 1)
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
