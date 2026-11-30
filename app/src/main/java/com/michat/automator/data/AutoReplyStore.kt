package com.michat.automator.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.Random
import java.util.UUID

/** Satu aturan auto reply: kalau pesan masuk mengandung salah satu [triggers], kirim [reply]. */
data class ReplyRule(
    val id: String = UUID.randomUUID().toString(),
    val triggers: List<String>,
    val reply: String,
    val enabled: Boolean = true
)

data class ReplyLog(val name: String, val incoming: String, val reply: String, val time: Long)

/**
 * Penyimpanan & pencocokan aturan auto reply.
 * - Pesan dinormalisasi (huruf kecil, tanpa tanda baca, huruf berulang dirapikan: "pppp" → "p", "haiii" → "hai").
 * - Trigger cocok kalau sama persis dengan pesan, atau muncul sebagai kata/frasa utuh di pesan.
 * - Aturan dicek berurutan dari atas; yang pertama cocok dipakai.
 */
object AutoReplyStore {

    private const val PREFS = "nx_autoreply"
    private const val KEY_RULES = "rules"
    private const val KEY_FALLBACK_ON = "fallback_on"
    private const val KEY_FALLBACK = "fallback"
    private const val KEY_LOG = "log"
    private const val KEY_ACC_ON = "acc_on"
    private const val KEY_ACC_REPLY = "acc_reply"
    const val DEFAULT_ACC_REPLY = "Makasih udah di-acc kak 😊 {salam kenal ya|lagi apa nih?|boleh kenalan?}"
    private const val MAX_LOG = 200

    private val random = Random()

    val DEFAULT_RULES = listOf(
        ReplyRule(
            triggers = listOf("p", "pp", "ping", "hai", "hi", "halo", "hallo", "hy", "hey", "hello", "permisi"),
            reply = "{Halo|Hai} kak 👋 {ada yang bisa dibantu?|lagi apa nih?|salam kenal ya}"
        ),
        ReplyRule(
            triggers = listOf("kenalan", "salken", "salam kenal", "boleh kenal", "kenal"),
            reply = "Salam kenal juga kak 😊 {Namanya siapa?|Asal mana?}"
        ),
        ReplyRule(
            triggers = listOf("lagi apa", "lg apa", "lg ap", "ngapain", "lagi ngapain", "sibuk"),
            reply = "{Lagi santai aja nih|Baru selesai kerja nih} kak, kamu? 😄"
        ),
        ReplyRule(
            triggers = listOf("asal mana", "dimana", "di mana", "dmn", "lokasi", "domisili"),
            reply = "Aku di sekitar sini aja kak 😊 kalau kamu?"
        ),
        ReplyRule(
            triggers = listOf("berapa", "brp", "brpa", "harga", "tarif", "price"),
            reply = "Bisa dibahas kak 😊 {mau tanya apa aja?|chat aja detailnya ya}"
        ),
        ReplyRule(
            triggers = listOf("wa", "whatsapp", "nomor", "no hp", "nomer", "line", "tele", "telegram"),
            reply = "Ngobrol di sini dulu aja ya kak 🙏"
        )
    )

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ aturan

