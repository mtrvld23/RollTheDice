package com.rollthedice.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface

/**
 * Draws the face atlas: pips or numbers. 3×2 cells in a 4×2 texture (power of two for mipmaps).
 * Cell order = DiceFaces.faces.
 */
object FaceAtlas {
    private const val CELL = 512
    const val COLUMNS = 4

    fun create(bodyColor: Int, pipColor: Int, digits: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(CELL * COLUMNS, CELL * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bodyColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (value in 1..6) {
            val idx = value - 1
            val ox = (idx % 3) * CELL.toFloat()
            val oy = (idx / 3) * CELL.toFloat()
            if (digits) drawDigit(canvas, paint, ox, oy, value, pipColor)
            else drawPips(canvas, paint, ox, oy, value, pipColor)
        }
        return bmp
    }

    /** Flat pips: plain single-color circles, no gradients or dimples. */
    private fun drawPips(c: Canvas, p: Paint, ox: Float, oy: Float, value: Int, pip: Int) {
        val lo = 0.3f; val mid = 0.5f; val hi = 0.7f
        val spots = when (value) {
            1 -> listOf(mid to mid)
            2 -> listOf(lo to lo, hi to hi)
            3 -> listOf(lo to lo, mid to mid, hi to hi)
            4 -> listOf(lo to lo, hi to lo, lo to hi, hi to hi)
            5 -> listOf(lo to lo, hi to lo, mid to mid, lo to hi, hi to hi)
            else -> listOf(lo to lo, hi to lo, lo to mid, hi to mid, lo to hi, hi to hi)
        }
        val r = CELL * (if (value == 1) 0.1f else 0.068f)
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = pip
        for ((sx, sy) in spots) c.drawCircle(ox + sx * CELL, oy + sy * CELL, r, p)
    }

    private fun drawDigit(c: Canvas, p: Paint, ox: Float, oy: Float, value: Int, pip: Int) {
        p.shader = null
        p.color = pip
        p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        p.textSize = CELL * 0.46f
        p.textAlign = Paint.Align.CENTER
        val fm = p.fontMetrics
        val cy = oy + CELL / 2f - (fm.ascent + fm.descent) / 2f
        c.drawText(value.toString(), ox + CELL / 2f, cy, p)
        if (value == 6) {
            // Underline so 6 isn't mistaken for an upside-down 9.
            p.strokeWidth = CELL * 0.03f
            p.strokeCap = Paint.Cap.ROUND
            c.drawLine(ox + CELL * 0.42f, oy + CELL * 0.76f, ox + CELL * 0.58f, oy + CELL * 0.76f, p)
        }
    }
}