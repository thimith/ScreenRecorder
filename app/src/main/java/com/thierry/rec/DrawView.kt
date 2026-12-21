package com.thierry.rec

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/**
 * Full-screen drawing layer. With fade on, each stroke stays 1 s after the finger lifts,
 * then fades out over 300 ms. With fade off, strokes stay until Clear.
 */
class DrawView(ctx: Context, private val prefs: Prefs) : View(ctx) {
    private class Stroke(val path: Path, val color: Int, var endAt: Long = 0L)
    private val strokes = mutableListOf<Stroke>()
    private var current: Stroke? = null
    private val colors = intArrayOf(Color.RED, Color.YELLOW, Color.WHITE, Color.CYAN, Color.GREEN)
    var colorIndex = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val HOLD_MS = 1000L
    private val FADE_MS = 300L

    fun nextColor() { colorIndex = (colorIndex + 1) % colors.size }
    fun clear() { strokes.clear(); current = null; invalidate() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val s = Stroke(Path().apply { moveTo(e.x, e.y); lineTo(e.x + 0.1f, e.y) }, colors[colorIndex])
                current = s; strokes += s
            }
            MotionEvent.ACTION_MOVE -> current?.path?.lineTo(e.x, e.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                current?.endAt = SystemClock.uptimeMillis(); current = null
            }
        }
        invalidate(); return true
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val it = strokes.iterator()
        var animating = false
        while (it.hasNext()) {
            val s = it.next()
            var alpha = 255
            if (prefs.drawFade && s.endAt != 0L) {
                val age = now - s.endAt - HOLD_MS
                if (age >= FADE_MS) { it.remove(); continue }
                if (age > 0) alpha = (255 * (1f - age / FADE_MS.toFloat())).toInt()
            }
            if (prefs.drawFade) animating = true
            paint.color = s.color; paint.alpha = alpha
            c.drawPath(s.path, paint)
        }
        if (animating) postInvalidateOnAnimation()
    }
}
