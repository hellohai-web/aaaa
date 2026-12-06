package com.ttbotblocker

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        status = TextView(this).apply { textSize = 16f }
        val help = TextView(this).apply {
            textSize = 14f
            text = "Cara guna:\n" +
                "1. Tekan 'Allow restricted settings' kalau Accessibility nampak kelabu (Android 13+ untuk app sideload).\n" +
                "2. Buka Accessibility, cari 'TT Bot Blocker', hidupkan.\n" +
                "3. Buka TikTok, pergi senarai Followers kau.\n" +
                "4. Popup kecil akan keluar. Pilih Slow/Normal/Fast, tekan Start.\n" +
                "5. Tekan Stop bila-bila masa."
        }
        val b1 = Button(this).apply {
            text = "Allow restricted settings (App info)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
        val b2 = Button(this).apply {
            text = "Buka Accessibility settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        root.addView(status); root.addView(help); root.addView(b1); root.addView(b2)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(packageName) == true
        status.text = if (enabled) "Service: HIDUP" else "Service: belum hidup"
    }
}
