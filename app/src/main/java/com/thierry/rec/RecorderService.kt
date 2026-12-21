package com.thierry.rec

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class RecorderService : LifecycleService() {
    companion object {
        const val START = "start"; const val STOP = "stop"; const val PAUSE = "pause"
        @Volatile var recording = false
        fun recDir(c: Context) = File(c.getExternalFilesDir(null), "recordings").apply { mkdirs() }
    }
    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private var recorder: Recorder? = null
    private var ball: FloatingBall? = null
    private var cam: FaceCam? = null
    private var draw: DrawView? = null
    private val ui = Handler(Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            START -> begin(intent)
            PAUSE -> togglePause()
            STOP -> finish()
        }
        return START_NOT_STICKY
    }

    private fun begin(i: Intent) {
        if (recording) return
        prefs = Prefs(this); wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val ch = "rec"
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(ch, "Recording", NotificationManager.IMPORTANCE_LOW))
        fun action(a: String, t: String) = NotificationCompat.Action(0, t, PendingIntent.getService(this, a.hashCode(), Intent(this, RecorderService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE))
        val n = NotificationCompat.Builder(this, ch).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Recording")
            .addAction(action(PAUSE, "Pause/Resume")).addAction(action(STOP, "Stop")).setOngoing(true).build()
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (prefs.mic && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        startForeground(1, n, types)

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj: MediaProjection = mpm.getMediaProjection(i.getIntExtra("code", 0), i.getParcelableExtra<Intent>("data")!!)
        proj.registerCallback(object : MediaProjection.Callback() { override fun onStop() { ui.post { finish() } } }, ui)
        val out = File(recDir(this), "Rec_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4")
        recorder = Recorder(this, proj, prefs, out)
        showOverlays()
        countdown(prefs.countdown) {
            try { recorder!!.start(); recording = true }
            catch (e: Exception) { android.widget.Toast.makeText(this, "Could not start: ${e.message}", android.widget.Toast.LENGTH_LONG).show(); finish() }
        }
    }

    private fun showOverlays() {
        draw = DrawView(this, prefs)
        val dp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT)
        wm.addView(draw, dp)
        cam = FaceCam(this, wm, prefs, this).also { if (prefs.facecam) it.show() }
        ball = FloatingBall(this, wm, prefs,
            onPauseToggle = { togglePause() }, onStop = { finish() },
            onDrawToggle = { on ->
                dp.flags = if (on) dp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() else dp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                wm.updateViewLayout(draw, dp) },
            onClear = { draw?.clear() }, onColor = { draw?.nextColor() },
            onFade = { prefs.drawFade = !prefs.drawFade; android.widget.Toast.makeText(this, if (prefs.drawFade) "Drawing fades after 1 s" else "Drawing stays", android.widget.Toast.LENGTH_SHORT).show() },
            onCam = { if (cam!!.isShown) cam!!.hide() else cam!!.show() },
        ).also { it.show() }
    }

    private fun countdown(sec: Int, then: () -> Unit) {
        if (sec <= 0) { then(); return }
        val tv = TextView(this).apply { textSize = 96f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setShadowLayer(12f, 0f, 0f, Color.BLACK) }
        wm.addView(tv, secureParams(-1, -1).apply { flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE })
        var n = sec
        val tick = object : Runnable { override fun run() {
            if (n == 0) { wm.removeView(tv); ui.postDelayed(then, 150); return }
            tv.text = n.toString(); n--; ui.postDelayed(this, 1000)
        } }
        tick.run()
    }

    private fun togglePause() {
        val r = recorder ?: return
        if (r.paused) r.resume() else r.pause()
        ball?.paused = r.paused
    }

    private fun finish() {
        recorder?.stop(); recorder = null; recording = false
        ball?.hide(); cam?.hide(); draw?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { if (recording) finish(); super.onDestroy() }
}
