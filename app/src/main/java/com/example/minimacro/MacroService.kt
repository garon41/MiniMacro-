package com.example.minimacro

import android.app.*
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.*
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import kotlin.math.abs

class MacroService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var panel: LinearLayout? = null
    private var statusView: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var screenW = 0
    private var screenH = 0
    private var lastFrame: Bitmap? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        MacroStore.load(this)
        val code = intent?.getIntExtra("code", Activity.RESULT_CANCELED) ?: return START_NOT_STICKY
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra("data", Intent::class.java)
        } else {
            intent.getParcelableExtra("data")
        } ?: return START_NOT_STICKY

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(dm)
        screenW = dm.widthPixels
        screenH = dm.heightPixels

        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(code, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 3)
        imageReader?.setOnImageAvailableListener({ reader ->
            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val p = img.planes[0]
                val pad = p.rowStride - p.pixelStride * screenW
                val raw = Bitmap.createBitmap(screenW + pad / p.pixelStride, screenH, Bitmap.Config.ARGB_8888)
                raw.copyPixelsFromBuffer(p.buffer)
                val clean = if (raw.width == screenW) raw else Bitmap.createBitmap(raw, 0, 0, screenW, screenH).also { raw.recycle() }
                val old = lastFrame
                lastFrame = clean
                if (old != null && old !== clean && !old.isRecycled) old.recycle()
            } catch (_: Throwable) {
            } finally {
                img.close()
            }
        }, handler)

        virtualDisplay = projection?.createVirtualDisplay(
            "MiniMacroCapture", screenW, screenH, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader!!.surface, null, handler
        )
        showPanel()
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("mm", "MiniMacro", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "mm")
            .setContentTitle("MiniMacro активен")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        startForeground(1, note)
    }

    private fun setStatus(msg: String) { statusView?.text = msg }

        private fun showPanel() {
        if (panel != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val bg = GradientDrawable().apply {
            setColor(Color.argb(215, 25, 25, 25))
            setStroke(8, Color.RED)
            cornerRadius = 14f
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(16, 16, 16, 16)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 20; y = 220 }

        val drag = TextView(this).apply {
            text = "⠿ ТЯНИ"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(190, 30, 30))
            setPadding(16, 10, 16, 10)
            var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_DOWN) {
                    ix = params.x; iy = params.y; tx = ev.rawX; ty = ev.rawY; true
                } else if (ev.action == MotionEvent.ACTION_MOVE) {
                    params.x = ix + (ev.rawX - tx).toInt()
                    params.y = iy + (ev.rawY - ty).toInt()
                    wm.updateViewLayout(box, params); true
                } else false
            }
        }
        val st = TextView(this).apply {
            text = if (MacroStore.template != null) "Загружен" else "Готов"
            setTextColor(Color.WHITE); textSize = 11f
        }
        statusView = st

        val btnCrop = Button(this).apply {
            text = "Шаблон"
            setOnClickListener {
                box.visibility = View.GONE
                RegionOverlay(this@MacroService, "Выдели кнопку") { rect ->
                    if (rect == null) { box.visibility = View.VISIBLE; return@RegionOverlay }
                    handler.postDelayed({
                        val frame = lastFrame?.takeIf { !it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false)
                        box.visibility = View.VISIBLE
                        if (frame == null) { setStatus("Нет кадра"); return@postDelayed }
                        val s = clamp(rect, frame.width, frame.height)
                        if (s.width() > 5 && s.height() > 5) {
                            MacroStore.saveTemplate(this@MacroService, Bitmap.createBitmap(frame, s.left, s.top, s.width(), s.height()))
                            setStatus("Шаблон ${s.width()}x${s.height()}")
                        }
                        frame.recycle()
                    }, 350L)
                }.show()
            }
        }
        val btnZone = Button(this).apply {
            text = "Зона"
            setOnClickListener {
                box.visibility = View.GONE
                RegionOverlay(this@MacroService, "Выдели зону") { rect ->
                    box.visibility = View.VISIBLE
                    if (rect != null) {
                        MacroStore.saveZone(this@MacroService, rect)
                        setStatus("Зона ${rect.width()}x${rect.height()}")
                    }
                }.show()
            }
        }
        val btnRun = Button(this).apply {
            text = "Старт"
            setOnClickListener {
                if (MacroStore.running) {
                    MacroStore.running = false; text = "Старт"; setStatus("Стоп")
                } else if (MacroStore.template == null) {
                    setStatus("Нет шаблона")
                } else {
                    MacroStore.running = true; text = "Стоп"; setStatus("Ищу...")
                    handler.post(loopTask)
                }
            }
        }
        box.addView(drag); box.addView(st); box.addView(btnCrop); box.addView(btnZone); box.addView(btnRun)
        wm.addView(box, params)
        panel = box
    }

    private val loopTask = object : Runnable {
        override fun run() {
            if (!MacroStore.running) return
            val tpl = MacroStore.template
            val src = lastFrame
            if (tpl == null) setStatus("Нет шаблона")
            else if (src == null || src.isRecycled) setStatus("Нет кадра")
            else {
                val frame = src.copy(Bitmap.Config.ARGB_8888, false)
                val raw = clamp(MacroStore.searchZone ?: Rect(0, 0, frame.width, frame.height), frame.width, frame.height)
                val zone = if (raw.width() >= tpl.width && raw.height() >= tpl.height) raw else Rect(0, 0, frame.width, frame.height)
                val (pt, err) = find(frame, tpl, zone)
                frame.recycle()
                val acc = ClickAccessibilityService.instance
                if (pt == null) setStatus("Не найдено ($err)")
                else if (acc == null) setStatus("Выкл. спецвозм.")
                else { acc.tap(pt.x.toFloat(), pt.y.toFloat()); setStatus("Клик ${pt.x},${pt.y}") }
            }
            handler.postDelayed(this, MacroStore.delayMs.coerceAtLeast(100L))
        }
    }

    private fun clamp(r: Rect, w: Int, h: Int) = Rect(
        r.left.coerceIn(0, w - 1), r.top.coerceIn(0, h - 1),
        r.right.coerceIn(1, w), r.bottom.coerceIn(1, h)
    )

    private fun find(screen: Bitmap, tpl: Bitmap, zone: Rect): Pair<Point?, Int> {
        val tw = tpl.width; val th = tpl.height
        val maxX = zone.right - tw; val maxY = zone.bottom - th
        if (maxX < zone.left || maxY < zone.top) return Pair(null, 999)
        val sx = (tw / 8).coerceAtLeast(1); val sy = (th / 8).coerceAtLeast(1)
        var bestErr = Int.MAX_VALUE; var bx = -1; var by = -1
        var y = zone.top
        while (y <= maxY) {
            var x = zone.left
            while (x <= maxX) {
                var err = 0; var cnt = 0; var ty = 0
                while (ty < th) {
                    var tx = 0
                    while (tx < tw) {
                        val c1 = screen.getPixel(x + tx, y + ty)
                        val c2 = tpl.getPixel(tx, ty)
                        err += abs(Color.red(c1) - Color.red(c2)) + abs(Color.green(c1) - Color.green(c2)) + abs(Color.blue(c1) - Color.blue(c2))
                        cnt++; tx += sx
                    }
                    ty += sy
                }
                val avg = err / cnt.coerceAtLeast(1)
                if (avg < bestErr) { bestErr = avg; bx = x + tw / 2; by = y + th / 2 }
                x += 4
            }
            y += 4
        }
        return if (bestErr <= 55 && bx >= 0) Pair(Point(bx, by), bestErr) else Pair(null, bestErr)
    }

    override fun onDestroy() {
        MacroStore.running = false
        handler.removeCallbacksAndMessages(null)
        panel?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        virtualDisplay?.release(); imageReader?.close(); projection?.stop()
        lastFrame?.let { if (!it.isRecycled) it.recycle() }
        super.onDestroy()
    }
}

