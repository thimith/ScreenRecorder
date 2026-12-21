package com.thierry.rec

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun overlayParams(w: Int, h: Int, touchable: Boolean = true) = WindowManager.LayoutParams(
    w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
    PixelFormat.TRANSLUCENT
).apply { gravity = Gravity.TOP or Gravity.START }

/** Windows with FLAG_SECURE are left out of screen capture, so the ball and countdown never show in the video. */
fun secureParams(w: Int, h: Int) = overlayParams(w, h).apply { flags = flags or WindowManager.LayoutParams.FLAG_SECURE }

class FloatingBall(
    private val ctx: Context, private val wm: WindowManager, private val prefs: Prefs,
    private val onPauseToggle: () -> Unit, private val onStop: () -> Unit,
    private val onDrawToggle: (Boolean) -> Unit, private val onClear: () -> Unit,
    private val onColor: () -> Unit, private val onFade: () -> Unit, private val onCam: () -> Unit,
) {
    private val root = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val ball = TextView(ctx).apply {
        text = "●"; setTextColor(Color.WHITE); gravity = Gravity.CENTER; textSize = 20f
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#E53935")) }
    }
    private val menu = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; visibility = View.GONE
        background = GradientDrawable().apply { cornerRadius = ctx.dp(20).toFloat(); setColor(Color.parseColor("#CC202020")) }
        setPadding(ctx.dp(6), 0, ctx.dp(6), 0)
    }
    private lateinit var lp: WindowManager.LayoutParams
    var paused = false; set(v) { field = v; pauseBtn.text = if (v) "▶" else "⏸" }
    private var drawing = false
    private val pauseBtn: TextView = btn("⏸") { onPauseToggle() }
    private lateinit var drawBtn: TextView
    init { drawBtn = btn("✏") { drawing = !drawing; onDrawToggle(drawing); drawBtn.alpha = if (drawing) 1f else 0.6f } }

    private fun btn(t: String, click: () -> Unit): TextView = TextView(ctx).apply {
        text = t; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
        setPadding(ctx.dp(10), ctx.dp(8), ctx.dp(10), ctx.dp(8)); setOnClickListener { click() }
    }

    fun show() {
        val s = ctx.dp(prefs.ballSizeDp)
        root.addView(ball, LinearLayout.LayoutParams(s, s))
        listOf(pauseBtn, btn("■") { onStop() }, drawBtn.also { it.alpha = 0.6f },
            btn("🎨") { onColor() }, btn("⏳") { onFade() }, btn("🧹") { onClear() }, btn("📷") { onCam() })
            .forEach { menu.addView(it) }
        root.addView(menu)
        root.alpha = prefs.ballOpacity / 100f
        lp = secureParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply { x = 0; y = ctx.dp(200) }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        ball.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - dx) > 8 || Math.abs(e.rawY - dy) > 8) moved = true
                    if (moved) { lp.x = sx + (e.rawX - dx).toInt(); lp.y = sy + (e.rawY - dy).toInt(); wm.updateViewLayout(root, lp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) menu.visibility = if (menu.visibility == View.GONE) View.VISIBLE else View.GONE
            }
            true
        }
        wm.addView(root, lp)
    }
    fun hide() { try { wm.removeView(root) } catch (_: Exception) {} }
}
