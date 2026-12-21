package com.thierry.rec

import android.content.Context

/** All user settings in one place. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("rec", Context.MODE_PRIVATE)

    // Presets: label -> (height, fps, bitrate Mbps)
    companion object {
        val PRESETS = linkedMapOf(
            "Light (720p / 30fps)" to Triple(720, 30, 4),
            "Balanced (1080p / 30fps)" to Triple(1080, 30, 8),
            "Smooth (1080p / 60fps)" to Triple(1080, 60, 12),
        )
        val HEIGHTS = listOf(240, 360, 480, 720, 1080)
        val FPS = listOf(15, 24, 30, 60)
    }

    var height: Int get() = p.getInt("height", 1080); set(v) = p.edit().putInt("height", v).apply()
    var fps: Int get() = p.getInt("fps", 30); set(v) = p.edit().putInt("fps", v).apply()
    var bitrateMbps: Int get() = p.getInt("bitrate", 8); set(v) = p.edit().putInt("bitrate", v).apply()
    var internalAudio: Boolean get() = p.getBoolean("internal", true); set(v) = p.edit().putBoolean("internal", v).apply()
    var mic: Boolean get() = p.getBoolean("mic", false); set(v) = p.edit().putBoolean("mic", v).apply()
    var countdown: Int get() = p.getInt("countdown", 3); set(v) = p.edit().putInt("countdown", v).apply()
    var ballSizeDp: Int get() = p.getInt("ballSize", 52); set(v) = p.edit().putInt("ballSize", v).apply()
    var ballOpacity: Int get() = p.getInt("ballOpacity", 80); set(v) = p.edit().putInt("ballOpacity", v).apply() // 20..100
    var facecam: Boolean get() = p.getBoolean("facecam", false); set(v) = p.edit().putBoolean("facecam", v).apply()
    var frontCam: Boolean get() = p.getBoolean("frontCam", true); set(v) = p.edit().putBoolean("frontCam", v).apply()
    var drawFade: Boolean get() = p.getBoolean("drawFade", true); set(v) = p.edit().putBoolean("drawFade", v).apply()
    var camX: Int get() = p.getInt("camX", 40); set(v) = p.edit().putInt("camX", v).apply()
    var camY: Int get() = p.getInt("camY", 300); set(v) = p.edit().putInt("camY", v).apply()
}
