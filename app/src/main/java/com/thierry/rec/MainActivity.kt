package com.thierry.rec

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout
    private var showAdvanced = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); prefs = Prefs(this)
        Library.purge(this)
        window.statusBarColor = Color.parseColor("#111111")
        build()
    }
    override fun onResume() { super.onResume(); build() }

    private fun txt(t: String, size: Float = 15f, color: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = size; setTextColor(color) }
    private fun button(t: String, c: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { c() } }
    private fun lp(top: Int = 8) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun sw(label: String, v: Boolean, set: (Boolean) -> Unit) = Switch(this).apply {
        text = label; setTextColor(Color.WHITE); isChecked = v; setOnCheckedChangeListener { _, c -> set(c) }
    }
    private fun choice(title: String, opts: List<Int>, cur: Int, unit: String, set: (Int) -> Unit): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        l.addView(txt(title, 13f, Color.LTGRAY))
        val row = LinearLayout(this)
        opts.forEach { o -> row.addView(Button(this).apply {
            text = "$o$unit"; isAllCaps = false; alpha = if (o == cur) 1f else 0.5f
            setOnClickListener { set(o); build() } }, LinearLayout.LayoutParams(0, -2, 1f)) }
        l.addView(row); return l
    }
    private fun seek(label: String, min: Int, max: Int, cur: Int, set: (Int) -> Unit): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val t = txt("$label: $cur", 13f, Color.LTGRAY); l.addView(t)
        l.addView(SeekBar(this).apply { this.max = max - min; progress = cur - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { set(p + min); t.text = "$label: ${p + min}" }
                override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {} }) })
        return l
    }

    private fun build() {
        val sv = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#111111")) }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(24)) }
        sv.addView(root); setContentView(sv)

        root.addView(button("●  Start recording") { startFlow() }.apply { textSize = 20f; setBackgroundColor(Color.parseColor("#E53935")); setTextColor(Color.WHITE) }, lp())

        root.addView(txt("Quality", 18f), lp(20))
        Prefs.PRESETS.forEach { (name, v) ->
            val on = prefs.height == v.first && prefs.fps == v.second && prefs.bitrateMbps == v.third
            root.addView(button(name) { prefs.height = v.first; prefs.fps = v.second; prefs.bitrateMbps = v.third; build() }.apply { alpha = if (on) 1f else 0.5f }, lp(4))
        }
        root.addView(button(if (showAdvanced) "Hide advanced ▲" else "Advanced ▼") { showAdvanced = !showAdvanced; build() }, lp(4))
        if (showAdvanced) {
            root.addView(choice("Height", Prefs.HEIGHTS, prefs.height, "p") { prefs.height = it }, lp())
            root.addView(choice("Frame rate", Prefs.FPS, prefs.fps, " fps") { prefs.fps = it }, lp())
            root.addView(seek("Bitrate (Mbps)", 1, 12, prefs.bitrateMbps) { prefs.bitrateMbps = it }, lp())
        }

        root.addView(txt("Audio", 18f), lp(20))
        root.addView(sw("Internal audio (app sound)", prefs.internalAudio) { prefs.internalAudio = it }, lp(4))
        root.addView(sw("Microphone", prefs.mic) { prefs.mic = it }, lp(4))
        root.addView(txt("Some apps block internal audio capture; you'll get silence from those.", 12f, Color.GRAY), lp(2))

        root.addView(txt("On screen", 18f), lp(20))
        root.addView(sw("Camera bubble (drag it while recording)", prefs.facecam) { prefs.facecam = it }, lp(4))
        root.addView(sw("Drawing fades after 1 second", prefs.drawFade) { prefs.drawFade = it }, lp(4))
        root.addView(choice("Countdown", listOf(0, 3, 5, 10), prefs.countdown, " s") { prefs.countdown = it }, lp())
        root.addView(seek("Ball size (dp)", 36, 80, prefs.ballSizeDp) { prefs.ballSizeDp = it }, lp())
        root.addView(seek("Ball opacity (%)", 20, 100, prefs.ballOpacity) { prefs.ballOpacity = it }, lp())

        root.addView(txt("Recordings", 18f), lp(24))
        val recs = Library.recordings(this)
        if (recs.isEmpty()) root.addView(txt("Nothing yet.", 13f, Color.GRAY), lp(4))
        recs.forEach { root.addView(recRow(it), lp(8)) }

        val trash = Library.trashed(this)
        if (trash.isNotEmpty()) {
            root.addView(txt("Trash (kept 3 days)", 18f), lp(24))
            trash.forEach { f ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                row.addView(txt("${f.name}  ·  ${Library.daysLeft(f)} day(s) left", 13f, Color.LTGRAY))
                val br = LinearLayout(this)
                br.addView(button("Restore") { Library.restore(this, f); build() }, LinearLayout.LayoutParams(0, -2, 1f))
                br.addView(button("Delete forever") { f.delete(); build() }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(br); root.addView(row, lp(8))
            }
        }
    }

    private fun recRow(f: File): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#1E1E1E")); setPadding(dp(10), dp(8), dp(10), dp(8)) }
        val mb = f.length() / 1_048_576
        row.addView(txt(SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(f.lastModified())) + "  ·  ${mb} MB", 14f))
        val br = LinearLayout(this)
        fun add(t: String, c: () -> Unit) = br.addView(button(t, c).apply { textSize = 12f }, LinearLayout.LayoutParams(0, -2, 1f))
        add("Play") { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        add("Trim") { startActivity(Intent(this, TrimActivity::class.java).putExtra("path", f.absolutePath)) }
        add("Share") { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
        add("Gallery") { Library.saveToGallery(this, f); Toast.makeText(this, "Saved to Movies/Rec", Toast.LENGTH_SHORT).show() }
        add("🗑") { Library.toTrash(this, f); build() }
        row.addView(br); return row
    }
    private fun uri(f: File) = FileProvider.getUriForFile(this, "com.thierry.rec.fp", f)

    // ---- start flow: overlay permission -> runtime permissions -> projection consent -> service
    private fun startFlow() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow “Display over other apps”, then come back and press record.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))); return
        }
        val need = mutableListOf<String>()
        if ((prefs.internalAudio || prefs.mic) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.RECORD_AUDIO
        if (prefs.facecam && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.CAMERA
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1) else askProjection()
    }
    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        if (rc != 1) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { prefs.internalAudio = false; prefs.mic = false }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) prefs.facecam = false
        askProjection()
    }
    private fun askProjection() = startActivityForResult((getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent(), 2)
    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        if (rc == 2 && res == RESULT_OK && d != null) {
            startForegroundService(Intent(this, RecorderService::class.java).setAction(RecorderService.START).putExtra("code", res).putExtra("data", d))
            moveTaskToBack(true)
        }
    }
}
