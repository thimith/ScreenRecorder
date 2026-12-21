package com.thierry.rec

import android.content.Context
import android.graphics.Outline
import android.view.*
import android.widget.FrameLayout
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner

/** Circular camera bubble. Drag with a finger anywhere during recording; tap to flip camera. */
class FaceCam(
    private val ctx: Context, private val wm: WindowManager, private val prefs: Prefs, private val owner: LifecycleOwner,
) {
    private val size = ctx.dp(140)
    private val preview = PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER }
    private val root = FrameLayout(ctx).apply {
        addView(preview, FrameLayout.LayoutParams(size, size))
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height) }
    }
    private lateinit var lp: WindowManager.LayoutParams
    private var shown = false

    val isShown get() = shown

    fun show() {
        if (shown) return
        // Not FLAG_SECURE: the camera bubble must be captured in the video.
        lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = prefs.camX; y = prefs.camY }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - dx) > 8 || Math.abs(e.rawY - dy) > 8) moved = true
                    if (moved) { lp.x = sx + (e.rawX - dx).toInt(); lp.y = sy + (e.rawY - dy).toInt(); wm.updateViewLayout(root, lp) }
                }
                MotionEvent.ACTION_UP -> { if (moved) { prefs.camX = lp.x; prefs.camY = lp.y } else { prefs.frontCam = !prefs.frontCam; bind() } }
            }
            true
        }
        wm.addView(root, lp); shown = true; bind()
    }

    private fun bind() {
        val f = ProcessCameraProvider.getInstance(ctx)
        f.addListener({
            val p = f.get(); p.unbindAll()
            val sel = if (prefs.frontCam) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            try { p.bindToLifecycle(owner, sel, pv) } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun hide() {
        if (!shown) return
        try { ProcessCameraProvider.getInstance(ctx).get().unbindAll() } catch (_: Exception) {}
        try { wm.removeView(root) } catch (_: Exception) {}
        shown = false
    }
}
