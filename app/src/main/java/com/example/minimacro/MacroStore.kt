
package com.example.minimacro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import java.io.File
import java.io.FileOutputStream

object MacroStore {
    @Volatile var template: Bitmap? = null
    @Volatile var searchZone: Rect? = null
    @Volatile var delayMs: Long = 500L
    @Volatile var running: Boolean = false

    fun saveTemplate(ctx: Context, bmp: Bitmap) {
        template = bmp
        try {
            FileOutputStream(File(ctx.filesDir, "template.png")).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } catch (_: Throwable) {}
    }

    fun saveZone(ctx: Context, r: Rect) {
        searchZone = r
        try {
            File(ctx.filesDir, "zone.txt").writeText("${r.left},${r.top},${r.right},${r.bottom}")
        } catch (_: Throwable) {}
    }

    fun load(ctx: Context) {
        if (template == null) {
            val tf = File(ctx.filesDir, "template.png")
            if (tf.exists()) {
                template = BitmapFactory.decodeFile(tf.absolutePath)
            }
        }
        if (searchZone == null) {
            val zf = File(ctx.filesDir, "zone.txt")
            if (zf.exists()) {
                val p = zf.readText().trim().split(",").mapNotNull { it.toIntOrNull() }
                if (p.size == 4) {
                    searchZone = Rect(p[0], p[1], p[2], p[3])
                }
            }
        }
    }
}
