package com.enakagami.lifelauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 見守りサービス。画面がついている間だけ2秒ごとに「今どのアプリが前面か」を調べ、
 * ・リマインダー対象アプリの使用時間を数える／時間切れならホームに戻して延長を聞く
 * ・使えない時間帯ならアプリを閉じてホームに戻す
 * ・画面を消したらホームに戻す（次に画面をつけたとき寿命画面から始まる）
 * ・集中タイム中は、電話と選んだアプリ以外を閉じてホームに戻す
 */
class GuardService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var fg: String? = null
    private var lastQuery = 0L
    private var lastTick = 0L
    private var lastBounce = 0L
    private var anchor: View? = null
    private var bar: FrameLayout? = null
    private var barFill: View? = null
    private val warned = mutableSetOf<String>()
    private var warnedDay = ""
    private val launchable = mutableMapOf<String, Boolean>()

    private val tick = object : Runnable {
        override fun run() {
            runCatching { check() }
            handler.postDelayed(this, 2000)
        }
    }

    /** 前回の確認のとき、画面がついていてロックも解除されていたか（false→true がロック解除） */
    private var wasActive = true

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                hideBar()
                Guard.saveScreen()
                if (Guard.homeOnScreenOff && !inCall() && fg != packageName) {
                    openLauncher(null, null)
                }
            } else {
                // 画面がついた・ロックが解除された → 2秒待たずにすぐ確認する
                handler.post { runCatching { check() } }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Guard.init(this)
        Billing.init(this)
        wm = getSystemService(WindowManager::class.java)
        startAsForeground()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        lastQuery = System.currentTimeMillis() - 60_000
        lastTick = System.currentTimeMillis()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        hideBar()
        anchor?.let { runCatching { wm.removeView(it) } }
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("guard", getString(R.string.notif_channel), NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "guard")
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(R.string.notif_title))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun check() {
        val now = System.currentTimeMillis()
        val dt = (now - lastTick).coerceIn(0, 5000)
        lastTick = now
        // 集中が時間どおりに終わったら、画面が消えていても通知を元に戻す
        FocusQuiet.sync(this)
        // 歩数センサーは画面が消えていても聞き続ける（許可が出たらここで聞き始める）
        Steps.ensureListening(this)
        // 習慣の時刻を過ぎてもチェックが無ければお知らせ（画面が消えていても調べる）
        HabitRemind.check(this)
        // おやすみ時間に使えるアプリは、おやすみ時間が終わったら全部外す
        Guard.purgeNightApps(now)
        val screenOn = getSystemService(PowerManager::class.java).isInteractive
        // ロック解除のときに決めた「何分使うか」が過ぎたらお知らせ（画面を消したらやめる）
        UseTimer.check(this, screenOn)
        if (!screenOn) { wasActive = false; return }
        // ロック解除の画面（パスワード入力中）は何もしない
        if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) { wasActive = false; return }
        Guard.addScreenTime(dt)
        // Play 版で定期購入が無いときは、使いすぎ防止・使えない時間・質問などは止める
        if (Billing.locked) { hideBar(); wasActive = true; return }
        if (!wasActive) {
            wasActive = true
            // ロックを解除した瞬間：「今何してる？」を出す
            if (Guard.onUnlock()) { hideBar(); openLauncher(null, "ask"); return }
        }
        val usage = Guard.hasUsageAccess(this)
        if (usage) updateForeground(now)
        // 質問に答える・今日の目標を決める・終わった後のメモを閉じるまでは、電話以外のアプリを開いてもホーム画面に戻す
        if (Guard.askPending || Guard.needGoal() || Guard.needMorningTasks() || Guard.memoDue() != null) {
            hideBar()
            val away = if (usage) fg != null && fg != packageName && isBlockable(fg!!) else !Guard.launcherResumed
            if (away && !inCall()) openLauncher(null, "ask")
            return
        }
        // 集中タイム：電話・設定・選んだアプリ以外はホームに戻す（ホームには集中の画面が出ている）
        if (Guard.focusActive()) {
            if (!usage) {
                // 簡易モードでは前面のアプリが分からないので、集中の画面から開いたアプリと電話だけ許す
                if (!Guard.launcherResumed && Guard.focusOpened == null && !inCall() && now > Guard.allowUntil) {
                    hideBar(); openLauncher(null, "lock"); return
                }
            } else {
                val p = fg
                if (p != null && p != packageName && isBlockable(p) && !Guard.focusAllows(p)) {
                    hideBar(); openLauncher(p, "lock"); return
                }
            }
        }
        if (!usage) { simpleCheck(dt); return }
        val pkg = fg
        if (pkg == null || pkg == packageName) { hideBar(); return }

        // 使えない時間帯
        // 使えるアプリでも、夜の画面のボタンから開いて5分たったら戻す（バーは残りの5分）
        if (Guard.activeLock() != null && isBlockable(pkg)) {
            val left = Guard.nightUseUntil - now
            if (!Guard.nightAllows(pkg) || left <= 0) { hideBar(); openLauncher(pkg, "lock"); return }
            if (!Guard.isLimited(pkg) && !Guard.appBlockedNow(pkg)) {
                if (Guard.floatingBar) showBar(left.toFloat() / Guard.NIGHT_USE_MS) else hideBar()
                return
            }
        }
        // アプリごとの使えない時間（例：朝はゲームを開けない）
        if (Guard.appBlockedNow(pkg) && isBlockable(pkg)) {
            hideBar(); openLauncher(pkg, "block"); return
        }
        if (!Guard.isLimited(pkg)) { hideBar(); return }

        // リマインダー対象アプリ
        if (!Guard.sessionActive(pkg)) {
            hideBar(); openLauncher(pkg, "session"); return
        }
        // 自前でも数える（Guard.usedMs は自前とスマホ本体の記録の大きいほうを使う）
        Guard.addUsage(pkg, dt)
        val remain = Guard.remainingMs(pkg)
        if (remain < 30_000) { hideBar(); openLauncher(pkg, "session"); return }
        warnIfNeeded(pkg, remain)
        if (Guard.floatingBar) showBar(Guard.sessionFraction(pkg)) else hideBar()
    }

    /**
     * 簡易モード：使用状況データの許可がないとき。
     * 「このアプリから開いて、まだホームに戻ってきていない間」をそのアプリの使用時間とみなす。
     */
    private fun simpleCheck(dt: Long) {
        val now = System.currentTimeMillis()
        if (Guard.launcherResumed) { hideBar(); return }
        // 使えない時間帯：電話中・電話を許した直後・おやすみの画面から開いたアプリ（使えるアプリ・カメラ）以外は、何を開いてもホームに戻す
        if (Guard.activeLock() != null) {
            hideBar()
            // 使えるアプリは開いてから5分まで（カメラは時間なし）
            val opened = Guard.focusOpened
            val openedOk = opened != null && (!Guard.nightAllows(opened) || now <= Guard.nightUseUntil)
            if (!inCall() && now > Guard.allowUntil && !openedOk) openLauncher(null, "lock")
            return
        }
        val pkg = Guard.currentPkg ?: run { hideBar(); return }
        if (Guard.appBlockedNow(pkg)) {
            hideBar(); Guard.currentPkg = null; openLauncher(pkg, "block"); return
        }
        if (!Guard.sessionActive(pkg) || Guard.remainingMs(pkg) < 30_000) {
            hideBar(); Guard.currentPkg = null; openLauncher(pkg, "session"); return
        }
        Guard.addUsage(pkg, dt)
        warnIfNeeded(pkg, Guard.remainingMs(pkg))
        if (Guard.floatingBar) showBar(Guard.sessionFraction(pkg)) else hideBar()
    }

    /** 前面のアプリを、使用状況の記録（イベント）から調べる */
    private fun updateForeground(now: Long) {
        val usm = getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(lastQuery, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) fg = e.packageName
        }
        lastQuery = now
    }

    /** 電話・設定・このアプリ以外の「ホームから開けるアプリ」は、使えない時間帯に閉じる */
    private fun isBlockable(pkg: String): Boolean = launchable.getOrPut(pkg) {
        val dialer = runCatching { getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()
        // カメラはいつでも開ける（2026-12-14 ユーザーの依頼）
        pkg != dialer && pkg != "com.android.settings" && pkg != packageName && pkg !in cameraPackages(this) &&
            packageManager.getLaunchIntentForPackage(pkg) != null
    }

    private fun inCall(): Boolean {
        val mode = getSystemService(AudioManager::class.java).mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
    }

    private fun openLauncher(pkg: String?, reason: String?) {
        val now = System.currentTimeMillis()
        if (reason != null && now - lastBounce < 3000) return
        if (reason != null) lastBounce = now
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("guard_pkg", pkg)
            .putExtra("guard_reason", reason)
            // 古い合図の再生を見分けるため（MainActivity.handleGuardIntent）
            .putExtra("guard_at", now)
        fg = packageName
        // 目印は、ホームを呼び出す間だけ置く（常に置くと「他のアプリの上に重ねて表示」の通知が出続けるため）
        handler.removeCallbacks(dropAnchor)
        if (anchor == null && ensureAnchor()) {
            // 目印が画面に出てから呼び出す
            handler.postDelayed({ runCatching { startActivity(i) } }, 300)
        } else {
            runCatching { startActivity(i) }
        }
        handler.postDelayed(dropAnchor, 5000)
    }

    private val dropAnchor = Runnable {
        anchor?.let { runCatching { wm.removeView(it) } }
        anchor = null
    }

    private fun label(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    // ---- 残り5分・1分のお知らせ ----
    private fun warnIfNeeded(pkg: String, remain: Long) {
        val today = java.time.LocalDate.now().toString()
        if (warnedDay != today) { warnedDay = today; warned.clear() }
        val minute = when {
            remain <= 60_000 -> 1
            remain <= 5 * 60_000 -> 5
            else -> return
        }
        if (warned.add("$pkg-$minute")) {
            if (minute == 1) warned.add("$pkg-5")
            showPill(getString(R.string.pill_remain, label(pkg), minute))
        }
    }

    private fun overlayParams(w: Int, h: Int, gravity: Int, y: Int = 0, name: String = "LifeLauncherOverlay") = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { this.gravity = gravity; this.y = y; title = name }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun accent(): Int = getSharedPreferences("life", MODE_PRIVATE).getInt("accent", 0xFF1C2E5C.toInt())

    private fun showPill(text: String) {
        if (!Guard.hasOverlay(this)) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); return }
        val tv = TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xE6202024.toInt()) }
        }
        runCatching {
            wm.addView(tv, overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, dp(72), "LifeLauncherPill"))
            handler.postDelayed({ runCatching { wm.removeView(tv) } }, 5000)
        }
    }

    // ---- 画面最下部の細い進捗バー ----
    private fun showBar(fraction: Float) {
        if (!Guard.hasOverlay(this)) return
        if (bar == null) {
            val fill = View(this).apply { setBackgroundColor(accent()) }
            val frame = FrameLayout(this).apply {
                setBackgroundColor(0x33000000)
                addView(fill, FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            runCatching {
                wm.addView(frame, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM, name = "LifeLauncherBar"))
                bar = frame; barFill = fill
            }
        }
        val width = resources.displayMetrics.widthPixels
        barFill?.layoutParams = FrameLayout.LayoutParams((width * fraction).toInt(), FrameLayout.LayoutParams.MATCH_PARENT)
    }

    private fun hideBar() {
        bar?.let { runCatching { wm.removeView(it) } }
        bar = null; barFill = null
    }

    /**
     * 1ピクセルの透明な目印。新しいAndroid（15以降）では「画面に何か表示しているアプリ」しか
     * 裏からホーム画面を呼び出せないため。ホームを呼び出すときだけ置き、5秒後に片づける（openLauncher）。
     * 置いた（置けた）ら true
     */
    private fun ensureAnchor(): Boolean {
        if (anchor != null) return true
        if (!Guard.hasOverlay(this)) return false
        val v = View(this)
        return runCatching {
            wm.addView(v, overlayParams(1, 1, Gravity.TOP or Gravity.START, name = "LifeLauncherAnchor"))
            anchor = v
        }.isSuccess
    }
}
