package com.factcheck.overlay

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * The overlay: a bubble in Messenger/WhatsApp, a "Fact-check" chip after a long-press,
 * and a bottom sheet for picking messages and showing results.
 *
 * It only reads the screen when you tap the bubble or the chip. Window events are used
 * just to know whether a supported chat app is in front.
 */
class FactCheckService : AccessibilityService() {

    private data class Action(val label: String, val primary: Boolean = false, val run: () -> Unit)

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())

    private var bubble: View? = null
    private var chip: View? = null
    private var panel: View? = null

    private var inTarget = false
    private var lastStatePkg: String? = null
    private var checkGen = 0
    private var lastResult: CheckResult? = null
    private val recentEvents = ArrayDeque<String>()
    private val hideChipTask = Runnable { removeChip() }

    private val recheckTask = Runnable { updateTargetState() }

    // While a chat app is in front, re-check now and then, in case an event was missed.
    private val watchTask = object : Runnable {
        override fun run() {
            if (!inTarget) return
            updateTargetState()
            main.postDelayed(this, 2000)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        instance = this
        status = "Service running, waiting for Messenger"
        // Second trigger: Android's own accessibility button / shortcut opens the picker.
        try {
            accessibilityButtonController.registerAccessibilityButtonCallback(
                object : AccessibilityButtonController.AccessibilityButtonCallback() {
                    override fun onClicked(controller: AccessibilityButtonController) {
                        log("Accessibility button tapped")
                        openPicker()
                    }
                }
            )
        } catch (e: Exception) {
            lastError = "Accessibility button: ${e.message}"
        }
        log("Service connected")
        updateTargetState()
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        removeAll()
        main.removeCallbacksAndMessages(null)
        instance = null
        status = "Service not running"
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeAll()
        main.removeCallbacksAndMessages(null)
        instance = null
        status = "Service not running"
        super.onDestroy()
    }

    private fun targets(): Set<String> =
        if (Prefs.whatsapp(this)) setOf(MESSENGER, WHATSAPP) else setOf(MESSENGER)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString()
        try {
            when (e.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    if (pkg != null && !isIgnoredPackage(pkg)) {
                        if (pkg != lastStatePkg) log("Front app: $pkg (${e.className?.toString()?.substringAfterLast('.') ?: "?"})")
                        lastStatePkg = pkg
                        lastPackage = pkg
                    }
                    updateTargetState()
                    // Window info can lag behind the event: check again shortly.
                    main.removeCallbacks(recheckTask)
                    main.postDelayed(recheckTask, 600)
                }

                AccessibilityEvent.TYPE_WINDOWS_CHANGED -> updateTargetState()

                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ->
                    if (pkg != null && targets().contains(pkg)) onLongPress(e)
            }
            if (pkg != null && targets().contains(pkg) && Prefs.debug(this)) logEvent(e)
        } catch (t: Throwable) {
            log("Error handling event: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** Windows that never mean "the user left the chat": system UI, keyboards, ourselves. */
    private fun isIgnoredPackage(pkg: String): Boolean {
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return true
        val p = pkg.lowercase()
        return p.contains("inputmethod") || p.contains("keyboard") || p.contains("honeyboard") ||
            p.contains("swiftkey") || p.contains("gboard")
    }

    /** Called by the app's settings screen when the bubble switch changes. */
    fun refresh() {
        if (!Prefs.bubble(this)) removeBubble()
        updateTargetState()
    }

    // ---------------------------------------------------------------- foreground tracking

    /** Package of the app window the user is using, or null if it can't be told right now. */
    private fun activeAppPackage(): String? = try {
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val active = apps.firstOrNull { it.isActive || it.isFocused }
        active?.root?.packageName?.toString()
    } catch (e: Exception) {
        null
    }

    /**
     * A chat app counts as "in front" if either signal says so: the last app that opened a window,
     * or the active app window. The bubble is hidden only when both say another app.
     */
    private fun updateTargetState() {
        val eventSays = lastStatePkg?.let { targets().contains(it) } ?: false
        val activePkg = activeAppPackage()
        val windowSays = activePkg != null && targets().contains(activePkg)
        val showing = (eventSays || windowSays) && activePkg != packageName
        if (showing != inTarget) {
            inTarget = showing
            log(if (showing) "Chat app in front (last app: $lastStatePkg, active window: $activePkg)"
                else "Left chat app (last app: $lastStatePkg, active window: $activePkg)")
            if (showing) {
                main.removeCallbacks(watchTask)
                main.postDelayed(watchTask, 2000)
            } else {
                removeBubble()
                removeChip()
                removePanel()
            }
        }
        if (showing && Prefs.bubble(this) && bubble == null) showBubble()
        if (!Prefs.bubble(this)) removeBubble()
        status = when {
            !showing -> "Service running, waiting for Messenger"
            bubble != null -> "Bubble showing in ${if (lastPackage == WHATSAPP) "WhatsApp" else "Messenger"}"
            !Prefs.bubble(this) -> "In a chat app; bubble is switched off"
            else -> "In a chat app, but the bubble couldn't be drawn"
        }
    }

    // ---------------------------------------------------------------- overlay windows

    private fun params(w: Int, h: Int, gravity: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { this.gravity = gravity }

    private fun addOverlay(v: View, p: WindowManager.LayoutParams): Boolean = try {
        wm.addView(v, p)
        true
    } catch (e: Exception) {
        lastError = "Overlay: ${e.javaClass.simpleName}: ${e.message}"
        log(lastError ?: "Overlay error")
        false
    }

    private fun removeOverlay(v: View?) {
        if (v == null) return
        try {
            wm.removeView(v)
        } catch (e: Exception) {
        }
    }

    private fun removeBubble() {
        if (bubble != null) log("Bubble hidden")
        removeOverlay(bubble)
        bubble = null
    }

    private fun removeChip() {
        main.removeCallbacks(hideChipTask)
        removeOverlay(chip)
        chip = null
    }

    private fun removePanel() {
        if (panel != null) log("Panel closed")
        removeOverlay(panel)
        panel = null
    }

    private fun removeAll() {
        removeBubble()
        removeChip()
        removePanel()
    }

    // ---------------------------------------------------------------- bubble

    private fun showBubble() {
        if (bubble != null || !::wm.isInitialized) return
        val size = Ui.dp(this, 48)
        val v = TextView(this).apply {
            text = "✓"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Ui.ACCENT)
            }
            alpha = 0.9f
            contentDescription = "Fact-check messages on screen"
        }
        val p = params(size, size, Gravity.TOP or Gravity.END)
        p.x = Ui.dp(this, 4)
        val saved = Prefs.bubbleY(this)
        p.y = if (saved >= 0) saved else resources.displayMetrics.heightPixels / 3
        attachDrag(v, p)
        if (addOverlay(v, p)) {
            bubble = v
            log("Bubble shown")
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(v: View, p: WindowManager.LayoutParams) {
        var downY = 0f
        var startY = 0
        var moved = false
        val slop = Ui.dp(this, 8)
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    startY = p.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dy) > slop) moved = true
                    if (moved) {
                        p.y = maxOf(0, startY + dy)
                        try {
                            wm.updateViewLayout(view, p)
                        } catch (e: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) Prefs.setBubbleY(this, p.y) else openPicker()
                    true
                }
                else -> false
            }
        }
    }

    // ---------------------------------------------------------------- long-press chip

    private fun onLongPress(e: AccessibilityEvent) {
        var text = e.source?.let { ScreenReader.textOf(it) } ?: ""
        if (text.isBlank()) text = e.text.joinToString(" ").trim()
        if (text.isBlank()) text = e.contentDescription?.toString()?.trim() ?: ""
        if (text.length < 8) return
        showChip(text)
    }

    private fun showChip(text: String) {
        removeChip()
        val d = { v: Int -> Ui.dp(this, v) }
        val label = Ui.text(this, "✓  Fact-check this message", 14f, Color.WHITE, bold = true)
        val preview = Ui.text(this, text.replace('\n', ' '), 12f, 0xFFDDDDDD.toInt()).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val v = Ui.vertical(this).apply {
            background = Ui.rounded(Ui.INK, d(22).toFloat())
            setPadding(d(18), d(10), d(18), d(10))
            addView(label)
            addView(preview, LinearLayout.LayoutParams(d(240), Ui.WRAP))
            setOnClickListener {
                removeChip()
                runCheck(listOf(text))
            }
        }
        val p = params(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        p.y = d(110)
        if (addOverlay(v, p)) {
            chip = v
            main.postDelayed(hideChipTask, 6000)
        }
    }

    // ---------------------------------------------------------------- bottom sheet

    private fun showPanel(title: String, actions: List<Action>, fill: (LinearLayout) -> Unit) {
        removePanel()
        if (!::wm.isInitialized) return
        val d = { v: Int -> Ui.dp(this, v) }
        val maxH = (resources.displayMetrics.heightPixels * 0.72).toInt()

        val sheet = MaxHeightLayout(this, maxH).apply {
            background = GradientDrawable().apply {
                setColor(Ui.SHEET)
                val r = d(22).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(d(1), Ui.LINE)
            }
            elevation = d(12).toFloat()
            setPadding(d(16), d(14), d(16), d(28))
            isClickable = true // swallow taps so they don't reach the chat underneath
        }

        val header = Ui.horizontal(this)
        header.addView(Ui.text(this, title, 17f, Ui.INK, bold = true), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val close = Ui.text(this, "✕", 20f, Ui.MUTED).apply {
            setPadding(d(12), d(4), d(4), d(4))
            setOnClickListener {
                checkGen++
                removePanel()
            }
        }
        header.addView(close)
        sheet.addView(header, Ui.lp(Ui.MATCH, Ui.WRAP))

        if (actions.isNotEmpty()) {
            val row = Ui.horizontal(this)
            for (a in actions) row.addView(Ui.button(this, a.label, a.primary, a.run), Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
            val hs = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            }
            sheet.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(10)))
        }

        val content = Ui.vertical(this).apply { setPadding(0, d(6), 0, d(6)) }
        fill(content)
        val scroll = ScrollView(this).apply { addView(content) }
        sheet.addView(scroll, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))

        val p = params(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM)
        if (addOverlay(sheet, p)) panel = sheet
        log("Panel shown: $title")
    }

    private fun showMessage(title: String, message: String, extra: List<Action> = emptyList()) {
        showPanel(title, extra) { it.addView(Ui.text(this, message, 15f, Ui.INK)) }
    }

    private fun openPicker() {
        try {
            openPickerInner()
        } catch (t: Throwable) {
            log("Picker error: ${t.javaClass.simpleName}: ${t.message}")
            showMessage("Something went wrong", "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun openPickerInner() {
        removeChip()
        var root = ScreenReader.findTargetRoot(this, targets())
        if (root == null && lastStatePkg?.let { targets().contains(it) } == true) root = rootInActiveWindow
        log("Picker opened: reading ${root?.packageName ?: "nothing (no chat app found)"}; active window ${activeAppPackage()}")
        if (root == null) {
            showMessage("Nothing to read here", "Open a Messenger chat, then tap the ✓ bubble again.")
            return
        }
        val messages = ScreenReader.collectMessages(root)
        log("Picker found ${messages.size} message(s)")
        val selected = sortedSetOf<Int>()
        val d = { v: Int -> Ui.dp(this, v) }

        val actions = mutableListOf<Action>()
        if (messages.isNotEmpty()) {
            actions.add(Action("Check selected", primary = true) {
                if (selected.isEmpty()) {
                    Toast.makeText(this, "Tap messages to select them first", Toast.LENGTH_SHORT).show()
                } else {
                    runCheck(selected.map { messages[it] })
                }
            })
            actions.add(Action("Check all") { runCheck(messages) })
        }
        lastResult?.let { r -> actions.add(Action("Last result") { showResult(r) }) }
        if (Prefs.debug(this) || messages.isEmpty()) actions.add(Action("Debug") { showDebug() })

        val title = if (messages.isEmpty()) "No messages found" else "Tap messages to check"
        showPanel(title, actions) { list ->
            if (messages.isEmpty()) {
                list.addView(
                    Ui.text(
                        this,
                        "I couldn't find any messages on this screen. Tap Debug to see what the app exposes, " +
                            "then use Copy all and send it to whoever is helping you tune the reader.",
                        14f, Ui.INK
                    )
                )
                return@showPanel
            }
            messages.forEachIndexed { i, msg ->
                val card = Ui.text(this, msg, 14f, Ui.INK).apply {
                    maxLines = 6
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(d(12), d(10), d(12), d(10))
                    background = Ui.rounded(Ui.CARD, d(12).toFloat(), Ui.LINE, d(1))
                }
                card.setOnClickListener {
                    if (selected.contains(i)) {
                        selected.remove(i)
                        card.background = Ui.rounded(Ui.CARD, d(12).toFloat(), Ui.LINE, d(1))
                    } else {
                        selected.add(i)
                        card.background = Ui.rounded(Ui.ACCENT_SOFT, d(12).toFloat(), Ui.ACCENT, d(2))
                    }
                }
                list.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
            }
        }
    }

    private fun showDebug() {
        val root = ScreenReader.findTargetRoot(this, targets())
        val dump = StringBuilder()
        dump.append("Fact Check debug · ").append(android.os.Build.MODEL).append(" · Android ")
            .append(android.os.Build.VERSION.RELEASE).append('\n')
        dump.append("Package: ").append(root?.packageName ?: "(no supported app in front)").append("\n\n")
        dump.append("== Messages the reader found ==\n")
        if (root != null) {
            val found = ScreenReader.collectMessages(root)
            if (found.isEmpty()) dump.append("(none)\n")
            found.forEachIndexed { i, m -> dump.append(i + 1).append(". ").append(m.replace('\n', ' ').take(200)).append('\n') }
            dump.append("\n== Screen tree ==\n").append(ScreenReader.debugDump(root))
        }
        dump.append("\n== Recent events ==\n")
        if (recentEvents.isEmpty()) dump.append("(none yet: long-press a message, then open Debug again)\n")
        for (ev in recentEvents) dump.append(ev).append('\n')
        val text = dump.toString()

        showPanel("Debug: what the app can read", listOf(Action("Copy all", primary = true) { copy(text, "Debug info copied") })) {
            it.addView(Ui.text(this, text, 11f, Ui.INK).apply { typeface = Typeface.MONOSPACE })
        }
    }

    private fun logEvent(e: AccessibilityEvent) {
        val type = AccessibilityEvent.eventTypeToString(e.eventType)
        val cls = e.className?.toString()?.substringAfterLast('.') ?: "?"
        val txt = e.text.joinToString(" ").replace('\n', ' ').take(80)
        recentEvents.addLast("$type · $cls · $txt")
        while (recentEvents.size > 15) recentEvents.removeFirst()
    }

    // ---------------------------------------------------------------- checking

    private fun runCheck(texts: List<String>) {
        val gen = ++checkGen
        showLoading()
        val appCtx = applicationContext
        Thread {
            val outcome: Any = try {
                ClaudeClient.check(appCtx, texts, emptyList())
            } catch (e: FactCheckException) {
                e
            } catch (e: Exception) {
                FactCheckException("Couldn't reach the API (${e.message ?: e.javaClass.simpleName}). Check your connection.")
            }
            main.post {
                if (gen != checkGen) return@post
                when (outcome) {
                    is CheckResult -> {
                        lastResult = outcome
                        if (inTarget) {
                            showResult(outcome)
                        } else {
                            Toast.makeText(this, "Fact-check ready: tap the ✓ bubble, then Last result", Toast.LENGTH_LONG).show()
                        }
                    }
                    is Exception -> if (inTarget) {
                        showMessage("Check failed", outcome.message ?: "Unknown error")
                    } else {
                        Toast.makeText(this, outcome.message ?: "Check failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun showLoading() {
        val d = { v: Int -> Ui.dp(this, v) }
        showPanel("Checking…", listOf(Action("Cancel") {
            checkGen++
            removePanel()
        })) { list ->
            val row = Ui.horizontal(this)
            row.addView(ProgressBar(this), LinearLayout.LayoutParams(d(32), d(32)))
            row.addView(
                Ui.text(this, "Searching the web and weighing the sources. This usually takes 5–20 seconds.", 14f, Ui.MUTED),
                LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { marginStart = d(12) }
            )
            list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(6)))
        }
    }

    private fun showResult(r: CheckResult) {
        val actions = listOf(
            Action("Copy") { copy(ResultRenderer.asPlainText(r), "Result copied") },
            Action("Check other messages") { openPicker() }
        )
        showPanel("Fact-check", actions) { list ->
            ResultRenderer.render(this, r, list) { url -> openUrl(url) }
        }
    }

    // ---------------------------------------------------------------- utilities

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copy(text: String, toast: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Fact check", text))
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val MESSENGER = "com.facebook.orca"
        const val WHATSAPP = "com.whatsapp"

        @Volatile
        var instance: FactCheckService? = null

        // Diagnostics shown on the app's main screen (package names only, never message content).
        @Volatile
        var status: String = "Service not running"

        @Volatile
        var lastPackage: String = "(none yet)"

        @Volatile
        var lastError: String? = null

        private val logLines = ArrayDeque<String>()

        /** Diagnostic log: app package names and what the overlay did. Never message content. */
        fun log(line: String) {
            val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
            synchronized(logLines) {
                logLines.addLast("$time  $line")
                while (logLines.size > 60) logLines.removeFirst()
            }
        }

        fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }
    }
}
