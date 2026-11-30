package com.saathi.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var server: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val prefs = getSharedPreferences("saathi", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (64 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
            setBackgroundColor(Color.parseColor("#FFF8F0"))
        }
        root.addView(TextView(this).apply {
            text = "Saathi"; textSize = 40f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.parseColor("#FF8A00"))
        })
        root.addView(TextView(this).apply {
            text = "Aapka phone saathi. Bas boliye, main dikhaunga ya kar dunga."
            textSize = 17f; setTextColor(Color.parseColor("#333333")); setPadding(0, 0, 0, (24 * d).toInt())
        })
        status = TextView(this).apply { textSize = 15f; setPadding(0, 0, 0, (16 * d).toInt()) }
        root.addView(status)
        fun btn(label: String, f: () -> Unit) = root.addView(Button(this).apply {
            text = label; isAllCaps = false; textSize = 17f; setOnClickListener { f() }
        })
        btn("1. Allow microphone") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        btn("2. Turn on Saathi in Accessibility") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("3. Start Saathi") {
            prefs.edit().putString("server", server.text.toString().trim()).apply()
            Net.base = server.text.toString().trim()
            startForegroundService(Intent(this, MicService::class.java))
            refresh()
            moveTaskToBack(true)
        }
        server = EditText(this).apply {
            setText(prefs.getString("server", Net.base)); textSize = 14f; gravity = Gravity.START
        }
        root.addView(TextView(this).apply { text = "\nBrain server"; textSize = 13f })
        root.addView(server)
        setContentView(root)
    }

    override fun onResume() { super.onResume(); refresh() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); refresh()
    }

    private fun refresh() {
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val a11y = SaathiService.instance != null
        status.text = "Microphone: ${if (mic) "✅" else "❌"}    Accessibility: ${if (a11y) "✅" else "❌"}    Running: ${if (MicService.running) "✅" else "❌"}"
    }
}
