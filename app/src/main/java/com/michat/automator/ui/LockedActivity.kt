package com.michat.automator.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.michat.automator.R
import com.michat.automator.license.LicenseManager

/** Layar saat admin mengunci app: bukan halaman masukin key. Cek otomatis tiap 20 detik. */
class LockedActivity : AppCompatActivity() {

    companion object {
        private const val POLL_MS = 20_000L

        fun open(ctx: Context) {
            ctx.startActivity(
                Intent(ctx, LockedActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var tvStatus: TextView
    private lateinit var btnRetry: MaterialButton

    private val poller = object : Runnable {
        override fun run() {
            check(silent = true)
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MiChatAutomator_Main)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_locked)

        tvStatus = findViewById(R.id.tv_lock_status)
        btnRetry = findViewById(R.id.btn_lock_retry)

        val deviceId = LicenseManager.deviceId(this)
        val key = LicenseManager.savedKey(this)
        val masked = key?.let { it.take(8) + "••••-" + it.takeLast(4) } ?: "-"
        findViewById<TextView>(R.id.tv_lock_device).text = "📱 ${LicenseManager.deviceLabel()}"
        findViewById<TextView>(R.id.tv_lock_device_id).text = "Device ID: $deviceId"
        findViewById<TextView>(R.id.tv_lock_key).text = "Key: $masked"
        LicenseManager.lastError(this)?.let { findViewById<TextView>(R.id.tv_lock_message).text = it }

        btnRetry.setOnClickListener { check(silent = false) }
        findViewById<View>(R.id.btn_lock_copy).setOnClickListener {
            val info = "HP: ${LicenseManager.deviceLabel()}\nDevice ID: $deviceId\nKey: ${key ?: "-"}"
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Info", info))
            Toast.makeText(this, "Info HP & key disalin, kirim ke penjual ya", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btn_lock_change_key).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage("Ganti ke key lain? Key yang sekarang dilepas dari app ini.")
                .setPositiveButton("Ganti") { _, _ ->
                    LicenseManager.signOut(this)
                    ActivationActivity.open(this)
                    finish()
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        animateLock()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(poller)
        handler.postDelayed(poller, POLL_MS)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poller)
    }

    private fun check(silent: Boolean) {
        if (!silent) {
            btnRetry.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            btnRetry.isEnabled = false
            btnRetry.text = "Ngecek…"
        }
        LicenseManager.refreshIfDue(this, force = true) { res ->
            btnRetry.isEnabled = true
            btnRetry.text = "🔄  Cek lagi"
            when {
                LicenseManager.isValid(this) -> {
                    Toast.makeText(this, "Kunci dibuka 🔓 Gas lagi!", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    finish()
                }
                !LicenseManager.isLocked(this) -> {
                    // Bukan dikunci lagi tapi tidak valid (dicabut/kadaluarsa) → halaman key
                    ActivationActivity.open(this)
                    finish()
                }
                else -> {
                    tvStatus.text = when (res) {
                        is LicenseManager.Result.Fail ->
                            if (res.code == "network") "Ga bisa konek server, cek internet" else "Masih dikunci · dicek otomatis tiap 20 detik"
                        else -> "Masih dikunci · dicek otomatis tiap 20 detik"
                    }
                    if (!silent) shake(findViewById(R.id.tv_lock_icon))
                }
            }
        }
    }

    private fun animateLock() {
        val icon = findViewById<View>(R.id.tv_lock_icon)
        val glow = findViewById<View>(R.id.v_lock_glow)
        icon.scaleX = 0.3f; icon.scaleY = 0.3f; icon.alpha = 0f
        icon.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(550)
            .setInterpolator(OvershootInterpolator(2.4f)).start()
        fun pulse() {
            if (isFinishing) return
            glow.animate().scaleX(1.12f).scaleY(1.12f).alpha(0.5f).setDuration(900).withEndAction {
                glow.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(900).withEndAction { pulse() }.start()
            }.start()
        }
        pulse()
    }

    private fun shake(v: View) {
        val d = resources.displayMetrics.density
        v.animate().translationX(10 * d).setDuration(60).withEndAction {
            v.animate().translationX(-10 * d).setDuration(60).withEndAction {
                v.animate().translationX(0f).setDuration(60).start()
            }.start()
        }.start()
    }
}
