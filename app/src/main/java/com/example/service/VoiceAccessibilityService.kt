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
 * Inserts dictated Bengali and English text directly into whichever input box currently holds
 * the cursor — even while another keyboard (Gboard, Ridmik, Samsung, etc.) is open — without
 * needing the Voice Bridge IME enabled.
 *
 * Strategy:
 * 1. Collect an ordered, deduplicated list of candidate nodes (preferring live FOCUS_INPUT
 *    editable nodes, nodes with an active cursor selection, cached last-focused editable,
 *    and visible editable nodes across all app windows).
 * 2. Never stop early on a non-editable container (like WebView/FrameLayout/AndroidComposeView);
 *    descend into its editable children first.
 * 3. Compute insertion text per candidate node (respecting hint text and cursor position).
 * 4. Try ACTION_SET_TEXT first (zero clipboard access). If rejected, fall back to ACTION_PASTE
 *    on non-password fields while saving and restoring the user's previous clipboard content.
 */
class VoiceAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFocusedEditable: WeakReference<AccessibilityNodeInfo>? = null

    private var savedClipBeforeTempPaste: ClipData? = null
    private var lastTempPasteText: String? = null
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

        // Ignore our own floating overlay bubble/pill/menu and soft keyboard windows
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
                event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
            ) {
                val nested = findEditableInTree(source, preferCursorOrFocus = true)
                if (nested != null) {
                    lastFocusedEditable = WeakReference(nested)
                    return
                }
            }
        }

        val activeFocus = runCatching { rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (activeFocus != null) {
            if (isEditableCandidate(activeFocus)) {
                lastFocusedEditable = WeakReference(activeFocus)
                return
            }
            val nested = findEditableInTree(activeFocus, preferCursorOrFocus = true)
                ?: findEditableInTree(activeFocus, preferCursorOrFocus = false)
            if (nested != null) {
                lastFocusedEditable = WeakReference(nested)
                return
            }
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val found = runCatching {
                rootInActiveWindow?.let {
                    findEditableInTree(it, preferCursorOrFocus = true)
                        ?: findEditableInTree(it, preferCursorOrFocus = false)
                }
            }.getOrNull()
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

        val candidates = findEditableCandidates()
        if (candidates.isEmpty()) return false

        for (candidate in candidates) {
            if (tryInsertIntoNode(candidate, cleaned)) {
                lastFocusedEditable = WeakReference(candidate)
                return true
            }

            // For WebView / custom wrappers, try up to 2 ancestor nodes as well
            var parentNode = runCatching { candidate.parent }.getOrNull()
            var hops = 0
            while (parentNode != null && hops < 2) {
                if (tryInsertIntoNode(parentNode, cleaned)) {
                    lastFocusedEditable = WeakReference(parentNode)
                    return true
                }
                parentNode = runCatching { parentNode.parent }.getOrNull()
                hops++
            }
        }

        // Last-ditch retry: ask the top candidate to take focus and retry ACTION_SET_TEXT once
        val top = candidates.first()
        if (runCatching { top.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }.getOrDefault(false)) {
            if (tryInsertIntoNode(top, cleaned)) {
                lastFocusedEditable = WeakReference(top)
                return true
            }
        }

        return false
    }

    private fun tryInsertIntoNode(node: AccessibilityNodeInfo, cleaned: String): Boolean {
        runCatching { node.refresh() }

        val rawText = runCatching { node.text?.toString().orEmpty() }.getOrDefault("")
        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { node.hintText?.toString().orEmpty() }.getOrDefault("")
        } else {
            ""
        }
        val isShowingHint = runCatching { node.isShowingHintText }.getOrDefault(false)
        val existing = if (isShowingHint || (hintText.isNotEmpty() && rawText == hintText)) {
            ""
        } else {
            rawText
        }

        val rawSelStart = runCatching { node.textSelectionStart }.getOrDefault(-1)
        val rawSelEnd = runCatching { node.textSelectionEnd }.getOrDefault(-1)
        val selStart = rawSelStart.takeIf { it in 0..existing.length } ?: existing.length
        val selEnd = rawSelEnd.takeIf { it in selStart..existing.length } ?: selStart

        val before = existing.substring(0, selStart)
        val after = existing.substring(selEnd)
        val needsLeadingSpace = before.isNotEmpty() &&
            !before.last().isWhitespace() &&
            !cleaned.first().isPunctuationMark()
        val needsTrailingSpace = after.isNotEmpty() && !after.first().isWhitespace()

        val insertion = buildString {
            if (needsLeadingSpace) append(' ')
            append(cleaned)
            if (needsTrailingSpace) append(' ')
        }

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
            lastTempPasteText = text
            cm.setPrimaryClip(ClipData.newPlainText("Kotha Bubble", text))
            val pasted = runCatching {
                target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }.getOrDefault(false)

            val delayMs = if (pasted) 450L else 0L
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
        val tempText = lastTempPasteText
        hasSavedClip = false
        savedClipBeforeTempPaste = null
        lastTempPasteText = null
        restoreClipRunnable = null
        if (cm == null) return

        // Only restore if the user didn't intentionally copy something else in the meantime
        val currentText = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (tempText != null && currentText != null && currentText != tempText) {
            return
        }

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

    private fun findEditableCandidates(): List<AccessibilityNodeInfo> {
        val ordered = mutableListOf<AccessibilityNodeInfo>()
        val rawFallbackContainers = mutableListOf<AccessibilityNodeInfo>()

        fun addUnique(node: AccessibilityNodeInfo?, list: MutableList<AccessibilityNodeInfo> = ordered) {
            if (node == null) return
            if (list.none { runCatching { it == node }.getOrDefault(false) }) {
                list.add(node)
            }
        }

        val isKeyboardOpen = runCatching {
            windows.orEmpty().any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrDefault(false)

        val appWindows = runCatching {
            windows.orEmpty()
                .filter {
                    it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        it.type != AccessibilityWindowInfo.TYPE_SYSTEM &&
                        it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                }
                .sortedByDescending { (if (it.isActive) 2 else 0) + (if (it.isFocused) 1 else 0) }
        }.getOrDefault(emptyList())

        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()

        // 1. Live FOCUS_INPUT in active window (descend into children if it's a container!)
        runCatching { activeRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.let { node ->
            if (isEditableCandidate(node)) {
                addUnique(node)
            } else {
                addUnique(findEditableInTree(node, preferCursorOrFocus = true))
                addUnique(findEditableInTree(node, preferCursorOrFocus = false))
                if (isKeyboardOpen && runCatching { node.isEnabled }.getOrDefault(false)) {
                    addUnique(node, rawFallbackContainers)
                }
            }
        }

        // 2. Live FOCUS_INPUT across interactive app windows
        for (window in appWindows) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            val focused = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() ?: continue
            if (isEditableCandidate(focused)) {
                addUnique(focused)
            } else {
                addUnique(findEditableInTree(focused, preferCursorOrFocus = true))
                addUnique(findEditableInTree(focused, preferCursorOrFocus = false))
                if (isKeyboardOpen && runCatching { focused.isEnabled }.getOrDefault(false)) {
                    addUnique(focused, rawFallbackContainers)
                }
            }
        }

        // 3. Cached last-focused editable node if still alive and visible
        val cached = lastFocusedEditable?.get()
        if (cached != null &&
            runCatching { cached.refresh() }.getOrDefault(false) &&
            isEditableCandidate(cached) &&
            runCatching { cached.isVisibleToUser }.getOrDefault(false)
        ) {
            addUnique(cached)
        }

        // 4. Recursive search for any visible editable node with active cursor or focus
        activeRoot?.let { addUnique(findEditableInTree(it, preferCursorOrFocus = true)) }
        for (window in appWindows) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            addUnique(findEditableInTree(root, preferCursorOrFocus = true))
        }

        // 5. Fallback: any visible editable node in active window or top app windows
        activeRoot?.let { addUnique(findEditableInTree(it, preferCursorOrFocus = false)) }
        for (window in appWindows) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            addUnique(findEditableInTree(root, preferCursorOrFocus = false))
        }

        // 6. Very last resort: raw FOCUS_INPUT container when keyboard is visible
        rawFallbackContainers.forEach { addUnique(it) }

        return ordered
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
        preferCursorOrFocus: Boolean,
        depth: Int = 0,
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 24) return null
        val isVisible = runCatching { node.isVisibleToUser }.getOrDefault(false)
        if (isVisible && isEditableCandidate(node)) {
            if (!preferCursorOrFocus) return node
            val isFocused = runCatching { node.isFocused }.getOrDefault(false)
            val hasCursor = runCatching { node.textSelectionStart >= 0 }.getOrDefault(false)
            if (isFocused || hasCursor) return node
        }
        val childCount = runCatching { node.childCount }.getOrDefault(0)
        for (i in 0 until childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull()
            val found = findEditableInTree(child, preferCursorOrFocus, depth + 1)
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
