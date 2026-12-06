package com.ttbotblocker

import android.content.Context
import java.io.File

/** Simpan list username yang di-upload + progress (siapa dah di-block) dalam fail dalaman app. */
object Targets {
    private val validRe = Regex("^[a-z0-9._]{1,30}$")
    private val splitRe = Regex("[\\s,;]+")

    private fun file(c: Context, name: String) = File(c.filesDir, name)

    /** Baca teks .txt. Baris bermula '#' (header export) diabaikan. @ di depan dibuang, huruf kecil, buang duplicate. */
    fun parse(text: String): LinkedHashSet<String> {
        val out = LinkedHashSet<String>()
        for (line in text.lineSequence()) {
            val s = line.trim()
            if (s.isEmpty() || s.startsWith("#")) continue
            for (tok in s.split(splitRe)) {
                val u = tok.removePrefix("@").lowercase()
                if (validRe.matches(u)) out.add(u)
            }
        }
        return out
    }

    fun save(c: Context, list: Set<String>) {
        file(c, "targets.txt").writeText(list.joinToString("\n"))
        clearDone(c)   // list baru = progress baru
    }

    fun load(c: Context): LinkedHashSet<String> {
        val f = file(c, "targets.txt")
        return if (f.exists()) parse(f.readText()) else LinkedHashSet()
    }

    fun clearList(c: Context) {
        file(c, "targets.txt").delete()
        clearDone(c)
    }

    fun loadDone(c: Context): HashSet<String> {
        val f = file(c, "done.txt")
        return if (f.exists()) HashSet(f.readLines().map { it.trim() }.filter { it.isNotEmpty() }) else HashSet()
    }

    fun appendDone(c: Context, u: String) { file(c, "done.txt").appendText(u + "\n") }

    fun clearDone(c: Context) { file(c, "done.txt").delete() }
}
