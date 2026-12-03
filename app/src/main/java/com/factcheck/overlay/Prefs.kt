package com.factcheck.overlay

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object Prefs {
    const val MODEL_HAIKU = "claude-haiku-5-5"
    const val MODEL_SONNET = "claude-sonnet-5-5"

    const val LANG_AUTO = "auto"
    const val LANG_EN = "en"
    const val LANG_PT = "pt"

    private fun p(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("factcheck", Context.MODE_PRIVATE)

    fun apiKey(ctx: Context): String = p(ctx).getString("api_key", "") ?: ""
    fun setApiKey(ctx: Context, v: String) = p(ctx).edit().putString("api_key", v.trim()).apply()

    fun model(ctx: Context): String = p(ctx).getString("model", MODEL_HAIKU) ?: MODEL_HAIKU
    fun setModel(ctx: Context, v: String) = p(ctx).edit().putString("model", v).apply()

    fun language(ctx: Context): String = p(ctx).getString("language", LANG_AUTO) ?: LANG_AUTO
    fun setLanguage(ctx: Context, v: String) = p(ctx).edit().putString("language", v).apply()

    fun bubble(ctx: Context): Boolean = p(ctx).getBoolean("bubble", true)
    fun setBubble(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("bubble", v).apply()

    fun whatsapp(ctx: Context): Boolean = p(ctx).getBoolean("whatsapp", true)
    fun setWhatsapp(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("whatsapp", v).apply()

    fun debug(ctx: Context): Boolean = p(ctx).getBoolean("debug", false)
    fun setDebug(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("debug", v).apply()

    fun bubbleY(ctx: Context): Int = p(ctx).getInt("bubble_y", -1)
    fun setBubbleY(ctx: Context, v: Int) = p(ctx).edit().putInt("bubble_y", v).apply()

    internal fun raw(ctx: Context): SharedPreferences = p(ctx)
}

data class BasketItem(val kind: String, val value: String) {
    val isImage: Boolean get() = kind == "image"
}

/** Messages and screenshots collected one at a time, then checked together. */
object Basket {
    private const val KEY = "basket"

    fun load(ctx: Context): MutableList<BasketItem> {
        val out = mutableListOf<BasketItem>()
        val arr = try {
            JSONArray(Prefs.raw(ctx).getString(KEY, "[]") ?: "[]")
        } catch (e: Exception) {
            JSONArray()
        }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val item = BasketItem(o.optString("kind"), o.optString("value"))
            if (item.isImage && !File(item.value).exists()) continue
            if (item.value.isNotBlank()) out.add(item)
        }
        return out
    }

    fun save(ctx: Context, items: List<BasketItem>) {
        val arr = JSONArray()
        for (it in items) arr.put(JSONObject().put("kind", it.kind).put("value", it.value))
        Prefs.raw(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun addText(ctx: Context, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val items = load(ctx)
        if (items.none { !it.isImage && it.value == t }) items.add(BasketItem("text", t))
        save(ctx, items)
    }

    /** Copies the shared image into app storage, because the share permission on the Uri expires. */
    fun addImage(ctx: Context, uri: Uri): Boolean {
        return try {
            val dir = File(ctx.filesDir, "basket").apply { mkdirs() }
            val f = File(dir, UUID.randomUUID().toString() + ".img")
            val input = ctx.contentResolver.openInputStream(uri) ?: return false
            input.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
            val items = load(ctx)
            items.add(BasketItem("image", f.absolutePath))
            save(ctx, items)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun remove(ctx: Context, item: BasketItem) {
        val items = load(ctx)
        items.remove(item)
        if (item.isImage) File(item.value).delete()
        save(ctx, items)
    }

    fun clear(ctx: Context) {
        for (it in load(ctx)) if (it.isImage) File(it.value).delete()
        save(ctx, emptyList())
    }
}
