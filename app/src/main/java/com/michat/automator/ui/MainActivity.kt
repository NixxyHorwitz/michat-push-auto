package com.michat.automator.ui

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.HapticFeedbackConstants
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
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.RangeSlider
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.michat.automator.R
import com.michat.automator.data.HistoryManager
import com.michat.automator.license.LicenseManager
import com.michat.automator.service.FloatingOverlayService
import com.michat.automator.service.MiChatAutomationService
import com.michat.automator.service.MiChatAutomationService.TargetGender
import com.michat.automator.util.AccessibilityHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "nx_main_settings"
        private const val DEFAULT_TEMPLATE = "{Halo|Hai|Pagi} kak, {salam kenal ya|lagi santai?}"
    }

    private lateinit var prefs: SharedPreferences

    private lateinit var scroll: NestedScrollView
    private lateinit var contentMain: LinearLayout
    private lateinit var chipLicense: TextView
    private lateinit var tvGreeting: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvStatusDot: TextView
    private lateinit var tvTotal: TextView
    private lateinit var tvTileTarget: TextView
    private lateinit var tvTileDelay: TextView
    private lateinit var tvTileLimit: TextView

    private lateinit var cardGuide: View
    private lateinit var tvPermSub: TextView
    private lateinit var layoutPermRows: View
    private lateinit var tvPermOverlayIcon: TextView
    private lateinit var tvPermOverlayDesc: TextView
    private lateinit var tvPermAccessIcon: TextView
    private lateinit var tvPermAccessDesc: TextView

    private lateinit var toggleGender: MaterialButtonToggleGroup
    private lateinit var swAnalyzeIcon: SwitchMaterial
    private lateinit var swAnalyzeName: SwitchMaterial
    private lateinit var swSkipFriends: SwitchMaterial
    private lateinit var swOnlySapa: SwitchMaterial
    private lateinit var swDefaultGreeting: SwitchMaterial
    private lateinit var layoutCustomMessage: LinearLayout
    private lateinit var etMessageTemplate: TextInputEditText
    private lateinit var tvMessagePreview: TextView

    private lateinit var sliderDelay: RangeSlider
    private lateinit var tvDelayValue: TextView
    private lateinit var swLimit: SwitchMaterial
    private lateinit var layoutLimit: View
    private lateinit var sliderTarget: Slider
    private lateinit var tvTargetValue: TextView

    private lateinit var tvHistoryCount: TextView
    private lateinit var btnLaunch: MaterialButton

    private var shownTotal = 0
    private var permsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MiChatAutomator_Main)
        super.onCreate(savedInstanceState)
        // Gerbang lisensi (biasanya sudah dicek di Splash)
        if (!LicenseManager.isValid(this)) {
            ActivationActivity.open(this)
            finish()
            return
        }
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        bindViews()
        applyResponsiveWidth()
        restoreSettings()
        setupInteractions()
        refreshLabels()
        refreshLicenseChip()
        playEntranceAnimation()
    }

    override fun onResume() {
        super.onResume()
        if (!::btnLaunch.isInitialized) return
        LicenseManager.onLicenseChanged = { onLicenseChanged() }
        if (!LicenseManager.isValid(this)) { lockApp(); return }
        refreshLicenseChip()
        // Verifikasi ke server tiap app dibuka + tiap 1 menit selama layar ini terbuka
        LicenseManager.refreshIfDue(this, force = true)
        contentMain.removeCallbacks(licenseTicker)
        contentMain.postDelayed(licenseTicker, 60_000L)
        refreshPermissionState()
        contentMain.postDelayed({
            if (!isFinishing) {
                refreshPermissionState()
                autoRepairAccessibility()
            }
        }, 1200)
        animateTotal(HistoryManager.getCount(this))
    }

    override fun onPause() {
        super.onPause()
        LicenseManager.onLicenseChanged = null
        if (::contentMain.isInitialized) contentMain.removeCallbacks(licenseTicker)
    }

    // ================================================================ setup

    private fun bindViews() {
        scroll = findViewById(R.id.scroll_main)
        contentMain = findViewById(R.id.content_main)
        chipLicense = findViewById(R.id.chip_license)
        tvGreeting = findViewById(R.id.tv_greeting)
        tvStatus = findViewById(R.id.tv_status)
        tvStatusDot = findViewById(R.id.tv_status_dot)
        tvTotal = findViewById(R.id.tv_total_garapan)
        tvTileTarget = findViewById(R.id.tv_tile_target)
        tvTileDelay = findViewById(R.id.tv_tile_delay)
        tvTileLimit = findViewById(R.id.tv_tile_limit)

        cardGuide = findViewById(R.id.card_guide)
        tvPermSub = findViewById(R.id.tv_perm_sub)
        layoutPermRows = findViewById(R.id.layout_perm_rows)
        tvPermOverlayIcon = findViewById(R.id.tv_perm_overlay_icon)
        tvPermOverlayDesc = findViewById(R.id.tv_perm_overlay_desc)
        tvPermAccessIcon = findViewById(R.id.tv_perm_access_icon)
        tvPermAccessDesc = findViewById(R.id.tv_perm_access_desc)

        toggleGender = findViewById(R.id.toggle_gender)
        swAnalyzeIcon = findViewById(R.id.sw_analyze_icon)
        swAnalyzeName = findViewById(R.id.sw_analyze_name)
        swSkipFriends = findViewById(R.id.sw_skip_friends)
        swOnlySapa = findViewById(R.id.sw_only_sapa)
        swDefaultGreeting = findViewById(R.id.sw_default_greeting)
        layoutCustomMessage = findViewById(R.id.layout_custom_message)
        etMessageTemplate = findViewById(R.id.et_message_template)
        tvMessagePreview = findViewById(R.id.tv_message_preview)

        sliderDelay = findViewById(R.id.slider_delay)
        tvDelayValue = findViewById(R.id.tv_delay_value)
        swLimit = findViewById(R.id.sw_limit)
        layoutLimit = findViewById(R.id.layout_limit)
        sliderTarget = findViewById(R.id.slider_target)
        tvTargetValue = findViewById(R.id.tv_target_value)

        tvHistoryCount = findViewById(R.id.tv_main_history_count)
        btnLaunch = findViewById(R.id.btn_launch_overlay)

        findViewById<TextView>(R.id.tv_version).text = try {
            "v" + packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) { "v1.0" }

        tvGreeting.text = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
            in 4..10 -> "Pagi! Siap ngegarap? ☀️"
            in 11..14 -> "Siang! Gas ngegarap? 🔥"
            in 15..18 -> "Sore! Lanjut ngegarap? 🌇"
            else -> "Malem! Masih kuat ngegarap? 🌙"
        }
    }

    /** Tablet / landscape: konten max 640dp di tengah */
    private fun applyResponsiveWidth() {
        val maxWidthDp = 640
        if (resources.configuration.screenWidthDp > maxWidthDp + 32) {
            val d = resources.displayMetrics.density
            contentMain.layoutParams = (contentMain.layoutParams as FrameLayout.LayoutParams).apply {
                width = (maxWidthDp * d).toInt()
            }
            (btnLaunch.parent as View).layoutParams = ((btnLaunch.parent as View).layoutParams as FrameLayout.LayoutParams).apply {
                width = (maxWidthDp * d).toInt()
                gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            }
        }
    }

    private fun restoreSettings() {
        when (prefs.getString("target", TargetGender.FEMALE.name)) {
            TargetGender.MALE.name -> toggleGender.check(R.id.btn_gender_male)
            TargetGender.ALL.name -> toggleGender.check(R.id.btn_gender_all)
            else -> toggleGender.check(R.id.btn_gender_female)
        }
        swAnalyzeIcon.isChecked = prefs.getBoolean("icon", true)
        swAnalyzeName.isChecked = prefs.getBoolean("name", true)
        swSkipFriends.isChecked = prefs.getBoolean("skip_friends", true)
        swOnlySapa.isChecked = prefs.getBoolean("only_sapa", true)
        swDefaultGreeting.isChecked = prefs.getBoolean("default_greeting", true)
        layoutCustomMessage.visibility = if (swDefaultGreeting.isChecked) View.GONE else View.VISIBLE
        etMessageTemplate.setText(prefs.getString("template", DEFAULT_TEMPLATE))

        val min = prefs.getInt("min_delay", 3).coerceIn(1, 30).toFloat()
        val max = prefs.getInt("max_delay", 6).coerceIn(1, 30).toFloat()
        sliderDelay.values = listOf(minOf(min, max), maxOf(min, max))

        swLimit.isChecked = prefs.getBoolean("limit_enabled", false)
        layoutLimit.visibility = if (swLimit.isChecked) View.VISIBLE else View.GONE
        sliderTarget.value = prefs.getInt("limit_value", 50).coerceIn(1, 500).toFloat()

        cardGuide.visibility = if (prefs.getBoolean("guide_dismissed", false)) View.GONE else View.VISIBLE
    }

    private fun setupInteractions() {
        toggleGender.addOnButtonCheckedListener { group, _, isChecked ->
            if (isChecked) {
                group.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                refreshLabels()
                pop(tvTileTarget)
                saveSettings()
            }
        }

        listOf(swAnalyzeIcon, swAnalyzeName, swSkipFriends, swOnlySapa).forEach { sw ->
            sw.setOnCheckedChangeListener { v, _ ->
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                saveSettings()
            }
        }

        swDefaultGreeting.setOnCheckedChangeListener { v, isChecked ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            animateLayout()
            layoutCustomMessage.visibility = if (isChecked) View.GONE else View.VISIBLE
            saveSettings()
        }

        swLimit.setOnCheckedChangeListener { v, isChecked ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            animateLayout()
            layoutLimit.visibility = if (isChecked) View.VISIBLE else View.GONE
            refreshLabels()
            pop(tvTileLimit)
            saveSettings()
        }

        etMessageTemplate.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateMessagePreview()
                saveSettings()
            }
        })
        findViewById<View>(R.id.btn_shuffle).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            updateMessagePreview()
            pop(tvMessagePreview)
        }

        sliderDelay.addOnChangeListener { slider, _, fromUser ->
            refreshLabels()
            if (fromUser) slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        sliderDelay.addOnSliderTouchListener(object : RangeSlider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: RangeSlider) {}
            override fun onStopTrackingTouch(slider: RangeSlider) = saveSettings()
        })
        sliderTarget.addOnChangeListener { slider, _, fromUser ->
            refreshLabels()
            if (fromUser) slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        sliderTarget.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) = saveSettings()
        })

        findViewById<View>(R.id.btn_guide_ok).setOnClickListener {
            prefs.edit().putBoolean("guide_dismissed", true).apply()
            cardGuide.animate().alpha(0f).translationY(-20f).setDuration(220).withEndAction {
                animateLayout()
                cardGuide.visibility = View.GONE
            }.start()
        }

        findViewById<View>(R.id.row_perm_overlay).setOnClickListener { openOverlaySettings() }
        findViewById<View>(R.id.row_perm_access).setOnClickListener { openAccessibilitySettings() }
        findViewById<View>(R.id.card_permissions).setOnClickListener {
            // Kalau izin sudah beres, ketuk kartu buat liat detailnya
            if (permsReady) {
                animateLayout()
                layoutPermRows.visibility = if (layoutPermRows.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }

        findViewById<View>(R.id.layout_btn_history).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        chipLicense.setOnClickListener { showLicenseDialog() }

        findViewById<View>(R.id.layout_credit).setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val credit = findViewById<TextView>(R.id.tv_credit)
            credit.setTextColor(ContextCompat.getColor(this, R.color.nx_primary))
            credit.text = "Made with 💚 by Nixxy"
            pop(credit)
        }

        btnLaunch.setOnClickListener { launchBot() }
        updateMessagePreview()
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
        if (!LicenseManager.isValid(this)) lockApp() else refreshLicenseChip()
    }

    private fun lockApp() {
        MiChatAutomationService.instance?.stopBot()
        ActivationActivity.open(this)
        finish()
    }

    private fun refreshLicenseChip() {
        val lic = LicenseManager.current(this) ?: return
        chipLicense.text = if (lic.expiresAt == null) "♾️ Permanen" else "⏳ ${LicenseManager.remainingText(this)}"
    }

    private fun showLicenseDialog() {
        val lic = LicenseManager.current(this) ?: return
        val masked = lic.key.take(8) + "••••-" + lic.key.takeLast(4)
        val exp = lic.expiresAt?.let {
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(it))
        } ?: "Permanen"
        val deviceId = LicenseManager.deviceId(this)
        val msg = "Key: $masked\n" +
            "Paket: ${lic.planName} · semua fitur kebuka\n" +
            "Aktif s/d: $exp\n" +
            "Sisa: ${LicenseManager.remainingText(this)}\n\n" +
            "Device ID: $deviceId"
        AlertDialog.Builder(this)
            .setTitle("🔑 Lisensi lo")
            .setMessage(msg)
            .setPositiveButton("Cek sekarang") { _, _ ->
                LicenseManager.refreshIfDue(this, force = true) { res ->
                    val text = when (res) {
                        is LicenseManager.Result.Ok -> "Lisensi aman ✓"
                        is LicenseManager.Result.Fail -> res.message
                        null -> "Barusan udah dicek ✓"
                    }
                    refreshLicenseChip()
                    Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Salin Device ID") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Device ID", deviceId))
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

    // ================================================================ state

    private fun selectedTarget(): TargetGender = when (toggleGender.checkedButtonId) {
        R.id.btn_gender_male -> TargetGender.MALE
        R.id.btn_gender_all -> TargetGender.ALL
        else -> TargetGender.FEMALE
    }

    private fun refreshLabels() {
        val values = sliderDelay.values
        val min = values[0].toInt()
        val max = values.getOrElse(1) { values[0] }.toInt()
        val delayText = if (min == max) "$min dtk" else "$min – $max dtk"
        tvDelayValue.text = delayText
        tvTileDelay.text = delayText.replace(" – ", "–")

        val limit = sliderTarget.value.toInt()
        tvTargetValue.text = "$limit garapan"
        tvTileLimit.text = if (swLimit.isChecked) "$limit" else "∞"

        when (selectedTarget()) {
            TargetGender.FEMALE -> {
                tvTileTarget.text = "♀ Cewek"
                tvTileTarget.setTextColor(ContextCompat.getColor(this, R.color.nx_pink))
            }
            TargetGender.MALE -> {
                tvTileTarget.text = "♂ Cowok"
                tvTileTarget.setTextColor(ContextCompat.getColor(this, R.color.nx_blue))
            }
            TargetGender.ALL -> {
                tvTileTarget.text = "⚥ Semua"
                tvTileTarget.setTextColor(ContextCompat.getColor(this, R.color.nx_accent))
            }
        }
    }

    private fun saveSettings() {
        val values = sliderDelay.values
        prefs.edit()
            .putString("target", selectedTarget().name)
            .putBoolean("icon", swAnalyzeIcon.isChecked)
            .putBoolean("name", swAnalyzeName.isChecked)
            .putBoolean("skip_friends", swSkipFriends.isChecked)
            .putBoolean("only_sapa", swOnlySapa.isChecked)
            .putBoolean("default_greeting", swDefaultGreeting.isChecked)
            .putString("template", etMessageTemplate.text?.toString() ?: DEFAULT_TEMPLATE)
            .putInt("min_delay", values[0].toInt())
            .putInt("max_delay", values.getOrElse(1) { values[0] }.toInt())
            .putBoolean("limit_enabled", swLimit.isChecked)
            .putInt("limit_value", sliderTarget.value.toInt())
            .apply()
    }

    private fun updateMessagePreview() {
        val tpl = etMessageTemplate.text?.toString()?.trim().orEmpty()
        tvMessagePreview.text = if (tpl.isEmpty()) "Tulis pesannya dulu…" else "“${parseSpintax(tpl)}”"
    }

    // ================================================================ izin

    private fun hasOverlayPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun isAccessibilityEnabled(): Boolean = AccessibilityHelper.isRunning()

    private var repairInFlight = false
    private var lastRepairAt = 0L

    private fun autoRepairAccessibility() {
        if (AccessibilityHelper.isRunning() || repairInFlight) return
        if (!AccessibilityHelper.canSelfRepair(this)) return
        val now = System.currentTimeMillis()
        if (now - lastRepairAt < 5000) return
        lastRepairAt = now
        repairInFlight = true
        tvPermAccessDesc.text = "Nyalain ulang otomatis…"
        tvPermAccessDesc.setTextColor(ContextCompat.getColor(this, R.color.nx_warn))
        AccessibilityHelper.repair(this) { ok ->
            repairInFlight = false
            if (isFinishing) return@repair
            refreshPermissionState()
            if (ok) Toast.makeText(this, "Aksesibilitas nyala lagi ✓", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshPermissionState() {
        val overlay = hasOverlayPermission()
        val a11yState = AccessibilityHelper.state(this)
        val access = a11yState == AccessibilityHelper.State.RUNNING
        stylePermission(tvPermOverlayIcon, tvPermOverlayDesc, overlay, "Buat widget melayang · tap buat nyalain")
        val accessHint = when {
            a11yState == AccessibilityHelper.State.STUCK && !AccessibilityHelper.canSelfRepair(this) ->
                "Putus abis app ditutup · tap buat benerin"
            a11yState == AccessibilityHelper.State.STUCK -> "Putus, lagi dinyalain ulang…"
            else -> "Biar bot bisa baca & mencet layar · tap buat nyalain"
        }
        stylePermission(tvPermAccessIcon, tvPermAccessDesc, access, accessHint)
        if (access && AccessibilityHelper.canSelfRepair(this)) tvPermAccessDesc.text = "Nyala · auto pulih kalo app ditutup"

        val ready = overlay && access
        val wasReady = permsReady
        permsReady = ready
        tvPermSub.text = if (ready) "Semua izin aman ✓ (tap buat detail)" else "${listOf(overlay, access).count { it }} dari 2 beres. Tap yang kuning ya"
        tvPermSub.setTextColor(ContextCompat.getColor(this, if (ready) R.color.nx_primary else R.color.nx_warn))
        if (ready != wasReady || !ready) layoutPermRows.visibility = if (ready) View.GONE else View.VISIBLE

        val color = ContextCompat.getColor(this, if (ready) R.color.nx_primary else R.color.nx_warn)
        tvStatusDot.setTextColor(color)
        tvStatus.text = when {
            MiChatAutomationService.isRunning -> "Lagi ngegarap… 🔥"
            ready -> "Siap gas 🔥"
            else -> "Beresin izin dulu ya ⚠️"
        }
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
        if (hasOverlayPermission()) {
            Toast.makeText(this, "Izin ini udah nyala ✓", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun openAccessibilitySettings() {
        if (isAccessibilityEnabled()) {
            Toast.makeText(this, "Aksesibilitas udah nyala ✓", Toast.LENGTH_SHORT).show()
            return
        }
        if (AccessibilityHelper.canSelfRepair(this)) {
            lastRepairAt = 0L
            autoRepairAccessibility()
            return
        }
        showAccessibilityHelp()
    }

    private fun showAccessibilityHelp() {
        val stuck = AccessibilityHelper.state(this) == AccessibilityHelper.State.STUCK
        val msg = if (stuck)
            "Layanannya keliatan nyala tapi putus. Di Setelan, MATIIN lalu NYALAIN lagi \"MiChat Push Auto\"."
        else
            "Di Setelan → Aksesibilitas, cari \"MiChat Push Auto\" terus nyalain."
        AlertDialog.Builder(this)
            .setTitle("Nyalain aksesibilitas")
            .setMessage(msg)
            .setPositiveButton("Buka Setelan") { _, _ -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNeutralButton("Salin perintah adb") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("adb", AccessibilityHelper.adbGrantCommand(this)))
                Toast.makeText(this, "Perintah buat auto-pulih disalin", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    // ================================================================ gas

    private fun launchBot() {
        btnLaunch.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        pop(btnLaunch)

        if (!LicenseManager.isValid(this)) { lockApp(); return }
        if (!hasOverlayPermission()) {
            focusCard(R.id.card_permissions)
            Toast.makeText(this, "Nyalain izin tampil di atas app dulu ya", Toast.LENGTH_SHORT).show()
            openOverlaySettings()
            return
        }
        if (!isAccessibilityEnabled()) {
            focusCard(R.id.card_permissions)
            if (AccessibilityHelper.canSelfRepair(this)) {
                Toast.makeText(this, "Nyalain ulang aksesibilitas, coba lagi bentar…", Toast.LENGTH_SHORT).show()
                lastRepairAt = 0L
                autoRepairAccessibility()
            } else {
                showAccessibilityHelp()
            }
            return
        }
        if (!swDefaultGreeting.isChecked && etMessageTemplate.text.isNullOrBlank()) {
            focusCard(R.id.card_message)
            etMessageTemplate.error = "Pesannya jangan kosong"
            return
        }

        saveSettings()
        val values = sliderDelay.values
        MiChatAutomationService.targetGender = selectedTarget()
        MiChatAutomationService.enableAnalyzeByIcon = swAnalyzeIcon.isChecked
        MiChatAutomationService.enableAnalyzeByName = swAnalyzeName.isChecked
        MiChatAutomationService.skipFriends = swSkipFriends.isChecked
        MiChatAutomationService.onlySapaDia = swOnlySapa.isChecked
        MiChatAutomationService.skipAlreadySentInHistory = true
        MiChatAutomationService.defaultGreetingOnly = swDefaultGreeting.isChecked
        MiChatAutomationService.messageTemplate =
            etMessageTemplate.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: DEFAULT_TEMPLATE
        MiChatAutomationService.minDelaySec = values[0].toInt()
        MiChatAutomationService.maxDelaySec = values.getOrElse(1) { values[0] }.toInt()
        MiChatAutomationService.maxTargetCount = if (swLimit.isChecked) sliderTarget.value.toInt() else 0

        startService(Intent(this, FloatingOverlayService::class.java))
        Toast.makeText(this, "Widget nongol — pencet ▶ GAS GARAP di MiChat", Toast.LENGTH_LONG).show()

        packageManager.getLaunchIntentForPackage("com.michatapp.im")?.let { startActivity(it) }
            ?: Toast.makeText(this, "MiChat belum ke-install", Toast.LENGTH_LONG).show()
    }

    // ================================================================ animasi

    private fun animateLayout() {
        TransitionManager.beginDelayedTransition(contentMain, AutoTransition().setDuration(220))
    }

    private fun playEntranceAnimation() {
        val d = resources.displayMetrics.density
        for (i in 0 until contentMain.childCount) {
            val child = contentMain.getChildAt(i)
            child.alpha = 0f
            child.translationY = 24 * d
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(50L * i).setDuration(360)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        btnLaunch.scaleX = 0.9f; btnLaunch.scaleY = 0.9f; btnLaunch.alpha = 0f
        btnLaunch.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setStartDelay(250).setDuration(420)
            .setInterpolator(OvershootInterpolator(1.6f)).start()
    }

    private fun animateTotal(target: Int) {
        val from = shownTotal
        shownTotal = target
        tvHistoryCount.text = if (target == 0) "Belum ada yang digarap" else "$target orang udah digarap"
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
        v.animate().scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(OvershootInterpolator(3f)).start()
    }

    private fun focusCard(viewId: Int) {
        val target = findViewById<View>(viewId)
        scroll.smoothScrollTo(0, (target.top - 16).coerceAtLeast(0))
        val d = resources.displayMetrics.density
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            addUpdateListener {
                val t = it.animatedFraction
                target.translationX = (Math.sin(t * Math.PI * 6) * (1 - t) * 10 * d).toFloat()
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
