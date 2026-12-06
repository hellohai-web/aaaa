package com.ttbotblocker

/** Heuristik username bot/fake. Skor >= threshold dikira bot. Ubah ikut keperluan. */
object BotDetector {
    private val userRe = Regex("^[A-Za-z0-9._]{3,30}$")
    private val spamWords = listOf(
        "promo", "giveaway", "crypto", "forex", "invest", "earnmoney", "freegift",
        "cashapp", "sugar", "slot", "casino", "judi", "togel", "onlyfans"
    )

    fun looksLikeUsername(s: String) = userRe.matches(s.removePrefix("@"))

    fun score(raw: String): Int {
        val u = raw.removePrefix("@").lowercase()
        val digits = u.count { it.isDigit() }
        val letters = u.count { it.isLetter() }
        var s = 0
        if (Regex("^user\\d{5,}$").matches(u)) s += 5                 // user1234567
        if (Regex("^[a-z]+\\d{8,}$").matches(u)) s += 3               // nama + 8 digit atau lebih
        else if (Regex("^[a-z._]+\\d{5,7}$").matches(u)) s += 2
        if (u.length >= 8 && digits.toDouble() / u.length >= 0.6) s += 3
        if (u.length >= 8 && letters >= 8 && u.none { it in "aeiou" }) s += 2   // huruf rawak tanpa vokal
        if (u.length >= 22) s += 1
        if (Regex("[._]{2,}").containsMatchIn(u)) s += 1
        if (spamWords.any { u.contains(it) }) s += 2
        return s
    }

    fun isBot(raw: String, threshold: Int = 3) = looksLikeUsername(raw) && score(raw) >= threshold
}
