package com.ttbotblocker

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var listInfo: TextView

    companion object { private const val PICK = 101 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        status = TextView(this).apply { textSize = 16f }
        listInfo = TextView(this).apply { textSize = 15f; setPadding(0, pad / 2, 0, pad / 2) }
        val help = TextView(this).apply {
            textSize = 14f
            text = "Cara guna:\n" +
                "1. Tekan 'Allow restricted settings' kalau Accessibility nampak kelabu (Android 13+ untuk app sideload).\n" +
                "2. Buka Accessibility, cari 'TT Bot Blocker', hidupkan.\n" +
                "3. (Pilihan) Upload list username .txt kat bawah. Satu @username satu baris, baris # diabaikan.\n" +
                "4. Buka TikTok, pergi senarai Followers kau.\n" +
                "5. Popup kecil keluar. Pilih speed, pilih mod List atau Auto-detect, tekan Start.\n" +
                "6. Tekan Stop bila-bila masa. Progress list disimpan, boleh sambung lepas ni."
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
        val b3 = Button(this).apply {
            text = "Upload list username (.txt)"
            setOnClickListener {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "text/*", "application/octet-stream"))
                }
                startActivityForResult(i, PICK)
            }
        }
        val b4 = Button(this).apply {
            text = "Kosongkan list"
            setOnClickListener { Targets.clearList(this@MainActivity); refreshInfo() }
        }
        root.addView(status); root.addView(listInfo); root.addView(b3); root.addView(b4)
        root.addView(help); root.addView(b1); root.addView(b2)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val list = Targets.parse(text)
            if (list.isEmpty()) {
                Toast.makeText(this, "Takde username sah dalam fail tu", Toast.LENGTH_LONG).show()
            } else {
                Targets.save(this, list)
                Toast.makeText(this, "${list.size} username dimuat", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal baca fail: ${e.message}", Toast.LENGTH_LONG).show()
        }
        refreshInfo()
    }

    private fun refreshInfo() {
        val t = Targets.load(this)
        val d = Targets.loadDone(this).count { it in t }
        listInfo.text = if (t.isEmpty()) "List: kosong"
        else "List: ${t.size} username | dah block: $d | baki: ${t.size - d}"
    }

    override fun onResume() {
        super.onResume()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(packageName) == true
        status.text = if (enabled) "Service: HIDUP" else "Service: belum hidup"
        refreshInfo()
    }
}
