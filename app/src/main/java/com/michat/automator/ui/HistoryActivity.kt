package com.michat.automator.ui

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.michat.automator.R
import com.michat.automator.data.HistoryManager
import com.michat.automator.data.SentRecord
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Riwayat garapan: chip filter (+ jumlah), cari nama, dikelompokkan per tanggal. */
class HistoryActivity : AppCompatActivity() {

    private enum class Filter { ALL, FEMALE, MALE, TODAY }

    private lateinit var tvTotal: TextView
    private lateinit var etSearch: EditText
    private lateinit var lvHistory: ListView
    private lateinit var emptyView: View
    private lateinit var tvEmptyText: TextView
    private lateinit var chips: Map<Filter, TextView>

    private var allRecords: List<SentRecord> = emptyList()
    private val shown = mutableListOf<SentRecord>()
    private lateinit var adapter: HistoryAdapter
    private var filter = Filter.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MiChatAutomator_Main)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        tvTotal = findViewById(R.id.tv_history_total_badge)
        etSearch = findViewById(R.id.et_search_history)
        lvHistory = findViewById(R.id.lv_history)
        emptyView = findViewById(R.id.tv_empty_history)
        tvEmptyText = findViewById(R.id.tv_empty_text)
        chips = mapOf(
            Filter.ALL to findViewById(R.id.btn_filter_all),
            Filter.FEMALE to findViewById(R.id.btn_filter_female),
            Filter.MALE to findViewById(R.id.btn_filter_male),
            Filter.TODAY to findViewById(R.id.btn_filter_today)
        )

        adapter = HistoryAdapter(this, shown)
        lvHistory.adapter = adapter

        findViewById<View>(R.id.btn_history_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_clear_history).setOnClickListener { confirmClear() }
        chips.forEach { (f, chip) ->
            chip.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                filter = f
                applyFilter()
            }
        }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = applyFilter()
            override fun afterTextChanged(s: Editable?) {}
        })

        loadData()
    }

    private fun isFemale(r: SentRecord) = r.gender.contains("Perempuan", true)
    private fun isMale(r: SentRecord) = r.gender.contains("Laki", true)
    private fun isToday(r: SentRecord) = DateUtils.isToday(r.timestamp)

    private fun loadData() {
        allRecords = HistoryManager.getRecords(this).sortedByDescending { it.timestamp }
        tvTotal.text = if (allRecords.isEmpty()) "Belum ada yang digarap" else "${allRecords.size} orang udah digarap"
        chips[Filter.ALL]?.text = "Semua · ${allRecords.size}"
        chips[Filter.FEMALE]?.text = "♀ Cewek · ${allRecords.count(::isFemale)}"
        chips[Filter.MALE]?.text = "♂ Cowok · ${allRecords.count(::isMale)}"
        chips[Filter.TODAY]?.text = "📅 Hari ini · ${allRecords.count(::isToday)}"
        applyFilter()
    }

    private fun applyFilter() {
        val q = etSearch.text.toString().trim().lowercase()
        shown.clear()
        allRecords.filterTo(shown) { r ->
            (q.isEmpty() || r.nickname.lowercase().contains(q)) && when (filter) {
                Filter.ALL -> true
                Filter.FEMALE -> isFemale(r)
                Filter.MALE -> isMale(r)
                Filter.TODAY -> isToday(r)
            }
        }
        chips.forEach { (f, chip) ->
            val on = f == filter
            val c = ContextCompat.getColor(this, if (on) R.color.nx_primary else R.color.nx_text_2)
            chip.setTextColor(c)
            chip.backgroundTintList = ColorStateList.valueOf(
                if (on) 0x2600E5A0 else ContextCompat.getColor(this, R.color.nx_surface_2)
            )
        }
        val empty = shown.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        lvHistory.visibility = if (empty) View.GONE else View.VISIBLE
        tvEmptyText.text = when {
            allRecords.isEmpty() -> "Belum ada yang digarap.\nGas bot-nya dulu 🔥"
            q.isNotEmpty() -> "Ga nemu \"$q\" 🤔"
            else -> "Kosong buat filter ini."
        }
        adapter.notifyDataSetChanged()
    }

    private fun confirmClear() {
        if (allRecords.isEmpty()) {
            Toast.makeText(this, "Riwayat masih kosong", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Hapus semua riwayat?")
            .setMessage("Kalau dihapus, ${allRecords.size} orang yang udah digarap BISA kegarap lagi (bot ga inget mereka). Yakin?")
            .setPositiveButton("Hapus") { _, _ ->
                HistoryManager.clearRecords(this)
                loadData()
                Toast.makeText(this, "Riwayat dibersihin", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private class HistoryAdapter(
        private val ctx: Context,
        private val items: List<SentRecord>
    ) : BaseAdapter() {

        private val dateFmt = SimpleDateFormat("EEEE, dd MMM yyyy", Locale("id", "ID"))
        private val timeFmt = SimpleDateFormat("HH:mm", Locale("id", "ID"))

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        private fun dayKey(ts: Long): Int {
            val c = Calendar.getInstance().apply { timeInMillis = ts }
            return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
        }

        private fun dayLabel(ts: Long): String = when {
            DateUtils.isToday(ts) -> "HARI INI"
            DateUtils.isToday(ts + DateUtils.DAY_IN_MILLIS) -> "KEMARIN"
            else -> dateFmt.format(Date(ts)).uppercase(Locale("id", "ID"))
        }

        private fun timeLabel(ts: Long): String {
            val diff = System.currentTimeMillis() - ts
            return when {
                diff < 60_000 -> "barusan"
                diff < 3_600_000 -> "${diff / 60_000} mnt lalu"
                DateUtils.isToday(ts) -> "${diff / 3_600_000} jam lalu · ${timeFmt.format(Date(ts))}"
                else -> timeFmt.format(Date(ts))
            }
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(ctx).inflate(R.layout.item_history, parent, false)
            val item = items[position]

            val header = view.findViewById<TextView>(R.id.tv_item_header)
            val showHeader = position == 0 || dayKey(items[position - 1].timestamp) != dayKey(item.timestamp)
            header.visibility = if (showHeader) View.VISIBLE else View.GONE
            if (showHeader) header.text = dayLabel(item.timestamp)

            view.findViewById<TextView>(R.id.tv_item_nickname).text = item.nickname
            view.findViewById<TextView>(R.id.tv_item_time).text = timeLabel(item.timestamp)
            view.findViewById<TextView>(R.id.tv_item_type).text =
                if (item.type.contains("Custom", true)) "Custom" else "Bawaan"

            val badge = view.findViewById<TextView>(R.id.tv_item_gender_badge)
            val (symbol, colorRes) = when {
                item.gender.contains("Perempuan", true) -> "♀" to R.color.nx_pink
                item.gender.contains("Laki", true) -> "♂" to R.color.nx_blue
                else -> "?" to R.color.nx_text_3
            }
            val color = ContextCompat.getColor(ctx, colorRes)
            badge.text = symbol
            badge.setTextColor(color)
            badge.backgroundTintList = ColorStateList.valueOf((color and 0x00FFFFFF) or (0x26 shl 24))
            return view
        }
    }
}
