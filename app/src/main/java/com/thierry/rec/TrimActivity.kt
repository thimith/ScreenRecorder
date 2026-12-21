package com.thierry.rec

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.transformer.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TrimActivity : Activity() {
    private lateinit var src: File
    private lateinit var img: ImageView
    private lateinit var info: TextView
    private lateinit var tl: TimelineView
    private var frames = LongArray(0)       // presentation time (us) of every video frame, ascending
    private var durationMs = 0L
    private var cutMode = false             // false = keep selection, true = remove selection
    private val exec = Executors.newSingleThreadExecutor()
    private val req = AtomicInteger()
    private val mmr = MediaMetadataRetriever()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        src = File(intent.getStringExtra("path")!!)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#111111")); setPadding(dp(12), dp(16), dp(12), dp(12)) }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        info = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
        tl = TimelineView(this)
        val modeBtn = Button(this).apply { isAllCaps = false; text = "Mode: keep selection (trim)"
            setOnClickListener { cutMode = !cutMode; text = if (cutMode) "Mode: remove selection (cut)" else "Mode: keep selection (trim)"; refresh() } }
        val exp = Button(this).apply { text = "Export"; isAllCaps = false; setOnClickListener { export() } }
        root.addView(img, LinearLayout.LayoutParams(-1, 0, 1f)); root.addView(info); root.addView(tl, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(this).apply { text = "Drag a handle. Hold it for 1 s to refine frame by frame; push to the screen edge to scroll."; setTextColor(Color.GRAY); textSize = 12f })
        root.addView(modeBtn); root.addView(exp)
        setContentView(root)
        mmr.setDataSource(src.absolutePath)
        durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        exec.execute {
            frames = readFrameTimes(src)
            runOnUiThread {
                tl.n = frames.size; tl.startIdx = 0; tl.endIdx = (frames.size - 1).coerceAtLeast(0)
                tl.onHandle = { show(it) }; tl.onChanged = { refresh() }
                refresh(); show(0)
            }
        }
    }

    private fun readFrameTimes(f: File): LongArray {
        val ex = MediaExtractor(); ex.setDataSource(f.absolutePath)
        val t = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        ex.selectTrack(t)
        val list = ArrayList<Long>()
        while (true) { val ts = ex.sampleTime; if (ts < 0) break; list += ts; ex.advance() }
        ex.release(); list.sort(); return list.toLongArray()   // sorted: B-frame order safe
    }

    private fun show(idx: Int) {
        if (frames.isEmpty()) return
        val id = req.incrementAndGet()
        exec.execute {
            if (id != req.get()) return@execute                     // newer request queued, skip this one
            val bm: Bitmap? = mmr.getFrameAtTime(frames[idx.coerceIn(0, frames.size - 1)], MediaMetadataRetriever.OPTION_CLOSEST)
            if (id == req.get()) runOnUiThread { img.setImageBitmap(bm) }
        }
    }

    private fun fmt(us: Long) = "%d:%02d.%03d".format(us / 60_000_000, us / 1_000_000 % 60, us / 1000 % 1000)
    private fun refresh() {
        if (frames.isEmpty()) return
        val s = tl.startIdx; val e = tl.endIdx
        info.text = "Start: frame $s (${fmt(frames[s])})   End: frame $e (${fmt(frames[e])})\n" +
            if (cutMode) "Removes ${e - s + 1} frames" else "Keeps ${e - s + 1} frames"
    }

    private fun clip(startMs: Long, endMs: Long) = EditedMediaItem.Builder(
        MediaItem.Builder().setUri(Uri.fromFile(src)).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()).build()).build()

    private fun export() {
        val s = tl.startIdx; val e = tl.endIdx
        // millisecond clipping: start rounds up to the first kept frame, end sits on the next frame's time
        fun ms(us: Long) = Math.ceil(us / 1000.0).toLong()
        val endExclusive = if (e + 1 < frames.size) ms(frames[e + 1]) else durationMs
        val items = ArrayList<EditedMediaItem>()
        if (!cutMode) items += clip(ms(frames[s]), endExclusive)
        else {
            if (s > 0) items += clip(0, ms(frames[s]))
            if (endExclusive < durationMs) items += clip(endExclusive, durationMs)
        }
        if (items.isEmpty()) { Toast.makeText(this, "Nothing would be left.", Toast.LENGTH_SHORT).show(); return }
        val out = File(src.parentFile, src.nameWithoutExtension + (if (cutMode) "_cut" else "_trim") + ".mp4")
        Toast.makeText(this, "Exporting…", Toast.LENGTH_SHORT).show()
        val comp = Composition.Builder(EditedMediaItemSequence(items)).build()
        Transformer.Builder(this).addListener(object : Transformer.Listener {
            override fun onCompleted(c: Composition, r: ExportResult) { Toast.makeText(this@TrimActivity, "Saved ${out.name}", Toast.LENGTH_LONG).show(); finish() }
            override fun onError(c: Composition, r: ExportResult, ex: ExportException) { Toast.makeText(this@TrimActivity, "Export failed: ${ex.message}", Toast.LENGTH_LONG).show() }
        }).build().start(comp, out.absolutePath)
    }

    override fun onDestroy() { exec.shutdownNow(); mmr.release(); super.onDestroy() }
}
