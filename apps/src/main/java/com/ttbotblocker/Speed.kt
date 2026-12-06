package com.ttbotblocker

/**
 * Empat mod speed. Delay antara langkah dirandom antara min-max supaya tak nampak robotik.
 * restEvery/restSec = rehat automatik tiap N akaun supaya TikTok tak limit akaun kau.
 */
enum class Speed(val label: String, val minMs: Long, val maxMs: Long, val restEvery: Int, val restSec: Int) {
    SLOW("Slow", 3500, 6000, 30, 60),     // paling selamat
    NORMAL("Normal", 1800, 3200, 60, 30),
    FAST("Fast", 900, 1600, 100, 20),     // risiko TikTok limit lebih tinggi
    TURBO("Turbo", 300, 550, 120, 20)     // paling laju, risiko limit paling tinggi
}
