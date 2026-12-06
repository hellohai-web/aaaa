package com.ttbotblocker

/** Tiga mod speed. Delay antara setiap langkah dirandom antara min-max supaya tak nampak robotik. */
enum class Speed(val label: String, val minMs: Long, val maxMs: Long) {
    SLOW("Slow", 3500, 6000),     // paling selamat
    NORMAL("Normal", 1800, 3200),
    FAST("Fast", 900, 1600)       // risiko TikTok limit akaun lebih tinggi
}
