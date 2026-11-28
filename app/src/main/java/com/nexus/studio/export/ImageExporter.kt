package com.nexus.studio.export

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/** Saves captured GL bitmaps to disk as PNG/JPEG. */
object ImageExporter {

    fun savePng(bitmap: Bitmap, file: File, transparent: Boolean = false): File {
        FileOutputStream(file).use { out ->
            if (transparent && bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } else {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        return file
    }

    fun saveJpeg(bitmap: Bitmap, file: File, quality: Int = 95): File {
        FileOutputStream(file).use { out ->
            // JPEG has no alpha: flatten onto dark studio background
            val flat = if (bitmap.hasAlpha()) {
                val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                val pixels = IntArray(copy.width * copy.height)
                copy.getPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
                for (i in pixels.indices) {
                    val a = (pixels[i] ushr 24) and 0xFF
                    if (a < 255) {
                        val bg = 0x15181E
                        val br = (bg shr 16) and 0xFF; val bgG = (bg shr 8) and 0xFF; val bgB = bg and 0xFF
                        val r = (((pixels[i] shr 16) and 0xFF) * a + br * (255 - a)) / 255
                        val g = (((pixels[i] shr 8) and 0xFF) * a + bgG * (255 - a)) / 255
                        val b = ((pixels[i] and 0xFF) * a + bgB * (255 - a)) / 255
                        pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                copy.setPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
                copy
            } else bitmap
            flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        return file
    }
}
