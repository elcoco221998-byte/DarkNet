package dev.darknet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import java.util.Locale

object SpeedIcon {
    private var lastKey: String = ""
    private var cachedIcon: Icon? = null

    private val numberPaint: Paint by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    private val unitPaint: Paint by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    @Synchronized
    fun forBytesPerSec(bytesPerSec: Long): Icon {
        val bitsPerSec = bytesPerSec.coerceAtLeast(0L) * 8.0
        val mbps = bitsPerSec / 1_000_000.0
        val (num, unit) = when {
            mbps >= 100.0 -> String.format(Locale.US, "%.0f", mbps) to "Mb/s"
            mbps >= 10.0 -> String.format(Locale.US, "%.0f", mbps) to "Mb/s"
            mbps >= 1.0 -> String.format(Locale.US, "%.1f", mbps) to "Mb/s"
            else -> String.format(Locale.US, "%.0f", bitsPerSec / 1_000.0) to "Kb/s"
        }
        val key = "$num $unit"
        cachedIcon?.let { if (key == lastKey) return it }

        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        numberPaint.textSize = when (num.length) {
            1, 2 -> 62f
            3 -> 52f
            else -> 40f
        }
        canvas.drawText(num, 48f, 56f, numberPaint)
        canvas.drawText(unit, 48f, 92f, unitPaint)

        val icon = Icon.createWithBitmap(bmp)
        cachedIcon = icon
        lastKey = key
        return icon
    }
}
