package com.factcheck.overlay

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

/**
 * Receives shared text and screenshots (one or many at once), keeps them in a basket,
 * and checks them together. Also handles "Fact-check" from the text-selection menu.
 */
class BasketActivity : Activity() {

    private lateinit var list: LinearLayout
    private lateinit var results: LinearLayout
    private lateinit var checkButton: android.widget.TextView
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var autoCheck = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = { v: Int -> Ui.dp(this, v) }

        val page = Ui.vertical(this).apply { setPadding(d(20), d(28), d(20), d(40)) }
        page.addView(Ui.text(this, "Fact-check basket", 24f, Ui.INK, bold = true))
        page.addView(
            Ui.text(this, "Collect messages or screenshots here, then check them together. Long scrolling screenshots work too.", 14f, Ui.MUTED),
            Ui.lp(Ui.MATCH, Ui.WRAP, top = d(4))
        )

        val actions = Ui.horizontal(this)
        checkButton = Ui.button(this, "Check all", primary = true) { runCheck() }
        actions.addView(checkButton, Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
        actions.addView(Ui.button(this, "Paste") { pasteClipboard() }, Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
        actions.addView(Ui.button(this, "Clear") {
            Basket.clear(this)
            results.removeAllViews()
            refreshList()
        })
        page.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(actions)
        }, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(14)))

        list = Ui.vertical(this)
        page.addView(list, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
        results = Ui.vertical(this)
        page.addView(results, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(16)))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.SHEET)
            addView(page)
        })

        handleIntent(intent)
        refreshList()
        if (autoCheck) runCheck()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        autoCheck = false
        handleIntent(intent)
        refreshList()
        if (autoCheck) runCheck()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val t = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (!t.isNullOrBlank()) {
                    Basket.addText(this, t)
                    autoCheck = true // selected text: check straight away
                }
            }
            Intent.ACTION_SEND -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Basket.addText(this, it) }
                streamUri(intent)?.let { if (!Basket.addImage(this, it)) toast("Couldn't read that image") }
                toast("Added to the basket")
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                var added = 0
                for (uri in streamUris(intent)) if (Basket.addImage(this, uri)) added++
                toast(if (added == 1) "Added 1 screenshot" else "Added $added screenshots")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun streamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamUris(intent: Intent): List<Uri> {
        val raw: List<Uri>? =
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        return raw ?: emptyList()
    }

    private fun pasteClipboard() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val t = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
        if (t.isNullOrBlank()) {
            toast("The clipboard is empty. In Messenger: long-press a message › Copy, then come back.")
        } else {
            Basket.addText(this, t)
            refreshList()
        }
    }

    private fun refreshList() {
        val d = { v: Int -> Ui.dp(this, v) }
        list.removeAllViews()
        val items = Basket.load(this)
        checkButton.text = if (items.isEmpty()) "Check all" else "Check all (${items.size})"
        if (items.isEmpty()) {
            list.addView(
                Ui.text(
                    this,
                    "The basket is empty.\n\n• Share one or more screenshots to Fact Check from your gallery or the screenshot preview.\n" +
                        "• Or copy a message in Messenger and tap Paste.",
                    14f, Ui.MUTED
                ),
                Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8))
            )
            return
        }
        for (item in items) {
            val row = Ui.horizontal(this).apply {
                background = Ui.rounded(Ui.CARD, d(12).toFloat(), Ui.LINE, d(1))
                setPadding(d(12), d(10), d(8), d(10))
            }
            if (item.isImage) {
                val img = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(thumbnail(File(item.value)))
                }
                row.addView(img, LinearLayout.LayoutParams(d(64), d(96)))
                row.addView(Ui.text(this, "Screenshot", 14f, Ui.MUTED), LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { marginStart = d(12) })
            } else {
                row.addView(Ui.text(this, item.value, 14f, Ui.INK).apply {
                    maxLines = 5
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            }
            row.addView(Ui.text(this, "✕", 18f, Ui.MUTED).apply {
                setPadding(d(12), d(4), d(4), d(4))
                setOnClickListener {
                    Basket.remove(this@BasketActivity, item)
                    refreshList()
                }
            })
            list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
        }
    }

    private fun thumbnail(f: File) = try {
        BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })
    } catch (e: Exception) {
        null
    }

    private fun runCheck() {
        if (running) return
        val items = Basket.load(this)
        if (items.isEmpty()) {
            toast("Add something to the basket first")
            return
        }
        running = true
        val d = { v: Int -> Ui.dp(this, v) }
        results.removeAllViews()
        val row = Ui.horizontal(this)
        row.addView(ProgressBar(this), LinearLayout.LayoutParams(d(32), d(32)))
        row.addView(
            Ui.text(this, "Checking… usually 5–20 seconds, a bit longer for screenshots.", 14f, Ui.MUTED),
            LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { marginStart = d(12) }
        )
        results.addView(row)

        val texts = items.filter { !it.isImage }.map { it.value }
        val images = items.filter { it.isImage }.map { File(it.value) }
        val appCtx = applicationContext
        Thread {
            val outcome: Any = try {
                ClaudeClient.check(appCtx, texts, images)
            } catch (e: Exception) {
                e
            }
            main.post {
                running = false
                if (isFinishing || isDestroyed) return@post
                results.removeAllViews()
                when (outcome) {
                    is CheckResult -> {
                        ResultRenderer.render(this, outcome, results) { open(it) }
                        val after = Ui.horizontal(this)
                        after.addView(Ui.button(this, "Copy result") {
                            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Fact check", ResultRenderer.asPlainText(outcome)))
                            toast("Result copied")
                        }, Ui.lp(Ui.WRAP, Ui.WRAP, end = d(8)))
                        after.addView(Ui.button(this, "Empty basket") {
                            Basket.clear(this)
                            refreshList()
                        })
                        results.addView(after, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(12)))
                    }
                    is Exception -> results.addView(
                        Ui.text(this, "Check failed: ${outcome.message}", 14f, 0xFFD93025.toInt())
                    )
                }
            }
        }.start()
    }

    private fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            toast("No browser found")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
