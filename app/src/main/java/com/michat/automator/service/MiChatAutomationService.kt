package com.michat.automator.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.michat.automator.data.AutoReplyStore
import com.michat.automator.data.HistoryManager
import com.michat.automator.license.LicenseManager
import com.michat.automator.util.GenderAnalyzer
import java.util.Random

class MiChatAutomationService : AccessibilityService() {

    /** Mode bot: Push (sapa Pengguna di Sekitar) atau Auto Reply (bales chat yang belum dibaca) */
    enum class BotMode(val label: String) {
        PUSH("Push"),
        AUTO_REPLY("Auto Reply")
    }

    enum class TargetGender(val label: String) {
        FEMALE("Cewek"),
        MALE("Cowok"),
        ALL("Semua")
    }

    companion object {
        private const val TAG = "MiChatAutoService"
        private const val MAX_NO_PROGRESS_SCROLLS = 3
        private const val MAX_ICON_SHOT_ATTEMPTS = 4
        private const val MICHAT_PACKAGE = "com.michatapp.im"
        private const val UNKNOWN_SCREEN_TIMEOUT_MS = 2500L
        private const val LICENSE_CHECK_INTERVAL_MS = 3 * 60_000L
        private val KNOWN_SCREEN_IDS = listOf(
            "com.michatapp.im:id/request_information",
            "com.michatapp.im:id/scv_user_detail",
            "com.michatapp.im:id/peopleNearbyContent",
            "com.michatapp.im:id/peopleNearby_item",
            "com.michatapp.im:id/tab_contacts"
        )
        var instance: MiChatAutomationService? = null
        var isRunning: Boolean = false

        // Target Gender & Toggle Analisis
        var targetGender: TargetGender = TargetGender.FEMALE
        var enableAnalyzeByName: Boolean = true
        var enableAnalyzeByIcon: Boolean = true

        // Filter Teman
        var skipFriends: Boolean = true
        var onlySapaDia: Boolean = true
        var skipAlreadySentInHistory: Boolean = true // selalu aktif

        // Opsi Pesan
        var defaultGreetingOnly: Boolean = true
        var messageTemplate: String = "{Halo|Hai|Pagi} kak, {salam kenal ya|lagi santai?}"

        // Delay & Limit
        var minDelaySec: Int = 3
        var maxDelaySec: Int = 6
        var maxTargetCount: Int = 0 // 0 = tanpa batas

        var sentCount: Int = 0
        var botMode: BotMode = BotMode.PUSH
        var statusListener: ((String, Int) -> Unit)? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private val sentUserSet = mutableSetOf<String>()

    private var currentTargetName: String? = null
    private var currentTargetGender: String = "Unknown"
    private var hasSentGreetingForCurrentTarget = false

    private var isWaitingCooldown = false
    private var lastActionTime = 0L
    private var unknownScreenSince = 0L
    private var lastLicenseCheck = 0L

    private fun now0() = System.currentTimeMillis()

    // Deteksi akhir daftar Pengguna di Sekitar
    private var lastListSignature: String? = null
    private var noScrollProgressCount = 0


    private val botLoopRunnable = object : Runnable {
        override fun run() {
            if (isRunning) {
                if (!isWaitingCooldown) {
                    val root = rootInActiveWindow
                    if (root != null) {
                        evaluateAndAct(root)
                    }
                }
                handler.postDelayed(this, 300)
            }
        }
    }

    // Build debug saja: baca ikon gender di profil yang sedang terbuka TANPA menekan apa pun.
    // adb shell am broadcast -a com.michat.automator.DEBUG_ICON
    private var debugIconReceiver: android.content.BroadcastReceiver? = null

    private fun registerDebugIconReceiver() {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: android.content.Intent?) {
                val root = rootInActiveWindow ?: return
                if (i?.action == "com.michat.automator.DEBUG_CHAT") {
                    // Simulasi auto reply di chat yang sedang terbuka: TIDAK mengetik / mengirim
                    val input = findEditable(root)
                    val last = input?.let { lastMessage(root, it) }
                    val send = findSendButton(root)
                    val reply = last?.let { AutoReplyStore.replyFor(applicationContext, it.first) }
                    Log.d(TAG, "DEBUG_CHAT: input=${input != null} last=$last sendBtn=${send?.viewIdResourceName} reply=$reply")
                    return
                }
                val icon = findNodeById(root, "com.michatapp.im:id/img_gender")
                val name = findNodeById(root, "com.michatapp.im:id/nameMain")?.text?.toString() ?: "?"
                if (icon == null) { Log.d(TAG, "DEBUG_ICON: ikon gender tidak ditemukan"); return }
                val rect = Rect().also { icon.getBoundsInScreen(it) }
                FloatingOverlayService.setHiddenForCapture(true)
                handler.postDelayed({
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        takeScreenshot(Display.DEFAULT_DISPLAY, applicationContext.mainExecutor,
                            object : AccessibilityService.TakeScreenshotCallback {
                                override fun onSuccess(res: AccessibilityService.ScreenshotResult) {
                                    val bmp = Bitmap.wrapHardwareBuffer(res.hardwareBuffer, res.colorSpace)
                                        ?.copy(Bitmap.Config.ARGB_8888, false)
                                    res.hardwareBuffer.close()
                                    val g = bmp?.let { GenderAnalyzer.analyzeGenderFromIconColor(it, rect) }
                                    bmp?.recycle()
                                    FloatingOverlayService.setHiddenForCapture(false)
                                    Log.d(TAG, "DEBUG_ICON: '$name' rect=$rect -> $g")
                                }
                                override fun onFailure(code: Int) {
                                    FloatingOverlayService.setHiddenForCapture(false)
                                    Log.d(TAG, "DEBUG_ICON: screenshot gagal $code")
                                }
                            })
                    }
                }, 160)
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(this, r,
            android.content.IntentFilter("com.michat.automator.DEBUG_ICON").apply { addAction("com.michat.automator.DEBUG_CHAT") },
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        debugIconReceiver = r
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        registerDebugIconReceiver()
        Log.i(TAG, "MiChat Automation Service connected.")
    }

    override fun onDestroy() {
        debugIconReceiver?.let { try { unregisterReceiver(it) } catch (_: Throwable) {} }
        super.onDestroy()
        instance = null
        isRunning = false
        handler.removeCallbacksAndMessages(null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isRunning || isWaitingCooldown) return
        val root = rootInActiveWindow ?: return
        if (event?.packageName?.toString() == "com.michatapp.im") {
            val now = System.currentTimeMillis()
            if (now - lastActionTime > 250) {
                evaluateAndAct(root)
            }
        }
    }

    override fun onInterrupt() {
        stopBot()
    }

    fun startBot() {
        if (isRunning) return
        // Lisensi wajib valid; fitur dibatasi sesuai paket (tidak bisa diakali dari UI)
        if (!LicenseManager.isValid(applicationContext)) {
            updateStatus("🔒 Lisensi ga aktif. Buka app buat aktivasi.")
            return
        }
        val f = LicenseManager.features(applicationContext)
        if ((botMode == BotMode.PUSH && !f.push) || (botMode == BotMode.AUTO_REPLY && !f.autoReply)) {
            updateStatus("🔒 Mode ${botMode.label} ga termasuk lisensi lo")
            return
        }
        if (!f.genderIcon) enableAnalyzeByIcon = false
        if (!f.customMessage) defaultGreetingOnly = true
        lastLicenseCheck = System.currentTimeMillis()
        isRunning = true
        sentCount = 0
        sentUserSet.clear()
        // Riwayat selalu dimuat: kontak yang sudah pernah disapa tidak dikirimi lagi
        sentUserSet.addAll(HistoryManager.getSentNicknames(applicationContext))
        profileGenderKey = null
        currentTargetName = null
        currentTargetGender = "Unknown"
        hasSentGreetingForCurrentTarget = false
        isWaitingCooldown = false
        lastActionTime = 0L
        lastListSignature = null
        noScrollProgressCount = 0
        unknownScreenSince = 0L
        replyStage = ReplyStage.IDLE
        repliedMessages.clear()

        updateStatus(if (botMode == BotMode.AUTO_REPLY) "Gas! Mode Auto Reply 💬" else "Gas! Incaran: ${targetGender.label} 🔥")
        handler.removeCallbacks(botLoopRunnable)
        handler.post(botLoopRunnable)
    }

    fun stopBot() {
        isRunning = false
        isWaitingCooldown = false
        handler.removeCallbacksAndMessages(null)
        FloatingOverlayService.setHiddenForCapture(false)
        FloatingOverlayService.hideTargetMarker()
        updateStatus("Bot rehat dulu ✋")
    }

    private fun evaluateAndAct(root: AccessibilityNodeInfo) {
        if (!isRunning || isWaitingCooldown) return

        // Cek ke server tiap interval selama bot jalan; jika ditolak, token langsung dihapus
        if (now0() - lastLicenseCheck > LICENSE_CHECK_INTERVAL_MS) {
            lastLicenseCheck = now0()
            LicenseManager.refreshIfDue(applicationContext, force = true)
        }
        // Cek lokal tiap putaran (tanpa internet): habis/dihapus/dicabut → bot berhenti seketika
        if (!LicenseManager.isValid(applicationContext)) {
            updateStatus("🔒 Lisensi abis/ga aktif. Bot distop.")
            stopBot()
            return
        }

        if (maxTargetCount > 0 && sentCount >= maxTargetCount) {
            if (botMode == BotMode.AUTO_REPLY && findEditable(root) != null) performGlobalAction(GLOBAL_ACTION_BACK)
            updateStatus("Target sesi kelar ($sentCount/$maxTargetCount) 🎉")
            stopBot()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastActionTime < 250) return

        if (botMode == BotMode.AUTO_REPLY) {
            evaluateAutoReply(root, now)
            return
        }

        if (isKnownScreen(root)) unknownScreenSince = 0L

        // 1. Layar Form Sapa (NewContactRequestSendActivity)
        val requestInfoInput = findNodeById(root, "com.michatapp.im:id/request_information")
        val sendBtn = findNodeById(root, "com.michatapp.im:id/action_button")
        if (requestInfoInput != null && sendBtn != null && sendBtn.text?.toString() == "Kirim") {
            if (hasSentGreetingForCurrentTarget) {
                return
            }
            lastActionTime = now
            handleSendMessageScreen(requestInfoInput, sendBtn)
            return
        }

        // 2. Layar Detail Profil Pengguna (UserDetailActivity)
        val actionText = findNodeById(root, "com.michatapp.im:id/action_textview")
        val userDetailRoot = findNodeById(root, "com.michatapp.im:id/scv_user_detail")
        if (actionText != null && userDetailRoot != null) {
            lastActionTime = now
            handleProfileDetailScreen(root, actionText)
            return
        }

        // 3. Layar Pengguna di Sekitar (PeopleNearbyActivity)
        val nearbyList = findNodeById(root, "com.michatapp.im:id/peopleNearbyContent")
        if (nearbyList != null) {
            hasSentGreetingForCurrentTarget = false
            lastActionTime = now
            profileGenderKey = null

            handleNearbyListScreen(root, nearbyList)
            return
        }

        // 4. Layar Beranda / Home (MainTabsActivity) -> Masuk Menu Otomatis
        val tabContacts = findNodeById(root, "com.michatapp.im:id/tab_contacts")
        val peopleNearbyItem = findNodeById(root, "com.michatapp.im:id/peopleNearby_item")

        if (peopleNearbyItem != null) {
            lastActionTime = now
            updateStatus("Buka Pengguna di Sekitar…")
            clickNode(peopleNearbyItem)
            return
        } else if (tabContacts != null) {
            lastActionTime = now
            updateStatus("Buka tab Teman…")
            clickNode(tabContacts)
            return
        }

        // 5. Layar tidak dikenal di MiChat (mis. layar chat setelah sapaan, iklan, popup).
        //    Tanpa ini bot diam di layar tersebut dan terlihat seperti berhenti.
        if (root.packageName?.toString() == MICHAT_PACKAGE) {
            if (unknownScreenSince == 0L) {
                unknownScreenSince = now
            } else if (now - unknownScreenSince > UNKNOWN_SCREEN_TIMEOUT_MS) {
                unknownScreenSince = 0L
                lastActionTime = now
                updateStatus("Nyasar ke layar lain, balik ke list…")
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    private fun isKnownScreen(root: AccessibilityNodeInfo): Boolean =
        KNOWN_SCREEN_IDS.any { findNodeById(root, it) != null }

    /**
     * Memproses form sapaan
     */
    private fun handleSendMessageScreen(inputNode: AccessibilityNodeInfo, sendBtn: AccessibilityNodeInfo) {
        FloatingOverlayService.hideTargetMarker()
        val targetName = currentTargetName ?: "Pengguna"
        val genderStr = currentTargetGender

        if (defaultGreetingOnly) {
            updateStatus("Kirim sapaan bawaan…")
            clickNode(sendBtn)
            hasSentGreetingForCurrentTarget = true
            sentCount++
            HistoryManager.addRecord(applicationContext, targetName, genderStr, "Sapaan Default")
            updateStatus(if (maxTargetCount > 0) "✅ Kegarap: $targetName ($sentCount/$maxTargetCount)" else "✅ Kegarap: $targetName (#$sentCount)")

            handler.postDelayed({
                if (findNodeById(rootInActiveWindow ?: return@postDelayed, "com.michatapp.im:id/request_information") != null) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }, 300)
        } else {
            updateStatus("Ngetik pesan custom…")
            val msg = parseSpintax(messageTemplate)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, msg)
            }
            inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

            handler.postDelayed({
                if (!isRunning) return@postDelayed
                updateStatus("Pencet Kirim…")
                clickNode(sendBtn)
                hasSentGreetingForCurrentTarget = true
                sentCount++
                HistoryManager.addRecord(applicationContext, targetName, genderStr, "Pesan Custom")
                updateStatus(if (maxTargetCount > 0) "✅ Kegarap: $targetName ($sentCount/$maxTargetCount)" else "✅ Kegarap: $targetName (#$sentCount)")

                handler.postDelayed({
                    if (findNodeById(rootInActiveWindow ?: return@postDelayed, "com.michatapp.im:id/request_information") != null) {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                }, 300)
            }, 200)
        }
    }

    /**
     * Layar profil pengguna
     */
    private fun handleProfileDetailScreen(root: AccessibilityNodeInfo, actionText: AccessibilityNodeInfo) {
        FloatingOverlayService.hideTargetMarker()
        val btnText = actionText.text?.toString() ?: ""

        if (hasSentGreetingForCurrentTarget) {
            updateStatus("Balik ke list…")
            performGlobalAction(GLOBAL_ACTION_BACK)
            hasSentGreetingForCurrentTarget = false

            val cooldownSec = getRandomDelay()
            startCooldownCountdown(cooldownSec)
            return
        }

        // Nama asli di halaman profil (lebih akurat daripada nama di list)
        val profileName = findNodeById(root, "com.michatapp.im:id/nameMain")?.text?.toString()?.trim()
        if (!profileName.isNullOrEmpty()) {
            // Cek riwayat: nama yang sudah pernah disapa tidak dikirimi lagi
            if (HistoryManager.isAlreadySent(applicationContext, profileName)) {
                sentUserSet.add(key(profileName))
                updateStatus("Udah pernah digarap: $profileName, skip")
                performGlobalAction(GLOBAL_ACTION_BACK)
                return
            }
            currentTargetName = profileName
            sentUserSet.add(key(profileName))
        }

        if (!btnText.contains("Sapa Dia", ignoreCase = true)) {
            if (onlySapaDia) {
                updateStatus("Udah temenan/pernah chat, skip")
            }
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }

        // Verifikasi gender dari ikon ♀/♂ di profil sebelum menyapa
        val gender = resolveProfileGender(root, profileName ?: currentTargetName ?: "") ?: return
        currentTargetGender = genderLabel(gender)
        val who = profileName ?: currentTargetName ?: "Pengguna"
        if (targetGender == TargetGender.FEMALE && gender == GenderAnalyzer.Gender.MALE) {
            updateStatus("Skip cowok (ikon biru): $who")
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        if (targetGender == TargetGender.MALE && gender == GenderAnalyzer.Gender.FEMALE) {
            updateStatus("Skip cewek (ikon pink): $who")
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        // Gender ga kebaca padahal incaran spesifik → jangan ambil risiko, skip
        if (targetGender != TargetGender.ALL && gender == GenderAnalyzer.Gender.UNKNOWN) {
            updateStatus("Gender ga kebaca, skip: $who")
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }

        updateStatus("Sapa Dia: $who ($currentTargetGender)")
        clickNode(actionText.parent ?: actionText)
    }

    // State verifikasi gender per profil
    private var profileGenderKey: String? = null
    private var profileIconGender: GenderAnalyzer.Gender? = null
    private var profileShotAttempts = 0

    /**
     * Mengembalikan gender profil yang sedang dibuka.
     * null = masih menunggu screenshot (panggil lagi di loop berikutnya).
     */
    private fun resolveProfileGender(root: AccessibilityNodeInfo, name: String): GenderAnalyzer.Gender? {
        if (profileGenderKey != name) {
            profileGenderKey = name
            profileIconGender = null
            profileShotAttempts = 0
        }

        var gender = GenderAnalyzer.Gender.UNKNOWN

        if (enableAnalyzeByIcon && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val iconNode = findNodeById(root, "com.michatapp.im:id/img_gender")
            if (iconNode != null && iconNode.isVisibleToUser) {
                if (profileIconGender == null) {
                    if (profileShotAttempts < MAX_ICON_SHOT_ATTEMPTS) {
                        val rect = Rect()
                        iconNode.getBoundsInScreen(rect)
                        captureIconGender(rect, name)
                        return null
                    }
                    profileIconGender = GenderAnalyzer.Gender.UNKNOWN
                }
                gender = profileIconGender ?: GenderAnalyzer.Gender.UNKNOWN
            }
        }

        if (gender == GenderAnalyzer.Gender.UNKNOWN && enableAnalyzeByName) {
            val bio = findNodeById(root, "com.michatapp.im:id/signature_text")?.text?.toString()
            gender = GenderAnalyzer.analyzeGenderFromNameAndBio(name, bio)
        }
        return gender
    }

    private fun captureIconGender(iconRect: Rect, forKey: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        profileShotAttempts++
        isWaitingCooldown = true
        updateStatus("🔍 Ngecek ikon gender…")
        // Widget cuma disembunyikan kalau nutupin ikon (biar ga kedip-kedip)
        val hidden = FloatingOverlayService.hideIfCovering(iconRect)
        if (hidden) handler.postDelayed({ doCaptureIconGender(iconRect, forKey) }, 160)
        else doCaptureIconGender(iconRect, forKey)
    }

    private fun doCaptureIconGender(iconRect: Rect, forKey: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                applicationContext.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshotResult: AccessibilityService.ScreenshotResult) {
                        try {
                            val hardwareBuffer = screenshotResult.hardwareBuffer
                            val bmp = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshotResult.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                            hardwareBuffer.close()
                            if (bmp != null) {
                                val g = GenderAnalyzer.analyzeGenderFromIconColor(bmp, iconRect)
                                bmp.recycle()
                                Log.d(TAG, "Icon gender for '$forKey' = $g (attempt $profileShotAttempts)")
                                if (profileGenderKey == forKey &&
                                    (g != GenderAnalyzer.Gender.UNKNOWN || profileShotAttempts >= MAX_ICON_SHOT_ATTEMPTS)) {
                                    profileIconGender = g
                                }
                            }
                        } catch (e: Throwable) {
                            Log.e(TAG, "Screenshot process error: ${e.message}")
                        }
                        FloatingOverlayService.setHiddenForCapture(false)
                        isWaitingCooldown = false
                    }

                    override fun onFailure(errorCode: Int) {
                        // Biasanya karena rate-limit screenshot; coba lagi sebentar lagi
                        Log.w(TAG, "Screenshot onFailure: $errorCode")
                        FloatingOverlayService.setHiddenForCapture(false)
                        handler.postDelayed({ isWaitingCooldown = false }, 400)
                    }
                }
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Screenshot request error: ${e.message}")
            FloatingOverlayService.setHiddenForCapture(false)
            handler.postDelayed({ isWaitingCooldown = false }, 400)
        }
    }

    private fun genderLabel(g: GenderAnalyzer.Gender): String = when (g) {
        GenderAnalyzer.Gender.FEMALE -> "Perempuan"
        GenderAnalyzer.Gender.MALE -> "Laki-laki"
        else -> "Unknown"
    }

    private fun key(name: String): String = HistoryManager.normalize(name)

    /**
     * Memproses daftar pengguna sekitar dengan toggle analisis nama & icon
     */
    private fun handleNearbyListScreen(root: AccessibilityNodeInfo, listNode: AccessibilityNodeInfo) {
        val userItems = root.findAccessibilityNodeInfosByViewId("com.michatapp.im:id/nb_item")

        // Area list sebenarnya (di bawah toolbar, di atas navbar) - dipakai untuk cek item utuh & area swipe
        val listRect = Rect()
        listNode.getBoundsInScreen(listRect)

        var foundNextUser = false
        if (userItems != null && userItems.isNotEmpty()) {
            for (item in userItems) {
                // Pastikan item utuh di dalam area list. Item yang terpotong akan terlihat utuh
                // setelah scroll berikutnya karena scroll dibuat overlap (lihat scrollDown).
                val itemRect = Rect()
                item.getBoundsInScreen(itemRect)
                if (itemRect.top < listRect.top || itemRect.bottom > listRect.bottom || itemRect.height() < 60) {
                    continue
                }

                // 1. FILTER TEMAN
                if (skipFriends) {
                    val isFriendNode = findChildById(item, "com.michatapp.im:id/is_friends")
                    if (isFriendNode != null && isFriendNode.text?.toString()?.contains("Teman", ignoreCase = true) == true) {
                        continue
                    }
                }

                val nameNode = findChildById(item, "com.michatapp.im:id/nick_name")
                val nickname = nameNode?.text?.toString()?.trim()
                // Nama belum ter-render: jangan dicatat sebagai "Unknown" (bisa membuat kontak lain ikut ter-skip)
                if (nickname.isNullOrEmpty()) {
                    continue
                }

                val nameKey = key(nickname)
                if (sentUserSet.contains(nameKey)) {
                    continue
                }

                // Kontak yang sudah ada di riwayat tidak pernah disapa ulang
                if (HistoryManager.isAlreadySent(applicationContext, nickname)) {
                    sentUserSet.add(nameKey)
                    continue
                }

                // List MiChat tidak menampilkan ikon gender. Jika analisis ikon aktif, keputusan gender
                // dibuat di halaman profil (ikon ♀ pink / ♂ biru). Pra-filter nama hanya dipakai jika ikon nonaktif.
                var detectedGender = GenderAnalyzer.Gender.UNKNOWN
                val iconCheckOnProfile = enableAnalyzeByIcon && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                if (enableAnalyzeByName && !iconCheckOnProfile && targetGender != TargetGender.ALL) {
                    val bio = findChildById(item, "com.michatapp.im:id/signature")?.text?.toString()
                    detectedGender = GenderAnalyzer.analyzeGenderFromNameAndBio(nickname, bio)

                    if (targetGender == TargetGender.FEMALE && detectedGender == GenderAnalyzer.Gender.MALE) {
                        sentUserSet.add(nameKey)
                        updateStatus("Skip cowok: $nickname")
                        continue
                    }
                    if (targetGender == TargetGender.MALE && detectedGender == GenderAnalyzer.Gender.FEMALE) {
                        sentUserSet.add(nameKey)
                        updateStatus("Skip cewek: $nickname")
                        continue
                    }
                }

                // Kandidat lolos -> buka profil untuk verifikasi akhir
                sentUserSet.add(nameKey)
                currentTargetName = nickname
                currentTargetGender = genderLabel(detectedGender)
                hasSentGreetingForCurrentTarget = false
                updateStatus("🎯 Ngincer: $nickname")
                foundNextUser = true

                // Tampilkan Marker Border Seleksi visual tepat di atas profil yang dipilih
                FloatingOverlayService.showTargetMarker(itemRect, nickname, currentTargetGender)

                // Berikan jeda 350ms agar marker terlihat jelas sebelum profil dibuka
                isWaitingCooldown = true
                handler.postDelayed({
                    isWaitingCooldown = false
                    if (isRunning) {
                        clickNode(item)
                    }
                }, 350)
                break
            }
        }

        if (foundNextUser) {
            noScrollProgressCount = 0
            lastListSignature = null
            return
        }

        // Deteksi akhir daftar: jika isi list tidak berubah setelah beberapa kali scroll, berarti sudah mentok bawah
        val signature = userItems?.joinToString("|") { item ->
            val r = Rect()
            item.getBoundsInScreen(r)
            val name = findChildById(item, "com.michatapp.im:id/nick_name")?.text?.toString() ?: ""
            "$name@${r.top}"
        } ?: ""
        if (signature == lastListSignature) {
            noScrollProgressCount++
        } else {
            noScrollProgressCount = 0
        }
        lastListSignature = signature

        if (noScrollProgressCount >= MAX_NO_PROGRESS_SCROLLS) {
            updateStatus("List udah mentok bawah, $sentCount kegarap 🎉")
            stopBot()
            return
        }

        updateStatus("Scroll nyari incaran baru…")
        scrollDown(listRect)
    }

    private fun startCooldownCountdown(secondsRemaining: Int) {
        isWaitingCooldown = true
        var current = secondsRemaining

        val countdownRunnable = object : Runnable {
            override fun run() {
                if (!isRunning) {
                    isWaitingCooldown = false
                    return
                }

                if (current > 0) {
                    updateStatus("Napas dulu ${current}s…")
                    current--
                    handler.postDelayed(this, 1000)
                } else {
                    isWaitingCooldown = false
                    updateStatus("Nyari incaran berikutnya…")
                }
            }
        }
        handler.post(countdownRunnable)
    }

    /**
     * Scroll terkontrol tanpa fling (momentum), sejauh ~50% tinggi list.
     *
     * Karena jarak scroll < tinggi list, layar sebelum & sesudah scroll selalu overlap.
     * Item yang terpotong di bawah pada layar sebelumnya pasti tampil utuh setelah scroll,
     * jadi tidak ada kontak yang terlewat. Swipe cepat lama (350ms) memicu fling sehingga
     * list meloncat jauh dan beberapa kontak tidak pernah terlihat utuh.
     */
    private fun scrollDown(listRect: Rect) {
        FloatingOverlayService.hideTargetMarker()
        isWaitingCooldown = true
        updateStatus("📜 Scroll nyari incaran…")

        val listHeight = listRect.height().toFloat()
        val startY = listRect.top + listHeight * 0.75f
        val endY = listRect.top + listHeight * 0.25f
        val centerX = pickSwipeX(listRect, endY, startY)

        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }

        val gesture = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Geser pelan, lalu tahan jari diam sebentar sebelum diangkat -> velocity 0 -> tidak ada fling
            val drag = GestureDescription.StrokeDescription(path, 0, 900, true)
            val holdPath = Path().apply { moveTo(centerX, endY) }
            val hold = drag.continueStroke(holdPath, 0, 400, false)
            pendingHoldStroke = hold
            GestureDescription.Builder().addStroke(drag).build()
        } else {
            pendingHoldStroke = null
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 1500))
                .build()
        }

        dispatchScrollGesture(gesture)
    }

    /**
     * Pilih posisi X untuk swipe yang tidak tertutup widget melayang.
     * Kalau jalur swipe menabrak widget, sentuhan masuk ke widget dan list tidak ter-scroll.
     */
    private fun pickSwipeX(listRect: Rect, top: Float, bottom: Float): Float {
        val w = listRect.width().toFloat()
        val candidates = listOf(0.5f, 0.85f, 0.15f, 0.7f, 0.3f, 0.95f, 0.05f).map { listRect.left + w * it }
        val widget = FloatingOverlayService.widgetBoundsOnScreen() ?: return candidates[0]
        val margin = 24
        return candidates.firstOrNull { x ->
            val hitsX = x >= widget.left - margin && x <= widget.right + margin
            val hitsY = bottom >= widget.top - margin && top <= widget.bottom + margin
            !(hitsX && hitsY)
        } ?: candidates[0]
    }

    private var pendingHoldStroke: GestureDescription.StrokeDescription? = null

    private fun dispatchScrollGesture(gesture: GestureDescription) {
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                val hold = pendingHoldStroke
                pendingHoldStroke = null
                if (hold != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    // Lanjutkan stroke: jari diam di posisi akhir lalu diangkat
                    dispatchScrollGesture(GestureDescription.Builder().addStroke(hold).build())
                    return
                }
                // Beri waktu list settle & item baru ter-render (juga untuk load-more di bawah)
                handler.postDelayed({
                    isWaitingCooldown = false
                }, 700)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                pendingHoldStroke = null
                isWaitingCooldown = false
            }
        }, null)
        if (!dispatched) {
            pendingHoldStroke = null
            isWaitingCooldown = false
        }
    }

    private fun clickNode(node: AccessibilityNodeInfo) {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) {
                current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                return
            }
            current = current.parent
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val path = Path().apply {
            moveTo(rect.centerX().toFloat(), rect.centerY().toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        dispatchGesture(gesture, null, null)
    }

    // =====================================================================================
    // AUTO REPLY
    // =====================================================================================

    private enum class ReplyStage { IDLE, OPENED, SENT }
    private var replyStage = ReplyStage.IDLE
    private var replyChatName = ""
    private var replyOpenedAt = 0L
    private var lastIdleStatusAt = 0L
    /** Pesan terakhir yang sudah dibales per chat, supaya tidak dibales dobel */
    private val repliedMessages = mutableMapOf<String, String>()

    private fun evaluateAutoReply(root: AccessibilityNodeInfo, now: Long) {
        if (root.packageName?.toString() != MICHAT_PACKAGE) return

        // A. Daftar chat (tab Chat): buka chat paling atas yang ada badge merah
        val chatList = findNodeById(root, "com.michatapp.im:id/recycler_view")
        val hasChatRows = findNodeById(root, "com.michatapp.im:id/message_area") != null
        if (chatList != null && hasChatRows) {
            replyStage = ReplyStage.IDLE
            val badges = root.findAccessibilityNodeInfosByViewId("com.michatapp.im:id/notification_red_dot")
                ?.filter { it.isVisibleToUser && !it.text.isNullOrBlank() }
                ?.sortedBy { n -> Rect().also { b -> n.getBoundsInScreen(b) }.top }
                .orEmpty()
            val target = badges.firstOrNull()
            if (target == null) {
                if (now - lastIdleStatusAt > 5000) {
                    lastIdleStatusAt = now
                    updateStatus("👀 Nungguin chat baru…")
                    // Chat baru muncul di atas, jadi pastikan list di posisi paling atas
                    chatList.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                }
                lastActionTime = now
                return
            }
            val row = clickableAncestor(target)
            replyChatName = row?.let { findChildById(it, "com.michatapp.im:id/title")?.text?.toString()?.trim() } ?: "Chat"
            lastActionTime = now
            replyOpenedAt = now
            replyStage = ReplyStage.OPENED
            updateStatus("📩 Buka chat: $replyChatName")
            clickNode(row ?: target)
            return
        }

        // B. Layar percakapan: ada kolom ketik pesan
        val input = findEditable(root)
        if (input != null) {
            if (replyStage == ReplyStage.SENT) {
                lastActionTime = now
                replyStage = ReplyStage.IDLE
                performGlobalAction(GLOBAL_ACTION_BACK)
                startCooldownCountdown(getRandomDelay())
            } else {
                handleChatScreen(root, input, now)
            }
            return
        }

        // C. Halaman utama tapi bukan tab Chat: pindah ke tab Chat
        findChatTab(root)?.let { tab ->
            lastActionTime = now
            updateStatus("Buka tab Chat…")
            clickNode(tab)
            return
        }

        // D. Layar lain (profil, Pengguna di Sekitar, dll): balik
        if (now - lastActionTime > 1500) {
            lastActionTime = now
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun handleChatScreen(root: AccessibilityNodeInfo, input: AccessibilityNodeInfo, now: Long) {
        // Beri waktu isi chat ke-render dulu
        if (replyStage == ReplyStage.OPENED && now - replyOpenedAt < 900) return

        val chatName = replyChatName.ifEmpty { "Chat" }
        val last = lastMessage(root, input)
        lastActionTime = now
        if (last == null) {
            updateStatus("Ga ada pesan teks/cuma pesan sistem di $chatName, skip")
            replyStage = ReplyStage.SENT
            return
        }
        val (text, incoming) = last
        if (!incoming) {
            updateStatus("Pesan terakhir dari kita, skip $chatName")
            replyStage = ReplyStage.SENT
            return
        }
        if (repliedMessages[chatName] == text) {
            updateStatus("Udah dibales: $chatName, skip")
            replyStage = ReplyStage.SENT
            return
        }
        val reply = AutoReplyStore.replyFor(applicationContext, text)?.replace("[nama]", chatName.trim())
        if (reply == null) {
            updateStatus("Ga ada aturan buat \"${text.take(20)}\", skip")
            repliedMessages[chatName] = text
            replyStage = ReplyStage.SENT
            return
        }

        updateStatus("✍️ Ngetik bales ke $chatName…")
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, reply)
        }
        input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        isWaitingCooldown = true
        handler.postDelayed({
            isWaitingCooldown = false
            if (!isRunning) return@postDelayed
            val r = rootInActiveWindow ?: return@postDelayed
            val send = findSendButton(r)
            if (send == null) {
                updateStatus("⚠️ Tombol kirim ga ketemu di chat $chatName")
                replyStage = ReplyStage.SENT
                return@postDelayed
            }
            clickNode(send)
            sentCount++
            repliedMessages[chatName] = text
            AutoReplyStore.addLog(applicationContext, chatName, text, reply)
            updateStatus("💬 Kebales: $chatName (#$sentCount)")
            replyStage = ReplyStage.SENT
            lastActionTime = System.currentTimeMillis()
        }, 450)
    }

    /** Kolom ketik pesan di layar chat MiChat */
    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        findNodeById(root, "com.michatapp.im:id/edit_message_area")?.takeIf { it.isVisibleToUser }?.let { return it }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.isEditable && n.isVisibleToUser && n.className?.toString()?.contains("EditText") == true) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    private val timeLike = Regex("^\\d{1,2}[:.]\\d{2}(\\s?[AaPp][Mm])?$")
    private val systemNotice = listOf("mohon untuk tidak", "berhati-hatilah", "saya lewat", "sebagai teman")

    /**
     * Pesan paling bawah di area chat (di atas kolom ketik).
     * Return (teks, masuk?). "Masuk" = bubble di sisi kiri layar.
     */
    private fun lastMessage(root: AccessibilityNodeInfo, input: AccessibilityNodeInfo): Pair<String, Boolean>? {
        // Cara utama: node pesan asli MiChat
        val msgNodes = root.findAccessibilityNodeInfosByViewId("com.michatapp.im:id/message")
            ?.filter { it.isVisibleToUser }
            .orEmpty()
        // Pesan "baru di-acc" kadang tampil sebagai pemberitahuan sistem, bukan bubble
        root.findAccessibilityNodeInfosByViewId("com.michatapp.im:id/sys_notify_textview")
            ?.filter { it.isVisibleToUser && AutoReplyStore.isAcceptNotice(it.text?.toString().orEmpty()) }
            ?.maxByOrNull { n -> Rect().also { n.getBoundsInScreen(it) }.bottom }
            ?.let { acc ->
                val accBottom = Rect().also { acc.getBoundsInScreen(it) }.bottom
                val newerMsg = msgNodesBelow(root, accBottom)
                if (!newerMsg) return acc.text.toString().trim() to true
            }
        if (msgNodes.isNotEmpty()) {
            val last = msgNodes.maxByOrNull { n -> Rect().also { n.getBoundsInScreen(it) }.bottom }!!
            val text = last.text?.toString()?.trim().orEmpty()
            // Pesan terakhir bukan teks (foto/stiker/lokasi) → jangan bales pesan lama
            if (text.isEmpty()) return null
            // "Saya lewat Pengguna di Sekitar terima kamu sebagai teman…" = orang baru nerima kita → pemicu "Baru di-acc"
            if (AutoReplyStore.isAcceptNotice(text)) return text to true
            // Pesan sistem lain (mis. "Mohon untuk tidak mengungkapkan…") bukan pesan orang
            if (systemNotice.any { text.lowercase().contains(it) }) return null
            val rowId = generateSequence(last.parent) { it.parent }.take(3)
                .mapNotNull { it.viewIdResourceName }.firstOrNull { it.contains("row_") } ?: ""
            val incoming = when {
                rowId.contains("row_rec") -> true
                rowId.contains("row_send") || rowId.contains("row_sent") -> false
                else -> Rect().also { last.getBoundsInScreen(it) }.centerX() < resources.displayMetrics.widthPixels / 2
            }
            return text to incoming
        }
        // Cadangan: tebak dari posisi TextView
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val inputRect = Rect().also { input.getBoundsInScreen(it) }
        val topLimit = (screenH * 0.10).toInt()
        var best: AccessibilityNodeInfo? = null
        var bestRect: Rect? = null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
            if (n.className?.toString()?.endsWith("TextView") != true || n.isEditable) continue
            val text = n.text?.toString()?.trim().orEmpty()
            if (text.isEmpty() || !n.isVisibleToUser) continue
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (r.top < topLimit || r.bottom > inputRect.top) continue
            val lower = text.lowercase()
            if (timeLike.matches(text) || systemNotice.any { lower.contains(it) }) continue
            if (lower == "hari ini" || lower == "kemarin") continue
            if (bestRect == null || r.bottom > bestRect.bottom) { best = n; bestRect = r }
        }
        val node = best ?: return null
        val incoming = bestRect!!.centerX() < screenW / 2
        return node.text.toString().trim() to incoming
    }

    /** Ada bubble pesan di bawah posisi [y]? (berarti pesan "di-acc" bukan yang terakhir) */
    private fun msgNodesBelow(root: AccessibilityNodeInfo, y: Int): Boolean =
        root.findAccessibilityNodeInfosByViewId("com.michatapp.im:id/message").orEmpty()
            .any { it.isVisibleToUser && Rect().also { r -> it.getBoundsInScreen(r) }.top > y }

    /** Tombol kirim yang muncul setelah kolom pesan terisi */
    private fun findSendButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        listOf("send_button", "send", "btn_send", "send_btn").forEach { id ->
            findNodeById(root, "com.michatapp.im:id/$id")?.takeIf { it.isVisibleToUser }?.let { return it }
        }
        // Cuma cari di baris kolom ketik, supaya bubble chat yang berisi kata "kirim" tidak ikut terpencet
        val inputTop = findEditable(root)?.let { e -> Rect().also { e.getBoundsInScreen(it) }.top }
            ?: (resources.displayMetrics.heightPixels * 0.75).toInt()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
            if (!n.isVisibleToUser || n.isEditable) continue
            if (Rect().also { n.getBoundsInScreen(it) }.bottom < inputTop - 24) continue
            val label = ((n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: "")).lowercase()
            val id = n.viewIdResourceName ?: ""
            if (label.contains("kirim") || label.contains("send") || id.contains("send", ignoreCase = true)) {
                return clickableAncestor(n) ?: n
            }
        }
        return null
    }

    /** Tab "Chat" di bagian bawah halaman utama MiChat */
    private fun findChatTab(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (findNodeById(root, "com.michatapp.im:id/view_pager") == null) return null
        val screenH = resources.displayMetrics.heightPixels
        return root.findAccessibilityNodeInfosByText("Chat")?.firstOrNull { n ->
            val r = Rect().also { n.getBoundsInScreen(it) }
            n.text?.toString() == "Chat" && r.top > screenH * 0.8
        }
    }

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node
        while (cur != null) {
            if (cur.isClickable) return cur
            cur = cur.parent
        }
        return null
    }

    private fun findNodeById(root: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? {
        val list = root.findAccessibilityNodeInfosByViewId(id)
        return list?.firstOrNull()
    }

    private fun findChildById(parent: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? {
        val list = parent.findAccessibilityNodeInfosByViewId(id)
        return list?.firstOrNull()
    }

    private fun findNodeByText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        val list = root.findAccessibilityNodeInfosByText(text)
        return list?.firstOrNull()
    }

    private fun getRandomDelay(): Int {
        val random = Random()
        return if (maxDelaySec > minDelaySec) {
            minDelaySec + random.nextInt(maxDelaySec - minDelaySec + 1)
        } else {
            minDelaySec
        }
    }

    private fun parseSpintax(text: String): String {
        var result = text
        val regex = Regex("\\{([^{}]+)\\}")
        val random = Random()
        while (regex.containsMatchIn(result)) {
            result = regex.replace(result) { match ->
                val choices = match.groupValues[1].split("|")
                choices[random.nextInt(choices.size)]
            }
        }
        return result
    }

    private fun updateStatus(status: String) {
        Log.d(TAG, status)
        statusListener?.invoke(status, sentCount)
    }
}
