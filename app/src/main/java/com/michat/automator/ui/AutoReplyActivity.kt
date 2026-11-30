package com.michat.automator.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.michat.automator.R
import com.michat.automator.data.AutoReplyStore
import com.michat.automator.data.ReplyRule

/** Editor aturan auto reply: tambah/edit/hapus, nyala/mati, coba pesan, balasan cadangan, riwayat. */
class AutoReplyActivity : AppCompatActivity() {

    private lateinit var listRules: LinearLayout
    private lateinit var listLogs: LinearLayout
    private lateinit var etTest: EditText
    private lateinit var tvTestResult: TextView
    private lateinit var swFallback: SwitchMaterial
    private lateinit var tvFallback: TextView
    private lateinit var swAccept: SwitchMaterial
    private lateinit var tvAcceptReply: TextView
    private var rules = mutableListOf<ReplyRule>()

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MiChatAutomator_Main)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auto_reply)

        listRules = findViewById(R.id.list_ar_rules)
        listLogs = findViewById(R.id.list_ar_logs)
        etTest = findViewById(R.id.et_ar_test)
        tvTestResult = findViewById(R.id.tv_ar_test_result)
        swFallback = findViewById(R.id.sw_ar_fallback)
        tvFallback = findViewById(R.id.tv_ar_fallback)
        swAccept = findViewById(R.id.sw_ar_accept)
        tvAcceptReply = findViewById(R.id.tv_ar_accept_reply)

        findViewById<View>(R.id.btn_ar_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_ar_add).setOnClickListener { editRule(null) }
        findViewById<View>(R.id.btn_ar_reset).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage("Balikin semua aturan ke bawaan? Aturan buatan lo bakal ilang.")
                .setPositiveButton("Balikin") { _, _ ->
                    AutoReplyStore.resetDefaults(this)
                    swAccept.isChecked = true
                    renderAccept()
                    loadRules()
                    Toast.makeText(this, "Aturan dibalikin ke bawaan", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        // Balasan cadangan (kalau ga ada aturan yang cocok)
        swFallback.isChecked = AutoReplyStore.fallbackEnabled(this)
        renderFallback()
        swFallback.setOnCheckedChangeListener { v, on ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            AutoReplyStore.setFallback(this, on, AutoReplyStore.fallback(this))
            renderFallback(); updateTest()
        }
        tvFallback.setOnClickListener {
            RuleEditorSheet(this, "🛟  Balasan cadangan", null, AutoReplyStore.fallback(this),
                "Dipakai kalau pesan masuk ga cocok sama aturan mana pun.") { _, reply, _ ->
                AutoReplyStore.setFallback(this, swFallback.isChecked, reply)
                renderFallback(); updateTest()
            }.show()
        }

        // Pemicu khusus "Baru di-acc"
        swAccept.isChecked = AutoReplyStore.acceptEnabled(this)
        renderAccept()
        swAccept.setOnCheckedChangeListener { v, on ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            AutoReplyStore.setAccept(this, on, AutoReplyStore.acceptReply(this))
            renderAccept(); updateTest()
        }
        findViewById<View>(R.id.card_ar_accept).setOnClickListener {
            RuleEditorSheet(this, "🤝  Baru di-acc", null, AutoReplyStore.acceptReply(this),
                "Pemicu: orang baru nerima lo jadi teman → MiChat ngirim pesan otomatis \"Saya lewat Pengguna di Sekitar, terima kamu sebagai teman…\"") { _, reply, _ ->
                AutoReplyStore.setAccept(this, swAccept.isChecked, reply)
                renderAccept(); updateTest()
            }.show()
        }
        etTest.addTextChangedListener(simpleWatcher { updateTest() })

        loadRules()
        loadLogs()
    }

    private fun simpleWatcher(block: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = block()
    }

    private fun renderFallback() {
        tvFallback.text = "↳ ${AutoReplyStore.fallback(this)}  ✏️"
        tvFallback.alpha = if (swFallback.isChecked) 1f else 0.5f
    }

    private fun renderAccept() {
        tvAcceptReply.text = "↳ ${AutoReplyStore.acceptReply(this)}"
        findViewById<View>(R.id.card_ar_accept).alpha = if (swAccept.isChecked) 1f else 0.55f
    }

    private fun updateTest() {
        val msg = etTest.text.toString()
        if (msg.isBlank()) {
            tvTestResult.text = "Bot bakal bales: —"
            tvTestResult.setTextColor(ContextCompat.getColor(this, R.color.nx_text_2))
            return
        }
        val reply = AutoReplyStore.replyFor(this, msg)
        tvTestResult.text = if (reply != null) "Bot bakal bales: “$reply”" else "Ga ada yang cocok → ga dibales"
        tvTestResult.setTextColor(ContextCompat.getColor(this, if (reply != null) R.color.nx_primary else R.color.nx_warn))
    }

    private fun loadRules() {
        rules = AutoReplyStore.rules(this).toMutableList()
        listRules.removeAllViews()
        val inflater = LayoutInflater.from(this)
        rules.forEachIndexed { index, rule ->
            val v = inflater.inflate(R.layout.item_reply_rule, listRules, false)
            val badge = when (rule.mode) {
                com.michat.automator.data.MatchMode.EXACT -> "🎯"
                com.michat.automator.data.MatchMode.CONTAINS -> "🔎"
                com.michat.automator.data.MatchMode.FUZZY -> "✨"
            }
            v.findViewById<TextView>(R.id.tv_rule_triggers).text = "$badge ${rule.triggers.joinToString(" · ")}"
            v.findViewById<TextView>(R.id.tv_rule_reply).text = "↳ ${rule.reply}"
            val sw = v.findViewById<SwitchMaterial>(R.id.sw_rule)
            sw.isChecked = rule.enabled
            v.alpha = if (rule.enabled) 1f else 0.55f
            sw.setOnCheckedChangeListener { b, on ->
                b.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                rules[index] = rule.copy(enabled = on)
                AutoReplyStore.saveRules(this, rules)
                v.animate().alpha(if (on) 1f else 0.55f).setDuration(150).start()
                updateTest()
            }
            v.setOnClickListener { editRule(index) }
            v.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                AlertDialog.Builder(this)
                    .setMessage("Hapus aturan \"${rule.triggers.take(3).joinToString(", ")}…\"?")
                    .setPositiveButton("Hapus") { _, _ ->
                        rules.removeAt(index)
                        AutoReplyStore.saveRules(this, rules)
                        loadRules()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
                true
            }
            listRules.addView(v)
        }
        findViewById<TextView>(R.id.tv_ar_sub).text =
            "${rules.count { it.enabled }} aturan aktif · ${AutoReplyStore.logCount(this)} kebales"
        updateTest()
    }

    private fun editRule(index: Int?) {
        val existing = index?.let { rules[it] }
        RuleEditorSheet(
            this,
            if (existing == null) "✏️  Aturan baru" else "✏️  Edit aturan",
            existing?.triggers ?: emptyList(),
            existing?.reply ?: "",
            initialMode = existing?.mode ?: com.michat.automator.data.MatchMode.FUZZY
        ) { triggers, reply, mode ->
            val updated = existing?.copy(triggers = triggers, reply = reply, mode = mode)
                ?: ReplyRule(triggers = triggers, reply = reply, mode = mode)
            if (index == null) rules.add(updated) else rules[index] = updated
            AutoReplyStore.saveRules(this, rules)
            loadRules()
        }.show()
    }

    private fun loadLogs() {
        listLogs.removeAllViews()
        val logs = AutoReplyStore.logs(this).take(20)
        if (logs.isEmpty()) {
            listLogs.addView(TextView(this).apply {
                text = "Belum ada chat yang dibales."
                setTextColor(ContextCompat.getColor(context, R.color.nx_text_3))
                textSize = 13f
            })
            return
        }
        val d = resources.displayMetrics.density
        logs.forEach { log ->
            listLogs.addView(TextView(this).apply {
                text = "${log.name} · ${DateUtils.getRelativeTimeSpanString(log.time)}\n“${log.incoming}” → “${log.reply}”"
                setTextColor(ContextCompat.getColor(context, R.color.nx_text_2))
                textSize = 12f
                setBackgroundResource(R.drawable.bg_row)
                setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = (6 * d).toInt() }
            })
        }
    }
}
