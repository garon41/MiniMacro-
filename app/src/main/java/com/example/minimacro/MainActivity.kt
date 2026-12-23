package com.example.minimacro

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val reqCapture = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }

        val label = TextView(this).apply {
            text = "Пауза между действиями (мс):"
        }
        val delayInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(MacroStore.delayMs.toString())
        }

        val btnOverlay = Button(this).apply {
            text = "1. Разрешить показ поверх окон"
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }

        val btnAccess = Button(this).apply {
            text = "2. Включить спецвозможности (клики)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnStart = Button(this).apply {
            text = "3. Запустить панель"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Сначала выдай показ поверх окон", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                MacroStore.delayMs = delayInput.text.toString().toLongOrNull()?.coerceAtLeast(100L) ?: 500L
                val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(mgr.createScreenCaptureIntent(), reqCapture)
            }
        }

        root.addView(label)
        root.addView(delayInput)
        root.addView(btnOverlay)
        root.addView(btnAccess)
        root.addView(btnStart)
        setContentView(root)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCapture && resultCode == RESULT_OK && data != null) {
            val svc = Intent(this, MacroService::class.java).apply {
                putExtra("code", resultCode)
                putExtra("data", data)
            }
            startForegroundService(svc)
            moveTaskToBack(true)
        }
    }
}

