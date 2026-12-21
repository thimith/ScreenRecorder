package com.thierry.rec

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import java.io.File

/** Recordings folder plus a trash folder that keeps deleted files for 3 days. */
object Library {
    private const val TRASH_DAYS = 3L
    fun trashDir(c: Context) = File(RecorderService.recDir(c).parentFile, "trash").apply { mkdirs() }
    fun recordings(c: Context) = RecorderService.recDir(c).listFiles { f -> f.extension == "mp4" }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun trashed(c: Context) = trashDir(c).listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun toTrash(c: Context, f: File) { val t = File(trashDir(c), f.name); f.renameTo(t); t.setLastModified(System.currentTimeMillis()) }
    fun restore(c: Context, f: File) { val t = File(RecorderService.recDir(c), f.name); f.renameTo(t) }
    fun purge(c: Context) {
        val cutoff = System.currentTimeMillis() - TRASH_DAYS * 24 * 3600 * 1000
        trashDir(c).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }
    fun daysLeft(f: File): Int {
        val left = TRASH_DAYS * 24 * 3600 * 1000 - (System.currentTimeMillis() - f.lastModified())
        return ((left + 86_399_999) / 86_400_000).toInt().coerceAtLeast(0)
    }
    fun saveToGallery(c: Context, f: File) {
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, f.name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Rec")
        }
        val uri = c.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: return
        c.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
    }
}
