package com.michat.automator.data

import java.util.Locale

/** Cara sebuah aturan dicocokkan dengan pesan masuk */
enum class MatchMode(val label: String, val hint: String) {
    EXACT("Persis", "Pesan harus sama persis dengan salah satu kata (\"p\" cuma cocok sama \"p\")"),
    CONTAINS("Ada katanya", "Kata/frasa muncul utuh di pesan (\"lagi dimana\" cocok sama \"dimana\")"),
    FUZZY("Fleksibel", "Tahan beda spasi, huruf vokal ilang & salah ketik (\"di mna\", \"dmna\" cocok sama \"dimana\")");

    companion object {
        fun from(value: String?): MatchMode = values().firstOrNull { it.name == value } ?: FUZZY
    }
}

/**
 * Pencocokan pesan masuk dengan kata pemicu. Tanpa dependensi Android supaya bisa diuji unit.
 *
 * FUZZY bekerja per "jendela" 1–3 kata berurutan di pesan, lalu dianggap cocok kalau:
 *  - digabung tanpa spasi sama dengan pemicu ("di mana" = "dimana"), atau
 *  - "kerangka"-nya sama: huruf pertama + konsonan ("dimana" → "dmn"; "di mna", "dmna" → "dmn"),
 *    huruf pertama tetap dipakai supaya "admin" ("admn") tidak dikira "dimana", atau
 *  - salah ketik kecil (jarak edit ≤1, atau ≤2 untuk kata panjang).
 * Pemicu yang sangat pendek ("p", "wa") tidak diproses fleksibel, biar tidak nyasar.
 */
object ReplyMatcher {

    private val VOWELS = setOf('a', 'i', 'u', 'e', 'o')

    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")   // buang tanda baca & emoji
            .replace(Regex("(\\p{L})\\1{2,}"), "$1")      // "haiiii" → "hai", "pppp" → "p"
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Rapikan huruf dobel: "pp" → "p", "dimanaa" → "dimana" */
    private fun collapse(s: String) = s.replace(Regex("(\\p{L})\\1+"), "$1")

    /** Huruf pertama + konsonan (tanpa vokal & spasi), huruf dobel dirapikan */
    fun skeleton(s: String): String {
        val c = collapse(s.replace(" ", ""))
        if (c.isEmpty()) return ""
        return collapse(c.first() + c.drop(1).filter { it !in VOWELS })
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }

    fun matches(message: String, trigger: String, mode: MatchMode): Boolean {
        val msg = normalize(message)
        val t = normalize(trigger)
        if (msg.isEmpty() || t.isEmpty()) return false
        val msgC = collapse(msg)
        val tC = collapse(t)

        // Persis (huruf dobel dianggap sama: "pp" = "p")
        if (msg == t || msgC == tC) return true
        if (mode == MatchMode.EXACT) return false

        // Ada katanya: kata/frasa utuh di pesan
        if (" $msg ".contains(" $t ") || " $msgC ".contains(" $tC ")) return true
        if (mode == MatchMode.CONTAINS) return false

        // Fleksibel
        val tCompact = tC.replace(" ", "")
        if (tCompact.length <= 2) return false
        val tSkel = skeleton(tC)
        val words = msgC.split(" ").filter { it.isNotEmpty() }
        val maxTypos = when {
            tCompact.length >= 9 -> 2
            tCompact.length >= 5 -> 1
            else -> 0
        }
        for (size in 1..minOf(3, words.size)) {
            for (i in 0..words.size - size) {
                val window = words.subList(i, i + size).joinToString("")
                if (kotlin.math.abs(window.length - tCompact.length) > 3) continue
                if (window == tCompact) return true
                if (tSkel.length >= 3 && skeleton(window) == tSkel) return true
                if (maxTypos > 0 && levenshtein(window, tCompact) <= maxTypos) return true
            }
        }
        return false
    }

    /** Pemicu pertama yang cocok (buat ditampilkan di layar "Coba"), atau null */
    fun firstMatch(message: String, triggers: List<String>, mode: MatchMode): String? =
        triggers.firstOrNull { matches(message, it, mode) }
}
