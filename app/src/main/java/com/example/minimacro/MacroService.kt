package com.example.minimacro

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.math.abs

class MacroService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var panel: LinearLayout? = null
    private val handler = Handler(Looper.getMainLooper())
    private var screenW = 0
    private var screenH = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        val code = intent?.getIntExtra("code", Activity.RESULT_CANCELED) ?: return START_NOT_STICKY
        val data = intent.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY

        val metrics = resources.displayMetrics
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels

        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(code, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, handler)

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection?.createVirtualDisplay(
            "MiniMacroCapture",
            screenW,
            screenH,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )

        showFloatingPanel()
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val chId = "minimacro_channel"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(chId, "MiniMacro", NotificationManager.IMPORTANCE_LOW)
        )
        val note = Notification.Builder(this, chId)
            .setContentTitle("MiniMacro активен")
            .setContentText("Плавающая панель поверх экрана")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        startForeground(1, note)
    }

    private fun showFloatingPanel() {
        if (panel != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(200, 25, 25, 25))
            setPadding(12, 12, 12, 12)
        }

        val btnCrop = Button(this).apply {
            text = "Шаблон"
            setOnClickListener {
                RegionOverlay(this@MacroService, "Выдели кнопку для поиска") { rect ->
                    handler.postDelayed({
                        val frame = grabScreen() ?: return@postDelayed
                        val safe = clampRect(rect, frame.width, frame.height)
                        if (safe.width() > 5 && safe.height() > 5) {
                            MacroStore.template = Bitmap.createBitmap(
                                frame, safe.left, safe.top, safe.width(), safe.height()
                            )
                            Toast.makeText(this@MacroService, "Шаблон сохранён", Toast.LENGTH_SHORT).show()
                        }
                        frame.recycle()
                    }, 120L)
                }.show()
            }
        }

        val btnZone = Button(this).apply {
            text = "Зона"
            setOnClickListener {
                RegionOverlay(this@MacroService, "Выдели зону поиска") { rect ->
                    MacroStore.searchZone = rect
                    Toast.makeText(this@MacroService, "Зона сохранена", Toast.LENGTH_SHORT).show()
                }.show()
            }
        }

        val btnRun = Button(this).apply {
            text = "Старт"
            setOnClickListener {
                if (MacroStore.running) {
                    MacroStore.running = false
                    text = "Старт"
                } else {
                    if (MacroStore.template == null) {
                        Toast.makeText(this@MacroService, "Сначала вырежи шаблон", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    MacroStore.running = true
                    text = "Стоп"
                    handler.post(loopTask)
                }
            }
        }

        box.addView(btnCrop)
        box.addView(btnZone)
        box.addView(btnRun)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 220
        }
        wm.addView(box, params)
        panel = box
    }

    private val loopTask = object : Runnable {
        override fun run() {
            if (!MacroStore.running) return
            val tpl = MacroStore.template
            if (tpl != null) {
                val frame = grabScreen()
                if (frame != null) {
                    val zone = clampRect(
                        MacroStore.searchZone ?: Rect(0, 0, frame.width, frame.height),
                        frame.width,
                        frame.height
                    )
                    val hit = findTemplate(frame, tpl, zone)
                    frame.recycle()
                    if (hit != null) {
                        ClickAccessibilityService.instance?.tap(hit.x.toFloat(), hit.y.toFloat())
                    }
                }
            }
            handler.postDelayed(this, MacroStore.delayMs.coerceAtLeast(100L))
        }
    }

    private fun grabScreen(): Bitmap? {
        val image = imageReader?.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes[0]
            val buf = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * screenW
            val raw = Bitmap.createBitmap(
                screenW + rowPadding / pixelStride,
                screenH,
                Bitmap.Config.ARGB_8888
            )
            raw.copyPixelsFromBuffer(buf)
            val cropped = Bitmap.createBitmap(raw, 0, 0, screenW, screenH)
            if (cropped != raw) raw.recycle()
            cropped
        } finally {
            image.close()
        }
    }

    private fun clampRect(r: Rect, w: Int, h: Int): Rect = Rect(
        r.left.coerceIn(0, w - 1),
        r.top.coerceIn(0, h - 1),
        r.right.coerceIn(1, w),
        r.bottom.coerceIn(1, h)
    )

    private fun findTemplate(screen: Bitmap, tpl: Bitmap, zone: Rect): Point? {
        val tw = tpl.width
        val th = tpl.height
        val maxX = zone.right - tw
        val maxY = zone.bottom - th
        if (maxX < zone.left || maxY < zone.top) return null

        val sxStep = (tw / 6).coerceAtLeast(1)
        val syStep = (th / 6).coerceAtLeast(1)
        val scanStep = 4

        var bestErr = Int.MAX_VALUE
        var bestX = -1
        var bestY = -1

        var y = zone.top
        while (y <= maxY) {
            var x = zone.left
            while (x <= maxX) {
                var err = 0
                var count = 0
                var ty = 0
                while (ty < th) {
                    var tx = 0
                    while (tx < tw) {
                        val c1 = screen.getPixel(x + tx, y + ty)
                        val c2 = tpl.getPixel(tx, ty)
                        err += abs(Color.red(c1) - Color.red(c2)) +
                            abs(Color.green(c1) - Color.green(c2)) +
                            abs(Color.blue(c1) - Color.blue(c2))
                        count++
                        tx += sxStep
                    }
                    ty += syStep
                }
                val avgErr = err / count.coerceAtLeast(1)
                if (avgErr < bestErr) {
                    bestErr = avgErr
                    bestX = x + tw / 2
                    bestY = y + th / 2
                }
                x += scanStep
            }
            y += scanStep
        }
        return if (bestErr <= 35 && bestX >= 0) Point(bestX, bestY) else null
    }

    override fun onDestroy() {
        MacroStore.running = false
        handler.removeCallbacksAndMessages(null)
        panel?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        super.onDestroy()
    }
}

