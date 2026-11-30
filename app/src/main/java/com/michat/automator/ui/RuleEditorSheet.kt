package com.michat.automator.ui

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.michat.automator.R
import com.michat.automator.data.AutoReplyStore
import com.michat.automator.data.MatchMode
import com.michat.automator.data.ReplyMatcher
import com.google.android.material.button.MaterialButtonToggleGroup

/**
 * Editor aturan auto reply dalam bottom sheet:
 * - kata pemicu sebagai chip (ketik → Enter/koma, ✕ buat hapus, saran sekali tap)
 * - kolom balasan lega + tombol sisip cepat (variasi, emoji, [nama])
 * - pratinjau balasan acak yang langsung berubah
 *
 * [triggers] = null → mode "pemicu tetap" (mis. Baru di-acc / balasan cadangan), cuma balasan yang diedit.
 */
class RuleEditorSheet(
    private val ctx: Context,
    private val title: String,
    private val triggers: List<String>?,
    private val reply: String,
    private val fixedTriggerInfo: String? = null,
    private val initialMode: MatchMode = MatchMode.FUZZY,
    private val onSave: (List<String>, String, MatchMode) -> Unit
) {
    companion object {
        private const val MAX_REPLY = 300
        private val SUGGESTIONS = listOf("p", "hai", "halo", "pagi", "malam", "kenalan", "lagi apa", "brp", "wa", "dimana", "boleh", "sombong")
        private val INSERTS = listOf(
            "{ } Variasi" to "{pilihan 1|pilihan 2}",
            "[nama]" to "[nama]",
            "😊" to "😊", "😄" to "😄", "🙏" to "🙏", "👋" to "👋", "😘" to "😘", "🔥" to "🔥"
        )
    }

    private val selected = (triggers ?: emptyList()).toMutableList()
    private lateinit var chips: ChipGroup
    private lateinit var etTrigger: EditText
    private lateinit var etReply: EditText
    private lateinit var tvPreview: TextView
    private lateinit var tvCount: TextView
    private var mode = initialMode
    private var etTest: EditText? = null
    private var tvTestResult: TextView? = null
    private var tvMatchHint: TextView? = null

    fun show() {
        val view = LayoutInflater.from(ctx).inflate(R.layout.sheet_rule_editor, null)
        val dialog = BottomSheetDialog(ctx)
        dialog.setContentView(view)
        // Keyboard mengecilkan sheet (bukan menutupinya) → tombol Simpan tetap kelihatan
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
                sheet.setBackgroundColor(Color.TRANSPARENT)
                // Tinggi penuh (sisakan sedikit di atas) supaya isi panjang bisa di-scroll
                val h = (ctx.resources.displayMetrics.heightPixels * 0.92).toInt()
                sheet.layoutParams = sheet.layoutParams.apply { height = h }
                BottomSheetBehavior.from(sheet).apply {
                    peekHeight = h
                    state = BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                    // Jangan sampai sheet ketutup gara-gara user nge-scroll isi ke bawah
                    isDraggable = false
                }
            }
        }

        view.findViewById<TextView>(R.id.tv_editor_title).text = title
        chips = view.findViewById(R.id.chips_triggers)
        etTrigger = view.findViewById(R.id.et_trigger)
        etReply = view.findViewById(R.id.et_reply)
        tvPreview = view.findViewById(R.id.tv_reply_preview)
        tvCount = view.findViewById(R.id.tv_reply_count)

        if (triggers == null) {
            view.findViewById<View>(R.id.group_triggers).visibility = View.GONE
            view.findViewById<TextView>(R.id.tv_fixed_trigger).apply {
                visibility = View.VISIBLE
                text = fixedTriggerInfo ?: ""
            }
        } else {
            renderChips()
            setupTriggerInput(view)
            setupSuggestions(view.findViewById(R.id.row_trigger_suggestions))
            setupMatchMode(view)
        }

        etReply.setText(reply)
        etReply.setSelection(etReply.text.length)
        etReply.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updatePreview()
        })
        setupInserts(view.findViewById(R.id.row_insert))
        view.findViewById<View>(R.id.btn_reroll).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            updatePreview()
            it.animate().rotationBy(360f).setDuration(350).start()
        }
        updatePreview()

        view.findViewById<View>(R.id.btn_editor_cancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.btn_editor_save).setOnClickListener {
            addPendingTrigger()
            val text = etReply.text.toString().trim()
            when {
                triggers != null && selected.isEmpty() -> {
                    etTrigger.error = "Tambahin minimal 1 kata"
                    shake(etTrigger)
                }
                text.isEmpty() -> {
                    etReply.error = "Balasannya jangan kosong"
                    shake(etReply)
                }
                text.length > MAX_REPLY -> {
                    etReply.error = "Kepanjangan, maks $MAX_REPLY karakter (sekarang ${text.length})"
                    shake(etReply)
                }
                else -> {
                    onSave(selected.toList(), text, mode)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------------ pemicu

    private fun renderChips() {
        chips.removeAllViews()
        selected.forEach { word ->
            chips.addView(Chip(ctx).apply {
                text = word
                isCloseIconVisible = true
                setTextColor(ContextCompat.getColor(ctx, R.color.nx_primary))
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(0x2600E5A0)
                closeIconTint = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.nx_text_2))
                setOnCloseIconClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    selected.remove(word)
                    renderChips()
                    updateRuleTest()
                }
            })
        }
        if (selected.isEmpty()) {
            chips.addView(TextView(ctx).apply {
                text = "Belum ada kata. Tambahin di bawah 👇"
                setTextColor(ContextCompat.getColor(ctx, R.color.nx_text_3))
                textSize = 13f
            })
        }
    }

    private fun addTrigger(raw: String) {
        AutoReplyStore.parseTriggers(raw).forEach { if (it !in selected) selected.add(it) }
        renderChips()
        updateRuleTest()
    }

    // ------------------------------------------------------------------ mode cocok + tes

    private fun setupMatchMode(view: View) {
        val group = view.findViewById<MaterialButtonToggleGroup>(R.id.toggle_match)
        tvMatchHint = view.findViewById(R.id.tv_match_hint)
        etTest = view.findViewById(R.id.et_rule_test)
        tvTestResult = view.findViewById(R.id.tv_rule_test_result)
        group.check(when (mode) {
            MatchMode.EXACT -> R.id.btn_match_exact
            MatchMode.CONTAINS -> R.id.btn_match_contains
            MatchMode.FUZZY -> R.id.btn_match_fuzzy
        })
        tvMatchHint?.text = mode.hint
        group.addOnButtonCheckedListener { g, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            g.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            mode = when (id) {
                R.id.btn_match_exact -> MatchMode.EXACT
                R.id.btn_match_contains -> MatchMode.CONTAINS
                else -> MatchMode.FUZZY
            }
            tvMatchHint?.text = mode.hint
            updateRuleTest()
        }
        etTest?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateRuleTest()
        })
    }

    /** "di mna?" kena aturan ini? Tampilkan ✓ + kata yang kena, atau ✗ */
    private fun updateRuleTest() {
        val et = etTest ?: return
        val out = tvTestResult ?: return
        val msg = et.text.toString()
        if (msg.isBlank()) { out.text = ""; return }
        val hit = ReplyMatcher.firstMatch(msg, selected, mode)
        out.text = if (hit != null) "✓ kena \"$hit\"" else "✗ ga kena"
        out.setTextColor(ContextCompat.getColor(ctx, if (hit != null) R.color.nx_primary else R.color.nx_warn))
    }

    private fun addPendingTrigger() {
        val t = etTrigger.text.toString()
        if (t.isNotBlank()) {
            addTrigger(t)
            etTrigger.setText("")
        }
    }

    private fun setupTriggerInput(view: View) {
        etTrigger.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { addPendingTrigger(); true } else false
        }
        etTrigger.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                // Koma = selesai satu kata
                if (s?.contains(',') == true) {
                    val text = s.toString()
                    etTrigger.setText("")
                    addTrigger(text)
                }
            }
        })
        view.findViewById<View>(R.id.btn_add_trigger).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            addPendingTrigger()
        }
    }

    private fun setupSuggestions(row: LinearLayout) {
        SUGGESTIONS.forEach { word ->
            row.addView(smallButton("+ $word") { addTrigger(word) })
        }
    }

    // ------------------------------------------------------------------ balasan

    private fun setupInserts(row: LinearLayout) {
        INSERTS.forEach { (label, value) ->
            row.addView(smallButton(label) { insertAtCursor(value) })
        }
    }

    private fun insertAtCursor(value: String) {
        val start = etReply.selectionStart.coerceAtLeast(0)
        val end = etReply.selectionEnd.coerceAtLeast(0)
        etReply.text.replace(minOf(start, end), maxOf(start, end), value)
        // Kalau sisip variasi, langsung blok "pilihan 1" biar tinggal diketik
        if (value.startsWith("{pilihan")) {
            val s = minOf(start, end) + 1
            etReply.setSelection(s, s + "pilihan 1".length)
        }
        etReply.requestFocus()
    }

    private fun updatePreview() {
        val text = etReply.text.toString()
        tvCount.text = "${text.length}/$MAX_REPLY"
        tvCount.setTextColor(ContextCompat.getColor(ctx, if (text.length > MAX_REPLY) R.color.nx_danger else R.color.nx_text_3))
        tvPreview.text = if (text.isBlank()) "—"
            else "“${AutoReplyStore.spin(text).replace("[nama]", "Rina")}”"
    }

    // ------------------------------------------------------------------ util

    private fun smallButton(label: String, onClick: () -> Unit): TextView {
        val d = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.nx_text_2))
            setBackgroundResource(R.drawable.bg_pill)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.nx_surface_2))
            setPadding((12 * d).toInt(), (7 * d).toInt(), (12 * d).toInt(), (7 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = (6 * d).toInt() }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                it.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).withEndAction {
                    it.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                }.start()
                onClick()
            }
        }
    }

    private fun shake(v: View) {
        val d = ctx.resources.displayMetrics.density
        v.animate().translationX(8 * d).setDuration(50).withEndAction {
            v.animate().translationX(-8 * d).setDuration(50).withEndAction {
                v.animate().translationX(0f).setDuration(50).start()
            }.start()
        }.start()
    }
}
