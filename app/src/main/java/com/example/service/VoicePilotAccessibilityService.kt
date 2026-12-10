package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.safety.SensitiveDataRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface AccessibilityActionOutcome {
    data class Success(val message: String) : AccessibilityActionOutcome
    data class SafetyBlocked(val reason: String) : AccessibilityActionOutcome
    data class Failed(val reason: String) : AccessibilityActionOutcome
}

/**
 * Local AccessibilityService for VoicePilot Local.
 * Supports reading sanitized visible screen nodes, tapping/long-pressing by label,
 * scrolling/swiping via node actions or gestures, typing into non-password fields,
 * clearing fields, pressing enter, and deterministic Instagram/TikTok UI helpers.
 */
class VoicePilotAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank() && pkg != packageName) {
            _activePackageName.value = pkg
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        _isConnected.value = false
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun performRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun readVisibleScreenSummary(): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active window available.")
        val pkg = root.packageName?.toString()
        if (SensitiveDataRedactor.isSensitivePackage(pkg)) {
            return AccessibilityActionOutcome.SafetyBlocked(
                "Screen reading is blocked inside sensitive banking or security apps."
            )
        }
        val labels = mutableListOf<String>()
        collectSafeLabels(root, labels, maxCount = 12)
        return if (labels.isEmpty()) {
            AccessibilityActionOutcome.Success("No labeled controls found on this screen.")
        } else {
            AccessibilityActionOutcome.Success("Visible controls: ${labels.distinct().joinToString(", ")}.")
        }
    }

    fun tapByTextOrDescription(query: String): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active screen available.")
        val target = findMatchingNode(root, query)
            ?: return AccessibilityActionOutcome.Failed("Could not find \"$query\" on screen.")
        if (isSensitiveNode(target, root.packageName?.toString())) {
            return AccessibilityActionOutcome.SafetyBlocked("Blocked interacting with a sensitive field.")
        }
        val clickable = findClickableAncestor(target)
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return AccessibilityActionOutcome.Success("Tapped $query.")
        }
        val rect = Rect()
        target.getBoundsInScreen(rect)
        return if (!rect.isEmpty && dispatchTapAt(rect.centerX().toFloat(), rect.centerY().toFloat())) {
            AccessibilityActionOutcome.Success("Tapped $query.")
        } else {
            AccessibilityActionOutcome.Failed("Could not tap \"$query\".")
        }
    }

    fun longPressByTextOrDescription(query: String): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active screen available.")
        val target = findMatchingNode(root, query)
            ?: return AccessibilityActionOutcome.Failed("Could not find \"$query\" on screen.")
        if (isSensitiveNode(target, root.packageName?.toString())) {
            return AccessibilityActionOutcome.SafetyBlocked("Blocked interacting with a sensitive field.")
        }
        val longClickable = findLongClickableAncestor(target)
        return if (longClickable != null && longClickable.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
            AccessibilityActionOutcome.Success("Long-pressed $query.")
        } else {
            AccessibilityActionOutcome.Failed("Could not long-press \"$query\".")
        }
    }

    fun scroll(direction: String, count: Int = 1): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active screen available.")
        val steps = count.coerceIn(1, 5)
        val scrollable = findScrollableNode(root)
        var performed = false

        for (i in 0 until steps) {
            val actionSuccess = when (direction) {
                "down" -> {
                    scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true ||
                        dispatchSwipeGesture(upward = true)
                }
                "up" -> {
                    scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true ||
                        dispatchSwipeGesture(upward = false)
                }
                "left" -> dispatchHorizontalSwipe(leftward = false)
                "right" -> dispatchHorizontalSwipe(leftward = true)
                else -> false
            }
            if (actionSuccess) performed = true
        }
        return if (performed) {
            AccessibilityActionOutcome.Success("Scrolled $direction.")
        } else {
            AccessibilityActionOutcome.Failed("Unable to scroll $direction here.")
        }
    }

    fun swipeFeed(next: Boolean, count: Int = 1): AccessibilityActionOutcome {
        val steps = count.coerceIn(1, 5)
        var ok = false
        for (i in 0 until steps) {
            if (dispatchSwipeGesture(upward = next)) ok = true
        }
        return if (ok) {
            AccessibilityActionOutcome.Success(if (next) "Next video." else "Previous video.")
        } else {
            AccessibilityActionOutcome.Failed("Unable to swipe video feed.")
        }
    }

    fun tapScreenCenter(): AccessibilityActionOutcome {
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val cy = metrics.heightPixels * 0.45f
        return if (dispatchTapAt(cx, cy)) {
            AccessibilityActionOutcome.Success("Toggled playback.")
        } else {
            AccessibilityActionOutcome.Failed("Could not tap video.")
        }
    }

    fun typeTextSafely(text: String): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active window available.")
        val pkg = root.packageName?.toString()
        if (SensitiveDataRedactor.isSensitivePackage(pkg)) {
            return AccessibilityActionOutcome.SafetyBlocked(
                "Typing blocked inside banking, payment, or security apps."
            )
        }
        val editable = findEditableNode(root)
            ?: return AccessibilityActionOutcome.Failed("No editable text field found on screen.")

        if (isSensitiveNode(editable, pkg)) {
            return AccessibilityActionOutcome.SafetyBlocked(
                "Refused to type into a password, payment, or security field."
            )
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            AccessibilityActionOutcome.Success("Typed text.")
        } else {
            AccessibilityActionOutcome.Failed("Could not insert text into the active field.")
        }
    }

    fun clearActiveTextSafely(): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active window available.")
        val pkg = root.packageName?.toString()
        val editable = findEditableNode(root)
            ?: return AccessibilityActionOutcome.Failed("No editable text field found.")
        if (isSensitiveNode(editable, pkg)) {
            return AccessibilityActionOutcome.SafetyBlocked("Refused to modify a sensitive field.")
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            AccessibilityActionOutcome.Success("Cleared text field.")
        } else {
            AccessibilityActionOutcome.Failed("Unable to clear text field.")
        }
    }

    fun pressEnter(): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active window available.")
        val editable = findEditableNode(root)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && editable != null) {
            val ok = editable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (ok) return AccessibilityActionOutcome.Success("Pressed enter.")
        }
        // Deterministic fallback: tap visible Search / Go / Send / Done button if non-destructive
        for (label in listOf("Search", "Go", "Done", "Next")) {
            val btn = findMatchingNode(root, label)
            if (btn != null) {
                val clickable = findClickableAncestor(btn)
                if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
                    return AccessibilityActionOutcome.Success("Submitted.")
                }
            }
        }
        return AccessibilityActionOutcome.Failed("Enter action unavailable on this field.")
    }

    /**
     * Instagram deterministic helper: open search tab, focus search box, and type query.
     */
    fun instagramSearch(query: String): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("Open Instagram first.")
        // Try tapping Search tab if input not already visible
        if (findEditableNode(root) == null) {
            val searchTab = findMatchingNode(root, "Search and explore")
                ?: findMatchingNode(root, "Search")
            findClickableAncestor(searchTab)?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        val refreshed = rootInActiveWindow ?: root
        val edit = findEditableNode(refreshed)
        if (edit != null) {
            val typed = typeTextSafely(query)
            if (typed is AccessibilityActionOutcome.Success) {
                pressEnter()
                return AccessibilityActionOutcome.Success("Searched for $query on Instagram.")
            }
            return typed
        }
        return AccessibilityActionOutcome.Failed("Could not locate Instagram search input. Tap Search and try again.")
    }

    fun instagramOpenLatestPost(): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active screen.")
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectNodes(root) { node ->
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            (desc.contains("photo by") || desc.contains("reel by") || desc.contains("video by") || desc.contains("row 1, column 1")) &&
                node.isClickable
        }.let { candidates.addAll(it) }

        val target = candidates.firstOrNull()
            ?: return AccessibilityActionOutcome.Failed("Could not find a recent post thumbnail on screen.")
        return if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            AccessibilityActionOutcome.Success("Opened latest post.")
        } else {
            AccessibilityActionOutcome.Failed("Could not open latest post.")
        }
    }

    fun openCommentsDrawer(): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active screen.")
        val commentBtn = findMatchingNode(root, "Comment")
            ?: findMatchingNode(root, "Comments")
            ?: findMatchingNode(root, "Read or add comments")
            ?: return AccessibilityActionOutcome.Failed("Comments button not found on screen.")
        val clickable = findClickableAncestor(commentBtn)
        return if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            AccessibilityActionOutcome.Success("Opened comments.")
        } else {
            AccessibilityActionOutcome.Failed("Could not open comments.")
        }
    }

    fun draftCommentWithoutPosting(commentText: String): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active screen.")
        if (findEditableNode(root) == null) {
            val commentEntry = findMatchingNode(root, "Add a comment")
                ?: findMatchingNode(root, "Comment")
            findClickableAncestor(commentEntry)?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return typeTextSafely(commentText)
    }

    fun tapConfirmedPostOrSend(): AccessibilityActionOutcome {
        val root = rootInActiveWindow
            ?: return AccessibilityActionOutcome.Failed("No active window.")
        for (keyword in listOf("Post", "Send")) {
            val node = findMatchingNode(root, keyword, exactFirst = true)
            if (node != null) {
                val clickable = findClickableAncestor(node)
                if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
                    return AccessibilityActionOutcome.Success(
                        if (keyword == "Post") "Posted." else "Sent."
                    )
                }
            }
        }
        return AccessibilityActionOutcome.Failed("Could not find Post or Send button on screen.")
    }

    private fun dispatchSwipeGesture(upward: Boolean): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val startY = if (upward) metrics.heightPixels * 0.72f else metrics.heightPixels * 0.30f
        val endY = if (upward) metrics.heightPixels * 0.25f else metrics.heightPixels * 0.75f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 260)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun dispatchHorizontalSwipe(leftward: Boolean): Boolean {
        val metrics = resources.displayMetrics
        val y = metrics.heightPixels * 0.5f
        val startX = if (leftward) metrics.widthPixels * 0.80f else metrics.widthPixels * 0.20f
        val endX = if (leftward) metrics.widthPixels * 0.20f else metrics.widthPixels * 0.80f
        val path = Path().apply {
            moveTo(startX, y)
            lineTo(endX, y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 240)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun dispatchTapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun isSensitiveNode(node: AccessibilityNodeInfo, pkg: String?): Boolean {
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null
        return SensitiveDataRedactor.isSensitiveFieldMetadata(
            isPasswordNode = node.isPassword,
            packageName = pkg,
            viewId = node.viewIdResourceName,
            hint = hint,
            contentDesc = node.contentDescription?.toString()
        )
    }

    private fun collectSafeLabels(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        maxCount: Int
    ) {
        if (node == null || out.size >= maxCount) return
        if (!node.isPassword) {
            val rawLabel = node.text?.toString()?.takeIf { it.isNotBlank() }
                ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            if (rawLabel != null && (node.isClickable || node.isEditable)) {
                val safe = SensitiveDataRedactor.sanitizeUntrustedDisplayText(rawLabel, 40)
                if (safe.isNotEmpty()) out.add(safe)
            }
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxCount) break
            collectSafeLabels(node.getChild(i), out, maxCount)
        }
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo,
        query: String,
        exactFirst: Boolean = true
    ): AccessibilityNodeInfo? {
        val q = query.lowercase().trim()
        val all = collectNodes(root) { !it.isPassword }
        if (exactFirst) {
            all.firstOrNull { node ->
                node.text?.toString()?.lowercase()?.trim() == q ||
                    node.contentDescription?.toString()?.lowercase()?.trim() == q
            }?.let { return it }
        }
        return all.firstOrNull { node ->
            val t = node.text?.toString()?.lowercase().orEmpty()
            val d = node.contentDescription?.toString()?.lowercase().orEmpty()
            t.contains(q) || d.contains(q)
        }
    }

    private fun findScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return collectNodes(root) { it.isScrollable }.firstOrNull()
    }

    private fun findEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val focused = collectNodes(root) { it.isEditable && it.isFocused }.firstOrNull()
        if (focused != null) return focused
        return collectNodes(root) { it.isEditable }.firstOrNull()
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return node
    }

    private fun findLongClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isLongClickable) return cur
            cur = cur.parent
            depth++
        }
        return node
    }

    private fun collectNodes(
        root: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun dfs(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (predicate(node)) result.add(node)
            for (i in 0 until node.childCount) {
                dfs(node.getChild(i))
            }
        }
        dfs(root)
        return result
    }

    companion object {
        @Volatile
        var instance: VoicePilotAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activePackageName = MutableStateFlow<String?>(null)
        val activePackageName: StateFlow<String?> = _activePackageName.asStateFlow()
    }
}
