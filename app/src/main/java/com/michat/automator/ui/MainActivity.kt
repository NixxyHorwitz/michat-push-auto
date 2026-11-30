package com.michat.automator.ui

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.RangeSlider
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.michat.automator.R
import com.michat.automator.data.AutoReplyStore
import com.michat.automator.data.HistoryManager
import com.michat.automator.license.LicenseManager
import com.michat.automator.service.FloatingOverlayService
import com.michat.automator.service.MiChatAutomationService
import com.michat.automator.service.MiChatAutomationService.BotMode
import com.michat.automator.service.MiChatAutomationService.TargetGender
import com.michat.automator.util.AccessibilityHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.Random

/**
 * Layar utama ringkas: semua kontrol penting muat di satu layar.
 * Pengaturan detail (pesan, kecepatan, izin) dibuka lewat bottom sheet.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "nx_main_settings"
        private const val DEFAULT_TEMPLATE = "{Halo|Hai|Pagi} kak, {salam kenal ya|lagi santai?}"
    }

    private lateinit var prefs: SharedPreferences

    // Layar utama
    private lateinit var contentMain: LinearLayout
    private lateinit var chipLicense: TextView
    private lateinit var bannerPerm: View
    private lateinit var tvBannerPerm: TextView
    private lateinit var tvTotal: TextView
    private lateinit var tvHistoryHint: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvSummary: TextView
    private lateinit var toggleGender: MaterialButtonToggleGroup
    private lateinit var modeIcon: MaterialButton
    private lateinit var modeName: MaterialButton
    private lateinit var modeSkipFriends: MaterialButton
    private lateinit var modeOnlySapa: MaterialButton
    private lateinit var tvTileMessage: TextView
    private lateinit var tvTileSpeed: TextView
    private lateinit var btnLaunch: MaterialButton

    // Sheet pesan
    private lateinit var sheetMessage: BottomSheetDialog
    private lateinit var swDefaultGreeting: SwitchMaterial
    private lateinit var layoutCustomMessage: View
    private lateinit var etMessageTemplate: TextInputEditText
    private lateinit var tvMessagePreview: TextView

    // Sheet kecepatan
    private lateinit var sheetSpeed: BottomSheetDialog
    private lateinit var sliderDelay: RangeSlider
    private lateinit var tvDelayValue: TextView
    private lateinit var swLimit: SwitchMaterial
    private lateinit var layoutLimit: View
    private lateinit var sliderTarget: Slider
    private lateinit var tvTargetValue: TextView

    // Sheet izin
    private lateinit var sheetPerm: BottomSheetDialog
    private lateinit var tvPermOverlayIcon: TextView
    private lateinit var tvPermOverlayDesc: TextView
    private lateinit var tvPermAccessIcon: TextView
    private lateinit var tvPermAccessDesc: TextView
    private lateinit var tvAutoRepair: TextView

    private var shownTotal = 0
    private lateinit var toggleBotMode: MaterialButtonToggleGroup
    private lateinit var groupPush: View
    private lateinit var groupReply: View
    private lateinit var tileMessage: View
    private lateinit var tvTileRules: TextView
    private lateinit var tvModeInfo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MiChatAutomator_Main)
        super.onCreate(savedInstanceState)
        if (!LicenseManager.isValid(this)) {
            if (LicenseManager.isLocked(this)) LockedActivity.open(this) else ActivationActivity.open(this)
            finish()
            return
        }
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        bindMain()
        buildSheets()
        applyResponsiveWidth()
        restoreSettings()
        setupInteractions()
        applyModeUi()
        refreshLabels()
        refreshLicenseChip()
        playEntranceAnimation()

        if (!prefs.getBoolean("guide_seen", false)) {
            contentMain.postDelayed({ if (!isFinishing) showGuide() }, 700)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::btnLaunch.isInitialized) return
        LicenseManager.onLicenseChanged = { onLicenseChanged() }
        if (!LicenseManager.isValid(this)) { lockApp(); return }
        refreshLicenseChip()
        LicenseManager.refreshIfDue(this, force = true)
        contentMain.removeCallbacks(licenseTicker)
        contentMain.postDelayed(licenseTicker, 60_000L)
        // Aksesibilitas putus (mis. app di-force-stop) → coba pulihkan otomatis dulu, baru tampilkan status
        AccessibilityHelper.ensureRunning(this) { contentMain.post { refreshPermissionState() } }
        refreshPermissionState()
        contentMain.postDelayed({ if (!isFinishing) refreshPermissionState() }, 1500)
        applyModeUi()
    }

    override fun onPause() {
        super.onPause()
        LicenseManager.onLicenseChanged = null
        if (::contentMain.isInitialized) contentMain.removeCallbacks(licenseTicker)
    }

    // ================================================================ binding

    private fun bindMain() {
        contentMain = findViewById(R.id.content_main)
        chipLicense = findViewById(R.id.chip_license)
        bannerPerm = findViewById(R.id.banner_perm)
        tvBannerPerm = findViewById(R.id.tv_banner_perm)
        tvTotal = findViewById(R.id.tv_total_garapan)
        tvHistoryHint = findViewById(R.id.tv_main_history_count)
        tvStatus = findViewById(R.id.tv_status)
        tvSummary = findViewById(R.id.tv_summary)
        toggleGender = findViewById(R.id.toggle_gender)
        modeIcon = findViewById(R.id.mode_icon)
        modeName = findViewById(R.id.mode_name)
        modeSkipFriends = findViewById(R.id.mode_skip_friends)
        modeOnlySapa = findViewById(R.id.mode_only_sapa)
        tvTileMessage = findViewById(R.id.tv_tile_message)
        tvTileSpeed = findViewById(R.id.tv_tile_speed)
        btnLaunch = findViewById(R.id.btn_launch_overlay)
        toggleBotMode = findViewById(R.id.toggle_bot_mode)
        groupPush = findViewById(R.id.group_push)
        groupReply = findViewById(R.id.group_reply)
        tileMessage = findViewById(R.id.tile_message)
        tvTileRules = findViewById(R.id.tv_tile_rules)
        tvModeInfo = findViewById(R.id.tv_mode_info)

        findViewById<TextView>(R.id.tv_greeting).text = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 4..10 -> "Pagi! Siap ngegarap? ☀️"
            in 11..14 -> "Siang! Gas ngegarap? 🔥"
            in 15..18 -> "Sore! Lanjut ngegarap? 🌇"
            else -> "Malem! Masih kuat ngegarap? 🌙"
        }
    }

    private fun newSheet(layout: Int): Pair<BottomSheetDialog, View> {
        val view = LayoutInflater.from(this).inflate(layout, null)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(view)
        dialog.setOnShowListener {
            // Latar bawaan sheet dibuat transparan supaya sudut membulat dari bg_sheet terlihat
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
                it.setBackgroundColor(Color.TRANSPARENT)
                BottomSheetBehavior.from(it).state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        return dialog to view
    }

    private fun buildSheets() {
        newSheet(R.layout.sheet_message).let { (d, v) ->
            sheetMessage = d
            swDefaultGreeting = v.findViewById(R.id.sw_default_greeting)
            layoutCustomMessage = v.findViewById(R.id.layout_custom_message)
            etMessageTemplate = v.findViewById(R.id.et_message_template)
            tvMessagePreview = v.findViewById(R.id.tv_message_preview)
            v.findViewById<View>(R.id.btn_shuffle).setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                updateMessagePreview(); pop(tvMessagePreview)
            }
            v.findViewById<View>(R.id.btn_sheet_message_done).setOnClickListener {
                if (!swDefaultGreeting.isChecked && etMessageTemplate.text.isNullOrBlank()) {
                    etMessageTemplate.error = "Pesannya jangan kosong"
                    return@setOnClickListener
                }
                saveSettings(); d.dismiss()
            }
            d.setOnDismissListener { saveSettings(); refreshLabels() }
        }
        newSheet(R.layout.sheet_speed).let { (d, v) ->
            sheetSpeed = d
            sliderDelay = v.findViewById(R.id.slider_delay)
            tvDelayValue = v.findViewById(R.id.tv_delay_value)
            swLimit = v.findViewById(R.id.sw_limit)
            layoutLimit = v.findViewById(R.id.layout_limit)
            sliderTarget = v.findViewById(R.id.slider_target)
            tvTargetValue = v.findViewById(R.id.tv_target_value)
            v.findViewById<View>(R.id.btn_sheet_speed_done).setOnClickListener { saveSettings(); d.dismiss() }
            d.setOnDismissListener { saveSettings(); refreshLabels() }
        }
        newSheet(R.layout.sheet_permissions).let { (d, v) ->
            sheetPerm = d
            tvPermOverlayIcon = v.findViewById(R.id.tv_perm_overlay_icon)
            tvPermOverlayDesc = v.findViewById(R.id.tv_perm_overlay_desc)
            tvPermAccessIcon = v.findViewById(R.id.tv_perm_access_icon)
            tvPermAccessDesc = v.findViewById(R.id.tv_perm_access_desc)
            tvAutoRepair = v.findViewById(R.id.tv_autorepair_status)
            v.findViewById<View>(R.id.row_perm_overlay).setOnClickListener { openOverlaySettings() }
            v.findViewById<View>(R.id.row_perm_access).setOnClickListener { openAccessibilitySettings() }
            tvAutoRepair.setOnClickListener {
                if (!AccessibilityHelper.canSelfRepair(this)) copyAdbCommand()
            }
            v.findViewById<View>(R.id.btn_sheet_perm_done).setOnClickListener { d.dismiss() }
        }
    }

    /** Tablet / landscape: konten max 560dp di tengah */
    private fun applyResponsiveWidth() {
        val maxWidthDp = 560
        if (resources.configuration.screenWidthDp > maxWidthDp + 32) {
            val px = (maxWidthDp * resources.displayMetrics.density).toInt()
            contentMain.layoutParams = (contentMain.layoutParams as FrameLayout.LayoutParams).apply { width = px }
            val bar = findViewById<View>(R.id.bar_launch)
            bar.layoutParams = (bar.layoutParams as FrameLayout.LayoutParams).apply {
                width = px
                gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            }
        }
    }

    // ================================================================ pengaturan

    private fun restoreSettings() {
        toggleBotMode.check(
            if (prefs.getString("bot_mode", BotMode.PUSH.name) == BotMode.AUTO_REPLY.name) R.id.btn_mode_reply
            else R.id.btn_mode_push
        )
        when (prefs.getString("target", TargetGender.FEMALE.name)) {
            TargetGender.MALE.name -> toggleGender.check(R.id.btn_gender_male)
            TargetGender.ALL.name -> toggleGender.check(R.id.btn_gender_all)
            else -> toggleGender.check(R.id.btn_gender_female)
        }
        modeIcon.isChecked = prefs.getBoolean("icon", true)
        modeName.isChecked = prefs.getBoolean("name", true)
        modeSkipFriends.isChecked = prefs.getBoolean("skip_friends", true)
        modeOnlySapa.isChecked = prefs.getBoolean("only_sapa", true)

        swDefaultGreeting.isChecked = prefs.getBoolean("default_greeting", true)
        layoutCustomMessage.visibility = if (swDefaultGreeting.isChecked) View.GONE else View.VISIBLE
        etMessageTemplate.setText(prefs.getString("template", DEFAULT_TEMPLATE))

        val min = prefs.getInt("min_delay", 3).coerceIn(1, 30).toFloat()
        val max = prefs.getInt("max_delay", 6).coerceIn(1, 30).toFloat()
        sliderDelay.values = listOf(minOf(min, max), maxOf(min, max))
        swLimit.isChecked = prefs.getBoolean("limit_enabled", false)
        layoutLimit.visibility = if (swLimit.isChecked) View.VISIBLE else View.GONE
        sliderTarget.value = prefs.getInt("limit_value", 50).coerceIn(1, 500).toFloat()
    }

    private fun saveSettings() {
        val values = sliderDelay.values
        prefs.edit()
            .putString("bot_mode", selectedMode().name)
            .putString("target", selectedTarget().name)
            .putBoolean("icon", modeIcon.isChecked)
            .putBoolean("name", modeName.isChecked)
            .putBoolean("skip_friends", modeSkipFriends.isChecked)
            .putBoolean("only_sapa", modeOnlySapa.isChecked)
            .putBoolean("default_greeting", swDefaultGreeting.isChecked)
            .putString("template", etMessageTemplate.text?.toString() ?: DEFAULT_TEMPLATE)
            .putInt("min_delay", values[0].toInt())
            .putInt("max_delay", values.getOrElse(1) { values[0] }.toInt())
            .putBoolean("limit_enabled", swLimit.isChecked)
            .putInt("limit_value", sliderTarget.value.toInt())
            .apply()
    }

    private fun setupInteractions() {
        toggleBotMode.addOnButtonCheckedListener { group, _, isChecked ->
            if (isChecked) {
                group.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                saveSettings()
                applyModeUi(animate = true)
                refreshLabels()
            }
        }
        findViewById<View>(R.id.tile_rules).setOnClickListener {
            startActivity(Intent(this, AutoReplyActivity::class.java))
        }
        toggleGender.addOnButtonCheckedListener { group, _, isChecked ->
            if (isChecked) {
                group.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                refreshLabels(); pop(tvSummary); saveSettings()
            }
        }

        val modeHints = mapOf(
            modeIcon to ("Cek ikon gender" to "liat warna ikon ♀/♂ di profil (paling akurat)"),
            modeName to ("Tebak dari nama" to "cadangan kalau ikon ga kebaca"),
            modeSkipFriends to ("Skip temenan" to "yang udah jadi teman ga disapa"),
            modeOnlySapa to ("Cuma Sapa Dia" to "skip yang tombolnya bukan Sapa Dia")
        )
        modeHints.forEach { (btn, info) ->
            btn.addOnCheckedChangeListener { b, checked ->
                b.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                saveSettings()
                if (b.isPressed) {
                    Toast.makeText(this, "${info.first} ${if (checked) "ON" else "OFF"} · ${info.second}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Sheet pesan
        swDefaultGreeting.setOnCheckedChangeListener { v, isChecked ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            layoutCustomMessage.visibility = if (isChecked) View.GONE else View.VISIBLE
            saveSettings()
        }
        etMessageTemplate.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateMessagePreview() }
        })

        // Sheet kecepatan
        sliderDelay.addOnChangeListener { slider, _, fromUser ->
            refreshLabels()
            if (fromUser) slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        sliderTarget.addOnChangeListener { slider, _, fromUser ->
            refreshLabels()
            if (fromUser) slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        swLimit.setOnCheckedChangeListener { v, isChecked ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            layoutLimit.visibility = if (isChecked) View.VISIBLE else View.GONE
            refreshLabels()
        }

        findViewById<View>(R.id.tile_message).setOnClickListener { sheetMessage.show() }
        findViewById<View>(R.id.tile_speed).setOnClickListener { sheetSpeed.show() }
        bannerPerm.setOnClickListener { refreshPermissionState(); sheetPerm.show() }
        findViewById<View>(R.id.card_hero).setOnClickListener {
            val target = if (selectedMode() == BotMode.AUTO_REPLY) AutoReplyActivity::class.java else HistoryActivity::class.java
            startActivity(Intent(this, target))
        }
        findViewById<View>(R.id.btn_help).setOnClickListener { showGuide() }
        chipLicense.setOnClickListener { showLicenseDialog() }
        findViewById<TextView>(R.id.tv_credit).let { credit ->
            credit.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                credit.setTextColor(ContextCompat.getColor(this, R.color.nx_primary))
                credit.text = "Made with 💚 by Nixxy"
                pop(credit)
            }
        }
        btnLaunch.setOnClickListener { launchBot() }
        updateMessagePreview()
    }

    private fun selectedMode(): BotMode =
        if (toggleBotMode.checkedButtonId == R.id.btn_mode_reply) BotMode.AUTO_REPLY else BotMode.PUSH

    /** Tampilkan kontrol sesuai mode: Push (incaran + mode) atau Auto Reply (aturan balasan) */
    private fun applyModeUi(animate: Boolean = false) {
        if (animate) android.transition.TransitionManager.beginDelayedTransition(
            contentMain, android.transition.AutoTransition().setDuration(200))
        // Mode yang ga termasuk lisensi dikunci
        val f = LicenseManager.features(this)
        val btnPush = findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_mode_push)
        val btnReply = findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_mode_reply)
        btnPush.isEnabled = f.push
        btnReply.isEnabled = f.autoReply
        btnPush.text = if (f.push) "🎯  Push (sapa)" else "🔒  Push"
        btnReply.text = if (f.autoReply) "💬  Auto Reply" else "🔒  Auto Reply"
        if (selectedMode() == BotMode.AUTO_REPLY && !f.autoReply && f.push) toggleBotMode.check(R.id.btn_mode_push)
        if (selectedMode() == BotMode.PUSH && !f.push && f.autoReply) toggleBotMode.check(R.id.btn_mode_reply)

        val reply = selectedMode() == BotMode.AUTO_REPLY
        groupPush.visibility = if (reply) View.GONE else View.VISIBLE
        groupReply.visibility = if (reply) View.VISIBLE else View.GONE
        tileMessage.visibility = if (reply) View.GONE else View.VISIBLE
        tvModeInfo.text = if (reply) "💡  Atur kata kunci di \"Atur kata kunci & balasan\" — bisa dicoba dulu di sana"
            else "🛡️  Yang udah pernah digarap otomatis di-skip"
        btnLaunch.text = if (reply) "💬  Gas Auto Reply!" else "🔥  Gas Garap!"
        val rules = AutoReplyStore.rules(this).count { it.enabled }
        tvTileRules.text = "$rules aturan aktif · ${AutoReplyStore.logCount(this)} kebales ›"
        animateTotal(if (reply) AutoReplyStore.logCount(this) else HistoryManager.getCount(this))
    }

    private fun selectedTarget(): TargetGender = when (toggleGender.checkedButtonId) {
        R.id.btn_gender_male -> TargetGender.MALE
        R.id.btn_gender_all -> TargetGender.ALL
        else -> TargetGender.FEMALE
    }

    private fun refreshLabels() {
        val values = sliderDelay.values
        val min = values[0].toInt()
        val max = values.getOrElse(1) { values[0] }.toInt()
        val delay = if (min == max) "${min}s" else "$min–${max}s"
        tvDelayValue.text = if (min == max) "$min dtk" else "$min – $max dtk"
        val limit = sliderTarget.value.toInt()
        tvTargetValue.text = "$limit garapan"
        val limitText = if (swLimit.isChecked) "stop di $limit" else "∞"
        tvTileSpeed.text = "Jeda $delay · $limitText ›"
        tvTileMessage.text = if (swDefaultGreeting.isChecked) "Sapaan bawaan ›" else "Pesan custom ›"

        val (label, color) = when (selectedTarget()) {
            TargetGender.FEMALE -> "♀ Cewek" to R.color.nx_pink
            TargetGender.MALE -> "♂ Cowok" to R.color.nx_blue
            TargetGender.ALL -> "⚥ Semua" to R.color.nx_accent
        }
        if (selectedMode() == BotMode.AUTO_REPLY) {
            tvSummary.text = "💬 Auto Reply · $delay"
            tvSummary.setTextColor(ContextCompat.getColor(this, R.color.nx_primary))
        } else {
            tvSummary.text = "$label · $delay · ${if (swLimit.isChecked) limit.toString() else "∞"}"
            tvSummary.setTextColor(ContextCompat.getColor(this, color))
        }
    }

    private fun updateMessagePreview() {
        val tpl = etMessageTemplate.text?.toString()?.trim().orEmpty()
        tvMessagePreview.text = if (tpl.isEmpty()) "Tulis pesannya dulu…" else "“${parseSpintax(tpl)}”"
    }

    // ================================================================ lisensi

    private val licenseTicker = object : Runnable {
        override fun run() {
            LicenseManager.refreshIfDue(this@MainActivity, force = true)
            refreshLicenseChip()
            contentMain.postDelayed(this, 60_000L)
        }
    }

    private fun onLicenseChanged() {
        if (isFinishing) return
        if (!LicenseManager.isValid(this)) lockApp() else { refreshLicenseChip(); applyModeUi() }
    }

    private fun lockApp() {
        MiChatAutomationService.instance?.stopBot()
        if (LicenseManager.isLocked(this)) LockedActivity.open(this) else ActivationActivity.open(this)
        finish()
    }

    private fun refreshLicenseChip() {
        val lic = LicenseManager.current(this) ?: return
        chipLicense.text = if (lic.expiresAt == null) "♾️ Permanen" else "⏳ ${LicenseManager.remainingText(this)}"
    }

    private fun showLicenseDialog() {
        val lic = LicenseManager.current(this) ?: return
        val masked = lic.key.take(8) + "••••-" + lic.key.takeLast(4)
        val exp = lic.expiresAt?.let { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(it)) } ?: "Permanen"
        val deviceId = LicenseManager.deviceId(this)
        AlertDialog.Builder(this)
            .setTitle("🔑 Lisensi lo")
            .setMessage("Key: $masked\nPaket: ${lic.planName} · semua fitur kebuka\nAktif s/d: $exp\nSisa: ${LicenseManager.remainingText(this)}\n\nDevice ID: $deviceId")
            .setPositiveButton("Cek sekarang") { _, _ ->
                LicenseManager.refreshIfDue(this, force = true) { res ->
                    refreshLicenseChip()
                    Toast.makeText(this, when (res) {
                        is LicenseManager.Result.Ok -> "Lisensi aman ✓"
                        is LicenseManager.Result.Fail -> res.message
                        null -> "Barusan udah dicek ✓"
                    }, Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Salin Device ID") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Device ID", deviceId))
                Toast.makeText(this, "Device ID disalin", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Ganti key") { _, _ ->
                AlertDialog.Builder(this)
                    .setMessage("Yakin mau keluar dari key ini? Lo harus masukin key lagi.")
                    .setPositiveButton("Ya, ganti") { _, _ -> LicenseManager.signOut(this) }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            .show()
    }

    private fun showGuide() {
        prefs.edit().putBoolean("guide_seen", true).apply()
        AlertDialog.Builder(this)
            .setTitle("👋 Cara pakai")
            .setMessage(
                "1. Kalau ada banner kuning, tap \"Beresin\" buat nyalain izin (sekali doang)\n\n" +
                "2. Pilih incaran: Cewek, Cowok, atau Semua\n\n" +
                "3. Pencet 🔥 Gas Garap! — MiChat kebuka + muncul widget melayang\n\n" +
                "4. Di widget, pencet ▶ GAS GARAP. Bot ngecek lisensi dulu, abis itu jalan sendiri 😎\n\n" +
                "Tips: tap angka Total garapan buat liat riwayat."
            )
            .setPositiveButton("Oke, ngerti 👍", null)
            .show()
    }

    // ================================================================ izin

    private fun hasOverlayPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun refreshPermissionState() {
        val overlay = hasOverlayPermission()
        val a11y = AccessibilityHelper.state(this)
        val access = a11y == AccessibilityHelper.State.RUNNING
        val canRepair = AccessibilityHelper.canSelfRepair(this)

        stylePermission(tvPermOverlayIcon, tvPermOverlayDesc, overlay, "Buat widget melayang · tap buat nyalain")
        stylePermission(tvPermAccessIcon, tvPermAccessDesc, access, when (a11y) {
            AccessibilityHelper.State.STUCK -> "Putus abis app ditutup · tap buat benerin"
            else -> "Biar bot bisa baca & mencet layar · tap buat nyalain"
        })
        tvAutoRepair.text = if (canRepair)
            "✅ Auto-pulih aktif: kalau app ditutup paksa, aksesibilitas dinyalain lagi otomatis pas app dibuka."
        else
            "⚠️ Auto-pulih belum aktif, jadi tiap app ditutup paksa lo harus nyalain aksesibilitas lagi.\n" +
            "Biar ga ribet, jalanin SEKALI dari laptop (HP dicolok, USB debugging nyala):\n\n" +
            "${AccessibilityHelper.adbGrantCommand(this)}\n\nTap di sini buat salin perintahnya."

        val missing = listOf(overlay, access).count { !it }
        bannerPerm.visibility = if (missing > 0) View.VISIBLE else View.GONE
        tvBannerPerm.text = if (missing == 1) "⚠️ 1 izin belum beres" else "⚠️ $missing izin belum beres"

        val (text, color) = when {
            MiChatAutomationService.isRunning -> "● Lagi ngegarap" to R.color.nx_primary
            missing == 0 -> "● Siap gas" to R.color.nx_primary
            else -> "● Izin belum beres" to R.color.nx_warn
        }
        val c = ContextCompat.getColor(this, color)
        tvStatus.text = text
        tvStatus.setTextColor(c)
        tvStatus.backgroundTintList = ColorStateList.valueOf(withAlpha(c, 0x26))
    }

    private fun stylePermission(icon: TextView, desc: TextView, granted: Boolean, defaultDesc: String) {
        val color = ContextCompat.getColor(this, if (granted) R.color.nx_primary else R.color.nx_warn)
        icon.text = if (granted) "✓" else "!"
        icon.setTextColor(color)
        icon.backgroundTintList = ColorStateList.valueOf(withAlpha(color, 0x2E))
        desc.text = if (granted) "Nyala" else defaultDesc
        desc.setTextColor(ContextCompat.getColor(this, if (granted) R.color.nx_primary else R.color.nx_text_3))
    }

    private fun openOverlaySettings() {
        if (hasOverlayPermission()) { Toast.makeText(this, "Udah nyala ✓", Toast.LENGTH_SHORT).show(); return }
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun openAccessibilitySettings() {
        if (AccessibilityHelper.isRunning()) { Toast.makeText(this, "Udah nyala ✓", Toast.LENGTH_SHORT).show(); return }
        if (AccessibilityHelper.canSelfRepair(this)) {
            tvPermAccessDesc.text = "Nyalain ulang otomatis…"
            AccessibilityHelper.repair(this) { ok ->
                refreshPermissionState()
                Toast.makeText(this, if (ok) "Aksesibilitas nyala ✓" else "Gagal, nyalain manual ya", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val stuck = AccessibilityHelper.state(this) == AccessibilityHelper.State.STUCK
        Toast.makeText(this,
            if (stuck) "Cari \"MiChat Push Auto\" → MATIIN lalu NYALAIN lagi" else "Cari \"MiChat Push Auto\" → nyalain",
            Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun copyAdbCommand() {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("adb", AccessibilityHelper.adbGrantCommand(this)))
        Toast.makeText(this, "Perintah disalin 📋", Toast.LENGTH_SHORT).show()
    }

    // ================================================================ gas

    private fun launchBot() {
        btnLaunch.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        pop(btnLaunch)
        if (!LicenseManager.isValid(this)) { lockApp(); return }
        val f = LicenseManager.features(this)
        if ((selectedMode() == BotMode.PUSH && !f.push) || (selectedMode() == BotMode.AUTO_REPLY && !f.autoReply)) {
            Toast.makeText(this, "🔒 Mode ${selectedMode().label} ga termasuk lisensi lo. Chat penjual buat upgrade ya", Toast.LENGTH_LONG).show()
            return
        }
        if (!hasOverlayPermission() || !AccessibilityHelper.isRunning()) {
            refreshPermissionState()
            shake(bannerPerm)
            sheetPerm.show()
            return
        }
        if (selectedMode() == BotMode.PUSH && !swDefaultGreeting.isChecked && etMessageTemplate.text.isNullOrBlank()) {
            sheetMessage.show()
            etMessageTemplate.error = "Pesannya jangan kosong"
            return
        }

        saveSettings()
        val values = sliderDelay.values
        MiChatAutomationService.botMode = selectedMode()
        MiChatAutomationService.targetGender = selectedTarget()
        MiChatAutomationService.enableAnalyzeByIcon = modeIcon.isChecked
        MiChatAutomationService.enableAnalyzeByName = modeName.isChecked
        MiChatAutomationService.skipFriends = modeSkipFriends.isChecked
        MiChatAutomationService.onlySapaDia = modeOnlySapa.isChecked
        MiChatAutomationService.skipAlreadySentInHistory = true
        MiChatAutomationService.defaultGreetingOnly = swDefaultGreeting.isChecked
        MiChatAutomationService.messageTemplate =
            etMessageTemplate.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: DEFAULT_TEMPLATE
        MiChatAutomationService.minDelaySec = values[0].toInt()
        MiChatAutomationService.maxDelaySec = values.getOrElse(1) { values[0] }.toInt()
        MiChatAutomationService.maxTargetCount = if (swLimit.isChecked) sliderTarget.value.toInt() else 0

        startService(Intent(this, FloatingOverlayService::class.java))
        Toast.makeText(this,
            if (selectedMode() == BotMode.AUTO_REPLY) "Widget nongol — pencet ▶ di widget, bot bakal bales chat baru"
            else "Widget nongol — pencet ▶ GAS GARAP di MiChat",
            Toast.LENGTH_LONG).show()
        packageManager.getLaunchIntentForPackage("com.michatapp.im")?.let { startActivity(it) }
            ?: Toast.makeText(this, "MiChat belum ke-install", Toast.LENGTH_LONG).show()
    }

    // ================================================================ animasi

    private fun playEntranceAnimation() {
        val d = resources.displayMetrics.density
        for (i in 0 until contentMain.childCount) {
            val child = contentMain.getChildAt(i)
            child.alpha = 0f
            child.translationY = 16 * d
            child.animate().alpha(1f).translationY(0f).setStartDelay(35L * i).setDuration(320)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        btnLaunch.scaleX = 0.9f; btnLaunch.scaleY = 0.9f; btnLaunch.alpha = 0f
        btnLaunch.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(220).setDuration(400)
            .setInterpolator(OvershootInterpolator(1.6f)).start()
    }

    private fun animateTotal(target: Int) {
        val from = shownTotal
        shownTotal = target
        tvHistoryHint.text = if (::toggleBotMode.isInitialized && selectedMode() == BotMode.AUTO_REPLY)
            "Total kebales · liat aturan ›"
        else if (target == 0) "Total garapan · belum ada" else "Total garapan · liat riwayat ›"
        if (from == target) { tvTotal.text = target.toString(); return }
        ValueAnimator.ofInt(from, target).apply {
            duration = 800
            interpolator = DecelerateInterpolator()
            addUpdateListener { tvTotal.text = (it.animatedValue as Int).toString() }
            start()
        }
    }

    private fun pop(v: View) {
        v.animate().cancel()
        v.scaleX = 0.92f; v.scaleY = 0.92f
        v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
    }

    private fun shake(v: View) {
        val d = resources.displayMetrics.density
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            addUpdateListener {
                val t = it.animatedFraction
                v.translationX = (Math.sin(t * Math.PI * 6) * (1 - t) * 10 * d).toFloat()
            }
            start()
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun parseSpintax(text: String): String {
        var result = text
        val regex = Regex("\\{([^{}]+)\\}")
        val random = Random()
        var guard = 0
        while (regex.containsMatchIn(result) && guard++ < 20) {
            result = regex.replace(result) { m ->
                val choices = m.groupValues[1].split("|")
                choices[random.nextInt(choices.size)]
            }
        }
        return result
    }
}