    fun rules(ctx: Context): List<ReplyRule> {
        val raw = prefs(ctx).getString(KEY_RULES, null) ?: return DEFAULT_RULES
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val t = o.getJSONArray("t")
                ReplyRule(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    triggers = (0 until t.length()).map { t.getString(it) },
                    reply = o.getString("r"),
                    enabled = o.optBoolean("on", true)
                )
            }
        } catch (e: Exception) {
            DEFAULT_RULES
        }
    }

    fun saveRules(ctx: Context, rules: List<ReplyRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(JSONObject().put("id", r.id).put("t", JSONArray(r.triggers)).put("r", r.reply).put("on", r.enabled))
        }
        prefs(ctx).edit().putString(KEY_RULES, arr.toString()).apply()
    }

    fun resetDefaults(ctx: Context) {
        saveRules(ctx, DEFAULT_RULES)
        setAccept(ctx, true, DEFAULT_ACC_REPLY)
    }

    fun fallbackEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_FALLBACK_ON, false)
    fun fallback(ctx: Context): String =
        prefs(ctx).getString(KEY_FALLBACK, null) ?: "{Hehe iya kak|Oke kak} 😊 {terus?|cerita dong}"

    fun setFallback(ctx: Context, enabled: Boolean, text: String) {
        prefs(ctx).edit().putBoolean(KEY_FALLBACK_ON, enabled).putString(KEY_FALLBACK, text).apply()
    }

    /** Parse teks trigger dari editor: "p, hai, halo" → [p, hai, halo] */
    fun parseTriggers(text: String): List<String> =
        text.split(',', '\n').map { normalize(it) }.filter { it.isNotEmpty() }.distinct()

    // ------------------------------------------------------------------ pencocokan

    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")   // buang tanda baca & emoji
            .replace(Regex("(\\p{L})\\1{2,}"), "$1")      // "haiiii" → "hai", "pppp" → "p"
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Aturan yang cocok untuk [message], atau null. */
    fun match(ctx: Context, message: String): ReplyRule? {
        val msg = normalize(message)
        if (msg.isEmpty()) return null
        // "pp" / "ppp" juga dianggap "p"
        val collapsed = msg.replace(Regex("(\\p{L})\\1+"), "$1")
        val padded = " $msg "
        return rules(ctx).filter { it.enabled }.firstOrNull { rule ->
            rule.triggers.any { trig ->
                val t = normalize(trig)
                t.isNotEmpty() && (msg == t || collapsed == t || padded.contains(" $t "))
            }
        }
    }

    /** Balasan final untuk [message] (spintax sudah diacak), atau null kalau tidak ada yang cocok. */
    // ------------------------------------------------------------------ "Baru di-acc"

    /** Pesan otomatis MiChat waktu orang nerima kita jadi teman ("Saya lewat Pengguna di Sekitar terima kamu…") */
    fun isAcceptNotice(text: String): Boolean {
        val l = text.lowercase(Locale.ROOT)
        return l.contains("saya lewat") && (l.contains("terima kamu") || l.contains("sebagai teman") || l.contains("mulai ngobrol"))
    }

    fun acceptEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_ACC_ON, true)
    fun acceptReply(ctx: Context): String = prefs(ctx).getString(KEY_ACC_REPLY, null) ?: DEFAULT_ACC_REPLY
    fun setAccept(ctx: Context, enabled: Boolean, reply: String) {
        prefs(ctx).edit().putBoolean(KEY_ACC_ON, enabled).putString(KEY_ACC_REPLY, reply).apply()
    }

    fun replyFor(ctx: Context, message: String): String? {
        if (isAcceptNotice(message)) {
            if (!acceptEnabled(ctx)) return null
            return spin(acceptReply(ctx)).trim().takeIf { it.isNotEmpty() }
        }
        val rule = match(ctx, message)
        val template = rule?.reply ?: if (fallbackEnabled(ctx)) fallback(ctx) else return null
        return spin(template).trim().takeIf { it.isNotEmpty() }
    }

    fun spin(text: String): String {
        var result = text
        val regex = Regex("\\{([^{}]+)\\}")
        var guard = 0
        while (regex.containsMatchIn(result) && guard++ < 20) {
            result = regex.replace(result) { m ->
                val c = m.groupValues[1].split("|")
                c[random.nextInt(c.size)]
            }
        }
        return result
    }

    // ------------------------------------------------------------------ log

    fun addLog(ctx: Context, name: String, incoming: String, reply: String) {
        val arr = try { JSONArray(prefs(ctx).getString(KEY_LOG, "[]")) } catch (e: Exception) { JSONArray() }
        val out = JSONArray()
        out.put(JSONObject().put("n", name).put("i", incoming).put("r", reply).put("t", System.currentTimeMillis()))
        for (i in 0 until minOf(arr.length(), MAX_LOG - 1)) out.put(arr.get(i))
        prefs(ctx).edit().putString(KEY_LOG, out.toString()).apply()
    }

    fun logs(ctx: Context): List<ReplyLog> = try {
        val arr = JSONArray(prefs(ctx).getString(KEY_LOG, "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ReplyLog(o.optString("n"), o.optString("i"), o.optString("r"), o.optLong("t"))
        }
    } catch (e: Exception) { emptyList() }

    fun logCount(ctx: Context) = logs(ctx).size
}
