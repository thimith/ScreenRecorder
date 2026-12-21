package com.thierry.rec

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import java.io.File

/**
 * Screen -> H.264 and (internal audio + mic mixed) -> AAC, muxed to MP4.
 * Pause drops frames/samples and shifts later timestamps so playback has no gap.
 */
class Recorder(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val prefs: Prefs,
    private val out: File,
) {
    @Volatile var paused = false
    @Volatile private var running = false
    private var pauseStartUs = 0L
    private var pausedTotalUs = 0L
    private var baseUs = 0L

    private lateinit var vEnc: MediaCodec
    private lateinit var aEnc: MediaCodec
    private lateinit var muxer: MediaMuxer
    private var vTrack = -1; private var aTrack = -1
    private var muxStarted = false
    private val muxLock = Object()
    private var vd: VirtualDisplay? = null
    private val threads = mutableListOf<Thread>()
    private var internalRec: AudioRecord? = null
    private var micRec: AudioRecord? = null
    private val withAudio = prefs.internalAudio || prefs.mic

    private fun nowUs() = System.nanoTime() / 1000
    private fun ptsUs() = nowUs() - baseUs - pausedTotalUs

    fun start() {
        val dm: DisplayMetrics = ctx.resources.displayMetrics
        val ratio = dm.widthPixels.toFloat() / dm.heightPixels
        // height setting applies to the short side so portrait/landscape both work
        val short = prefs.height
        val (w, h) = if (ratio < 1) even(short) to even((short / ratio).toInt()) else even((short * ratio).toInt()) to even(short)

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, prefs.bitrateMbps * 1_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, prefs.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000 / prefs.fps.coerceAtLeast(1) * 2)
        }
        vEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        vEnc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = vEnc.createInputSurface()
        vEnc.start()

        vd = projection.createVirtualDisplay("rec", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)

        muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        if (withAudio) setupAudio()
        baseUs = nowUs(); running = true
        threads += Thread({ drainVideo() }, "vdrain").also { it.start() }
        if (withAudio) threads += Thread({ audioLoop() }, "aloop").also { it.start() }
    }

    private fun even(v: Int) = v and 1.inv()

    private val SR = 44100
    private fun setupAudio() {
        val af = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val buf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 4
        if (prefs.internalAudio) {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            internalRec = AudioRecord.Builder().setAudioFormat(af).setBufferSizeInBytes(buf)
                .setAudioPlaybackCaptureConfig(cfg).build()
        }
        if (prefs.mic) {
            micRec = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(af).setBufferSizeInBytes(buf).build()
        }
        val afmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }
        aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        aEnc.configure(afmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        aEnc.start()
        internalRec?.startRecording(); micRec?.startRecording()
    }

    private fun startMuxerIfReady() = synchronized(muxLock) {
        if (!muxStarted && vTrack >= 0 && (!withAudio || aTrack >= 0)) { muxer.start(); muxStarted = true }
    }

    private fun drainVideo() {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val i = vEnc.dequeueOutputBuffer(info, 10_000)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { synchronized(muxLock) { vTrack = muxer.addTrack(vEnc.outputFormat) }; startMuxerIfReady() }
                i >= 0 -> {
                    val data = vEnc.getOutputBuffer(i)!!
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!isConfig && info.size > 0 && !paused) {
                        // spin until audio track is registered so the first frames aren't lost
                        var tries = 0
                        while (!muxStarted && tries++ < 200) Thread.sleep(5)
                        if (muxStarted) {
                            info.presentationTimeUs = (info.presentationTimeUs - baseUs - pausedTotalUs).coerceAtLeast(0)
                            synchronized(muxLock) { muxer.writeSampleData(vTrack, data, info) }
                        }
                    }
                    vEnc.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun audioLoop() {
        val a = ShortArray(2048); val b = ShortArray(2048)
        val info = MediaCodec.BufferInfo()
        var eosSent = false
        while (true) {
            if (!running && !eosSent) {
                val ix = aEnc.dequeueInputBuffer(10_000)
                if (ix >= 0) { aEnc.queueInputBuffer(ix, 0, 0, ptsUs().coerceAtLeast(0), MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosSent = true }
            }
            if (running) {
                var n = 0
                val na = internalRec?.read(a, 0, a.size) ?: 0
                val nb = micRec?.read(b, 0, b.size) ?: 0
                n = maxOf(na, nb).coerceAtLeast(0)
                if (n > 0 && !paused) {
                    val mix = ByteArray(n * 2)
                    for (k in 0 until n) {
                        val s = (if (k < na) a[k].toInt() else 0) + (if (k < nb) b[k].toInt() else 0)
                        val c = s.coerceIn(-32768, 32767)
                        mix[k * 2] = (c and 0xff).toByte(); mix[k * 2 + 1] = (c shr 8).toByte()
                    }
                    val ix = aEnc.dequeueInputBuffer(10_000)
                    if (ix >= 0) {
                        val ib = aEnc.getInputBuffer(ix)!!; ib.clear(); ib.put(mix)
                        aEnc.queueInputBuffer(ix, 0, mix.size, ptsUs().coerceAtLeast(0), 0)
                    }
                }
            }
            val o = aEnc.dequeueOutputBuffer(info, 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { synchronized(muxLock) { aTrack = muxer.addTrack(aEnc.outputFormat) }; startMuxerIfReady() }
            else if (o >= 0) {
                val d = aEnc.getOutputBuffer(o)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && muxStarted)
                    synchronized(muxLock) { muxer.writeSampleData(aTrack, d, info) }
                aEnc.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    fun pause() { if (!paused) { pauseStartUs = nowUs(); paused = true } }
    fun resume() { if (paused) { pausedTotalUs += nowUs() - pauseStartUs; paused = false } }

    fun stop() {
        if (!running) return
        if (paused) resume()
        running = false
        try { vEnc.signalEndOfInputStream() } catch (_: Exception) {}
        threads.forEach { it.join(3000) }
        try { internalRec?.stop(); internalRec?.release(); micRec?.stop(); micRec?.release() } catch (_: Exception) {}
        vd?.release()
        try { vEnc.stop(); vEnc.release() } catch (_: Exception) {}
        if (withAudio) try { aEnc.stop(); aEnc.release() } catch (_: Exception) {}
        try { synchronized(muxLock) { if (muxStarted) muxer.stop() }; muxer.release() } catch (_: Exception) {}
        projection.stop()
    }
}
