package com.factcheck.overlay

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Setup screen: API key, overlay status, options, and a test check. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var diag: TextView
    private lateinit var testArea: LinearLayout
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = { v: Int -> Ui.dp(this, v) }

        val page = Ui.vertical(this).apply { setPadding(d(20), d(28), d(20), d(40)) }
        page.addView(Ui.text(this, "Fact Check", 26f, Ui.INK, bold = true))
        page.addView(
            Ui.text(this, "Checks claims in your Messenger and WhatsApp chats against current web sources. Private: only you see the results.", 14f, Ui.MUTED),
            Ui.lp(Ui.MATCH, Ui.WRAP, top = d(4))
        )

        // 1. API key
        page.addView(section("1 · Anthropic API key"))
        val keyField = EditText(this).apply {
            hint = "sk-ant-…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(Prefs.apiKey(this@MainActivity))
            setSingleLine(true)
        }
        page.addView(keyField, Ui.lp(Ui.MATCH, Ui.WRAP))
        val keyRow = Ui.horizontal(this)
        keyRow.addView(Ui.button(this, "Save key", primary = true) {
            Prefs.setApiKey(this, keyField.text.toString())
            Toast.makeText(this, "Key saved", Toast.LENGTH_SHORT).show()
        }, Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
        keyRow.addView(Ui.button(this, "Get a key") { open("https://console.anthropic.com/settings/keys") })
        page.addView(keyRow, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
        page.addView(
            hint("Create a key in the Anthropic Console and add a few dollars of credit. A check usually costs 1–2 cents. The key stays on this phone."),
            Ui.lp(Ui.MATCH, Ui.WRAP, top = d(6))
        )

        // 2. Overlay
        page.addView(section("2 · Turn on the overlay"))
        status = Ui.text(this, "", 15f, Ui.INK, bold = true)
        page.addView(status)
        diag = Ui.text(this, "", 12f, Ui.MUTED)
        page.addView(diag, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(4)))
        page.addView(Ui.button(this, "Copy diagnostics") { copyDiagnostics() }, Ui.lp(Ui.WRAP, Ui.WRAP, top = d(8)))
        val a11yRow = Ui.horizontal(this)
        a11yRow.addView(Ui.button(this, "Accessibility settings", primary = true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
        a11yRow.addView(Ui.button(this, "App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        page.addView(a11yRow, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
        page.addView(
            hint(
                "Second way to open it: in Accessibility settings › Fact Check overlay, turn on its shortcut. Tapping the accessibility button then opens the message picker.\n\n" +
                "In Accessibility settings, open Installed apps (or Downloaded apps) › Fact Check overlay and turn it on.\n" +
                    "If the switch is greyed out: tap it once, then go to App info › ⋮ menu (top right) › Allow restricted settings, and try again."
            ),
            Ui.lp(Ui.MATCH, Ui.WRAP, top = d(6))
        )

        // 3. Options
        page.addView(section("3 · Options"))
        page.addView(switch("Show the ✓ bubble in chats", Prefs.bubble(this)) {
            Prefs.setBubble(this, it)
            FactCheckService.instance?.refresh()
        })
        page.addView(switch("Also work in WhatsApp", Prefs.whatsapp(this)) {
            Prefs.setWhatsapp(this, it)
            FactCheckService.instance?.refresh()
        })
        page.addView(switch("Debug mode (shows what the app can read)", Prefs.debug(this)) { Prefs.setDebug(this, it) })

        page.addView(Ui.text(this, "Model", 14f, Ui.MUTED, bold = true), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(12)))
        page.addView(radios(
            listOf(
                Prefs.MODEL_HAIKU to "Fast and cheap: Claude Haiku 5.5 (about 1–2 cents a check)",
                Prefs.MODEL_SONNET to "More thorough: Claude Sonnet 5.5 (roughly 10× the cost)"
            ),
            Prefs.model(this)
        ) { Prefs.setModel(this, it) })

        page.addView(Ui.text(this, "Answer in", 14f, Ui.MUTED, bold = true), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(12)))
        page.addView(radios(
            listOf(
                Prefs.LANG_AUTO to "Same language as the messages",
                Prefs.LANG_EN to "English",
                Prefs.LANG_PT to "Português"
            ),
            Prefs.language(this)
        ) { Prefs.setLanguage(this, it) })

        // 4. Basket and test
        page.addView(section("4 · Basket and test"))
        page.addView(
            hint("Share screenshots or text to Fact Check from any app to collect them in the basket, then check them together. In browsers and other apps you can also select text and choose Fact-check from the menu."),
            Ui.lp(Ui.MATCH, Ui.WRAP)
        )
        val row = Ui.horizontal(this)
        row.addView(Ui.button(this, "Open basket") {
            startActivity(Intent(this, BasketActivity::class.java))
        }, Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
        row.addView(Ui.button(this, "Run a test check") { runTest() })
        page.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
        testArea = Ui.vertical(this)
        page.addView(testArea, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.SHEET)
            addView(page)
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val on = isServiceEnabled()
        status.text = if (on) "✅ Overlay is on" else "⚪ Overlay is off"
        status.setTextColor(if (on) 0xFF1E8E3E.toInt() else Ui.INK)
        val running = FactCheckService.instance != null
        val sb = StringBuilder()
        sb.append("Service: ").append(if (running) FactCheckService.status else "not running")
        sb.append("\nLast app seen in front: ").append(FactCheckService.lastPackage)
        FactCheckService.lastError?.let { sb.append("\nLast error: ").append(it) }
        if (on && !running) sb.append("\nThe switch is on but Android hasn't started the service: turn it off and on again.")
        val log = FactCheckService.logText()
        if (log.isNotBlank()) sb.append("\n\nRecent activity:\n").append(log.lines().takeLast(12).joinToString("\n"))
        diag.text = sb.toString()
    }

    private fun copyDiagnostics() {
        val text = buildString {
            append("Fact Check diagnostics · ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            append(" · Android ").append(android.os.Build.VERSION.RELEASE).append('\n')
            append("Overlay switch on: ").append(isServiceEnabled()).append('\n')
            append("Service: ").append(if (FactCheckService.instance != null) FactCheckService.status else "not running").append('\n')
            append("Last app seen: ").append(FactCheckService.lastPackage).append('\n')
            append("Last error: ").append(FactCheckService.lastError ?: "none").append('\n')
            append("Bubble setting: ").append(Prefs.bubble(this@MainActivity)).append('\n')
            append("Messenger installed: ").append(isInstalled(FactCheckService.MESSENGER)).append('\n')
            append("\nLog:\n").append(FactCheckService.logText().ifBlank { "(empty)" })
        }
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Fact Check diagnostics", text))
        Toast.makeText(this, "Diagnostics copied: paste them to Claude", Toast.LENGTH_SHORT).show()
    }

    @Suppress("DEPRECATION")
    private fun isInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, FactCheckService::class.java)
        return enabled.split(':').any {
            val c = ComponentName.unflattenFromString(it)
            c != null && c == me
        }
    }

    private fun runTest() {
        if (Prefs.apiKey(this).isBlank()) {
            Toast.makeText(this, "Save your API key first", Toast.LENGTH_SHORT).show()
            return
        }
        val d = { v: Int -> Ui.dp(this, v) }
        testArea.removeAllViews()
        testArea.addView(ProgressBar(this), LinearLayout.LayoutParams(d(32), d(32)))
        val sample = listOf(
            "Did you know the Eiffel Tower was originally built for the 1900 Olympics?",
            "And Portugal has the oldest bookshop in the world still operating, in Lisbon."
        )
        val appCtx = applicationContext
        Thread {
            val outcome: Any = try {
                ClaudeClient.check(appCtx, sample, emptyList())
            } catch (e: Exception) {
                e
            }
            main.post {
                if (isFinishing) return@post
                testArea.removeAllViews()
                when (outcome) {
                    is CheckResult -> ResultRenderer.render(this, outcome, testArea) { open(it) }
                    is Exception -> testArea.addView(Ui.text(this, "Test failed: ${outcome.message}", 14f, 0xFFD93025.toInt()))
                }
            }
        }.start()
    }

    private fun section(title: String): TextView =
        Ui.text(this, title, 17f, Ui.INK, bold = true).apply {
            setPadding(0, Ui.dp(this@MainActivity, 26), 0, Ui.dp(this@MainActivity, 8))
        }

    private fun hint(s: String): TextView = Ui.text(this, s, 13f, Ui.MUTED)

    private fun switch(label: String, value: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            text = label
            textSize = 15f
            isChecked = value
            setPadding(0, Ui.dp(this@MainActivity, 8), 0, Ui.dp(this@MainActivity, 8))
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }

    private fun radios(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit): RadioGroup {
        val group = RadioGroup(this)
        options.forEachIndexed { i, (value, label) ->
            val rb = RadioButton(this).apply {
                id = 1000 + i
                text = label
                textSize = 14f
            }
            group.addView(rb)
            if (value == current) group.check(rb.id)
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            val i = checkedId - 1000
            if (i in options.indices) onPick(options[i].first)
        }
        return group
    }

    private fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show()
        }
    }
}
