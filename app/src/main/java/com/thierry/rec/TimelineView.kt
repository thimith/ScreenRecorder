package com.thierry.rec

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.*

/**
 * Trim timeline built on the video's real frame timestamps.
 * Normal: whole video across the width, drag a handle.
 * Hold a handle (or pause on it) for 1 s -> refine mode: one frame = ~24dp, handle snaps frame by frame,
 * and pushing the finger into the left/right edge zone slowly scrolls the timeline.
 */
class TimelineView(ctx: Context) : View(ctx) {
    var n = 0
    var startIdx = 0
    var endIdx = 0          // last kept frame (inclusive)
    var onHandle: (Int) -> Unit = {}     // frame index the active handle now sits on
    var onChanged: () -> Unit = {}

    private var refine = false
    private var active = -1             // 0 = start, 1 = end
    private var scrollF = 0f
    private var fx = 0f
    private var downX = 0f
    private var lastTick = 0L
    private val pad = ctx.dp(20).toFloat()
    private val pxPerFrame = ctx.dp(24).toFloat()
    private val edge = ctx.dp(64).toFloat()
    private val holdMs = 1000L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private val hold = Runnable {
        if (active >= 0 && n > 1) {
            refine = true
            val idx = if (active == 0) startIdx else endIdx
            scrollF = idx - fx / pxPerFrame
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            lastTick = SystemClock.uptimeMillis(); postOnAnimation(tick); invalidate()
        }
    }
    private val tick = object : Runnable { override fun run() {
        if (!refine) return
        val now = SystemClock.uptimeMillis(); val dt = (now - lastTick) / 1000f; lastTick = now
        val depthL = ((edge - fx) / edge).coerceIn(0f, 1f)
        val depthR = ((fx - (width - edge)) / edge).coerceIn(0f, 1f)
        val speed = 4f + 12f * maxOf(depthL, depthR)               // frames per second, gentle ramp
        if (depthL > 0) scrollF -= speed * dt else if (depthR > 0) scrollF += speed * dt
        scrollF = scrollF.coerceIn(-width / pxPerFrame * 0.5f, n - 1 - width / pxPerFrame * 0.5f)
        applyRefine(); invalidate(); postOnAnimation(this)
    } }

    private fun cx(i: Int) = pad + i * (width - 2 * pad) / maxOf(1, n - 1)
    private fun setActive(i: Int) {
        if (active == 0) startIdx = i.coerceIn(0, endIdx) else endIdx = i.coerceIn(startIdx, n - 1)
        onHandle(if (active == 0) startIdx else endIdx); onChanged()
    }
    private fun applyRefine() = setActive(Math.round(scrollF + fx / pxPerFrame).coerceIn(0, n - 1))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (n < 2) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fx = e.x; downX = e.x
                val ds = Math.abs(e.x - cx(startIdx)); val de = Math.abs(e.x - cx(endIdx))
                active = if (minOf(ds, de) < context.dp(44)) (if (ds <= de) 0 else 1) else -1
                if (active >= 0) postDelayed(hold, holdMs)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                fx = e.x
                if (active < 0) return true
                if (refine) { applyRefine() }
                else {
                    removeCallbacks(hold); postDelayed(hold, holdMs)
                    setActive(Math.round((e.x - pad) / (width - 2 * pad) * (n - 1)).coerceIn(0, n - 1))
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { removeCallbacks(hold); refine = false; active = -1; invalidate() }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val mid = h / 2
        p.style = Paint.Style.FILL
        if (!refine) {
            p.color = Color.parseColor("#333333"); c.drawRoundRect(pad, mid - 24, width - pad, mid + 24, 12f, 12f, p)
            p.color = Color.parseColor("#E53935"); c.drawRect(cx(startIdx), mid - 24, cx(endIdx), mid + 24, p)
            handle(c, cx(startIdx), h, active == 0); handle(c, cx(endIdx), h, active == 1)
        } else {
            p.color = Color.parseColor("#1A1A1A"); c.drawRect(0f, 0f, width.toFloat(), h, p)
            val first = Math.floor(scrollF.toDouble()).toInt().coerceAtLeast(0)
            val last = Math.ceil((scrollF + width / pxPerFrame).toDouble()).toInt().coerceAtMost(n - 1)
            val xs = (startIdx - scrollF) * pxPerFrame; val xe = (endIdx - scrollF) * pxPerFrame
            p.color = Color.parseColor("#55E53935"); c.drawRect(xs, mid - 40, xe, mid + 40, p)
            p.strokeWidth = 2f; p.textSize = 22f
            for (i in first..last) {
                val x = (i - scrollF) * pxPerFrame
                p.color = Color.GRAY; c.drawLine(x, mid - if (i % 5 == 0) 30 else 18, x, mid + if (i % 5 == 0) 30 else 18, p)
                if (i % 5 == 0) { p.color = Color.LTGRAY; c.drawText("$i", x + 4, mid - 36, p) }
            }
            val ax = (((if (active == 0) startIdx else endIdx)) - scrollF) * pxPerFrame
            p.color = Color.WHITE; p.strokeWidth = 5f; c.drawLine(ax, mid - 50, ax, mid + 50, p)
            // edge zones hint
            p.color = Color.parseColor("#22FFFFFF"); c.drawRect(0f, 0f, edge, h, p); c.drawRect(width - edge, 0f, width.toFloat(), h, p)
        }
    }
    private fun handle(c: Canvas, x: Float, h: Float, on: Boolean) {
        p.color = if (on) Color.WHITE else Color.parseColor("#FFCDD2")
        c.drawRoundRect(x - 6, 6f, x + 6, h - 6, 6f, 6f, p)
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(110))
}
