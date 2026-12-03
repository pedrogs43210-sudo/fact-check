package com.factcheck.overlay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

object ImageUtil {
    private const val MAX_EDGE = 1568

    /**
     * Turns one screenshot into JPEG tiles the model can read. A tall scrolling screenshot is cut into
     * slightly overlapping pieces about twice as tall as they are wide, so the text stays legible
     * instead of being shrunk to fit one image.
     */
    fun prepare(file: File): List<ByteArray> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return emptyList()

        var sample = 1
        while (w / (sample * 2) >= 1000) sample *= 2
        val bmp = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return emptyList()

        val out = mutableListOf<ByteArray>()
        val tileH = maxOf(bmp.width * 2, 1)
        val overlap = bmp.width / 12
        var y = 0
        while (y < bmp.height && out.size < 20) {
            val hh = minOf(tileH, bmp.height - y)
            val tile = Bitmap.createBitmap(bmp, 0, y, bmp.width, hh)
            val scale = minOf(1.0, MAX_EDGE.toDouble() / maxOf(tile.width, tile.height))
            val scaled = if (scale < 1.0) {
                Bitmap.createScaledBitmap(
                    tile,
                    maxOf((tile.width * scale).toInt(), 1),
                    maxOf((tile.height * scale).toInt(), 1),
                    true
                )
            } else {
                tile
            }
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, bos)
            out.add(bos.toByteArray())
            if (scaled !== tile) scaled.recycle()
            if (tile !== bmp) tile.recycle()
            y += if (y + hh >= bmp.height) hh else maxOf(hh - overlap, 1)
        }
        bmp.recycle()
        return out
    }
}
