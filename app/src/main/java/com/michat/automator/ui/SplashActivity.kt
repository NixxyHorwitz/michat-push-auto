package com.michat.automator.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.michat.automator.R
import com.michat.automator.license.LicenseManager

/**
 * Layar pembuka: animasi logo + loader sambil mengecek lisensi ke server.
 * Setelah selesai → layar utama (lisensi sah) atau layar aktivasi.
 */
class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var routed = false
    private var ringAnim: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_MiChatAutomator_Main)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val logo = findViewById<View>(R.id.img_splash_logo)
        val ring = findViewById<View>(R.id.img_splash_ring)
        val title = findViewById<View>(R.id.tv_splash_title)
        val tagline = findViewById<View>(R.id.tv_splash_tagline)
        val status = findViewById<TextView>(R.id.tv_splash_status)

        // Logo "nendang" masuk
        logo.scaleX = 0.3f; logo.scaleY = 0.3f; logo.alpha = 0f
        logo.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600)
            .setInterpolator(OvershootInterpolator(2.2f)).start()
        ring.alpha = 0f
        ring.animate().alpha(1f).setStartDelay(200).setDuration(500).start()
        ringAnim = ObjectAnimator.ofFloat(ring, View.ROTATION, 0f, 360f).apply {
            duration = 1400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
        listOf(title, tagline).forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = 24f
            v.animate().alpha(1f).translationY(0f).setStartDelay(250L + i * 120)
                .setDuration(450).setInterpolator(DecelerateInterpolator()).start()
        }

        // Catat HP ini ke server (jalan walau belum masukin key)
        LicenseManager.ping(this)

        // Aksesibilitas putus karena app ditutup paksa → nyalakan lagi otomatis (butuh izin WRITE_SECURE_SETTINGS)
        com.michat.automator.util.AccessibilityHelper.ensureRunning(this)

        val startedAt = System.currentTimeMillis()
        val minShowMs = 1500L

        fun route(toMain: Boolean, statusText: String) {
            if (routed) return
            routed = true
            status.text = statusText
            val wait = (minShowMs - (System.currentTimeMillis() - startedAt)).coerceAtLeast(250)
            handler.postDelayed({
                val target = when {
                    toMain -> MainActivity::class.java
                    LicenseManager.isLocked(this) -> LockedActivity::class.java
                    else -> ActivationActivity::class.java
                }
                startActivity(Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
            }, wait)
        }

        handler.postDelayed({ if (!routed) status.text = "Ngecek lisensi…" }, 450)

        if (LicenseManager.savedKey(this) == null) {
            // Belum pernah aktivasi
            handler.postDelayed({ route(false, "Masukin key dulu ya 🔑") }, 600)
            return
        }

        // Cek ke server; jangan biarkan user nunggu lebih dari ~6 detik kalau sinyal jelek
        handler.postDelayed({
            if (!routed) route(LicenseManager.isValid(this), "Sinyal lemot, pake lisensi tersimpan")
        }, 6000)
        LicenseManager.refreshIfDue(this, force = true) {
            val ok = LicenseManager.isValid(this)
            route(ok, when {
                ok -> "Lisensi aman, gas! 🔥"
                LicenseManager.isLocked(this) -> "App lagi dikunci admin 🔒"
                else -> "Lisensi ga aktif 🔒"
            })
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ringAnim?.cancel()
        super.onDestroy()
    }
}
