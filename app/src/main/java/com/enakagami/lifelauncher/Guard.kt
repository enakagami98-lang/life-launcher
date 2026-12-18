package com.enakagami.lifelauncher

import android.app.AppOpsManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 使えない時間帯。start/end は 0:00 からの分。days は 1=月 … 7=日 */
data class LockRange(val enabled: Boolean, val start: Int, val end: Int, val days: Set<Int>) {
    fun activeAt(dt: LocalDateTime): Boolean {
        if (!enabled || start == end) return false
        val t = dt.hour * 60 + dt.minute
        val dow = dt.dayOfWeek.value
        val yesterday = (dow + 5) % 7 + 1
        return if (start < end) dow in days && t >= start && t < end
        // 夜22時〜朝6時のように日付をまたぐ場合、朝の部分は「前の日」の曜日で判定する
        else (t >= start && dow in days) || (t < end && yesterday in days)
    }

    /** dt を含む回の始まり（使えない時間でなければ null）。日付をまたぐ回の朝の部分は前の日の始まり */
    fun sessionStart(dt: LocalDateTime): LocalDateTime? {
        if (!activeAt(dt)) return null
        val t = dt.hour * 60 + dt.minute
        val day = if (start < end || t >= start) dt.toLocalDate() else dt.toLocalDate().minusDays(1)
        return day.atStartOfDay().plusMinutes(start.toLong())
    }

    /** now より後に始まる次の回の始まり */
    fun nextStart(now: LocalDateTime): LocalDateTime? {
        if (!enabled || start == end) return null
        for (o in 0L..8L) {
            val d = now.toLocalDate().plusDays(o)
            if (d.dayOfWeek.value !in days) continue
            val s = d.atStartOfDay().plusMinutes(start.toLong())
            if (s.isAfter(now)) return s
        }
        return null
    }

    /** 今の回（無ければ次の回）が終わる時刻 */
    fun endAfter(now: LocalDateTime): LocalDateTime? {
        if (!enabled || start == end) return null
        for (o in -1L..8L) {
            val d = now.toLocalDate().plusDays(o)
            if (d.dayOfWeek.value !in days) continue
            val e = (if (start < end) d else d.plusDays(1)).atStartOfDay().plusMinutes(end.toLong())
            if (e.isAfter(now)) return e
        }
        return null
    }
}

private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

fun minutesText(m: Int) = "%02d:%02d".format(m / 60, m % 60)

/** ロック解除時の質問への答え1件。time はミリ秒 */
data class UnlockLog(val time: Long, val doing: String, val purpose: String)

/**
 * アプリリマインダーと使えない時間帯の設定・記録。
 * ホーム画面と見守りサービスは同じプロセスで動くので、このオブジェクトを共有する。
 */
object Guard {
    private lateinit var prefs: SharedPreferences
    private var ready = false

    /** パッケージ名 → 1日に使ってよい分数 */
    val limits = mutableStateMapOf<String, Int>()
    /** パッケージ名 → そのアプリを使えない時間（0:00 からの分で 開始 to 終了。終了が開始より前なら日付をまたぐ） */
    val appBlocks = mutableStateMapOf<String, Pair<Int, Int>>()
    // 開く前の待ち時間。最初は30秒（退屈な30秒で「やっぱりやめよう」と思ってもらう）
    var waitSec by mutableIntStateOf(30)
    var floatingBar by mutableStateOf(true)
    var homeOnScreenOff by mutableStateOf(true)
    var morning by mutableStateOf(LockRange(false, 5 * 60, 7 * 60, (1..7).toSet()))
    var night by mutableStateOf(LockRange(false, 23 * 60, 6 * 60, (1..7).toSet()))

    // 今日の使用時間（ミリ秒）と、今回の利用の終了時刻
    private var usageDay = ""
    private val usage = mutableMapOf<String, Long>()
    private val sessionEnd = mutableMapOf<String, Long>()
    private val sessionLen = mutableMapOf<String, Long>()

    // スマホ全体の使用時間（日付 → ミリ秒）とロック解除の回数（日付 → 回）
    val screenMs = mutableStateMapOf<String, Long>()
    val unlocks = mutableStateMapOf<String, Int>()
    private var screenSavedAt = 0L

    // ロック解除時の質問
    var askEnabled by mutableStateOf(false)
        private set
    /** true の間は質問に答えるまでホーム画面（質問）に戻し続ける */
    var askPending by mutableStateOf(false)
        private set
    private var lastAnswerAt = 0L
    /** ロック解除のときに出すもの："write"＝今していることと開く理由を書く、"math"＝算数（2桁×2桁）を1問解く */
    var askMode by mutableStateOf("write")
        private set
    /** 集中タイム中は電話以外の通知を止める（おやすみモード。FocusQuiet.kt） */
    var focusQuiet by mutableStateOf(true)
        private set
    /** おやすみ時間中は電話以外の通知を止める（2026-12-19。FocusQuiet.kt） */
    var nightQuiet by mutableStateOf(true)
        private set
    val unlockLogs = mutableStateListOf<UnlockLog>()

    fun init(context: Context) {
        if (ready) return
        ready = true
        prefs = context.applicationContext.getSharedPreferences("guard", Context.MODE_PRIVATE)
        appContext = context.applicationContext
        JSONObject(prefs.getString("limits", "{}")!!).let { o -> o.keys().forEach { limits[it] = o.getInt(it) } }
        JSONObject(prefs.getString("pendingLimits", "{}")!!).let { o ->
            o.keys().forEach { k -> val a = o.getJSONArray(k); pendingLimits[k] = a.getInt(0) to a.getString(1) }
        }
        applyPendingLimits()
        JSONObject(prefs.getString("appBlocks", "{}")!!).let { o ->
            o.keys().forEach { k -> val a = o.getJSONArray(k); appBlocks[k] = a.getInt(0) to a.getInt(1) }
        }
        waitSec = prefs.getInt("waitSec", 30)
        floatingBar = prefs.getBoolean("floatingBar", true)
        homeOnScreenOff = prefs.getBoolean("homeOnScreenOff", true)
        // 朝の集中時間はなくした（夜のおやすみ時間だけ）。前に朝をオンにしていた人も止める
        prefs.getString("morning", null)?.let { morning = parseRange(it).copy(enabled = false) }
        prefs.getString("night", null)?.let { night = parseRange(it) }
        usageDay = prefs.getString("usageDay", "")!!
        JSONObject(prefs.getString("usage", "{}")!!).let { o -> o.keys().forEach { usage[it] = o.getLong(it) } }
        JSONObject(prefs.getString("sessions", "{}")!!).let { o ->
            o.keys().forEach { k -> val a = o.getJSONArray(k); sessionEnd[k] = a.getLong(0); sessionLen[k] = a.getLong(1) }
        }
        extraDay = prefs.getString("extraDay", "")!!
        extraPkg = prefs.getString("extraPkg", "")!!
        JSONObject(prefs.getString("screen", "{}")!!).let { o -> o.keys().forEach { screenMs[it] = o.getLong(it) } }
        JSONObject(prefs.getString("unlocks", "{}")!!).let { o -> o.keys().forEach { unlocks[it] = o.getInt(it) } }
        askEnabled = prefs.getBoolean("askEnabled", false)
        askPending = askEnabled && prefs.getBoolean("askPending", false)
        lastAnswerAt = prefs.getLong("lastAnswerAt", 0)
        // 単語帳はいったんなくした（2026-12-05）。単語帳にしていた人は、復活した算数（2桁×2桁）に。
        // 単語帳の問題（prefs "vocab"）と未来の自分へのメッセージ（"futureMsgs"）は消さずに残してある
        askMode = prefs.getString("askMode", "write")!!.let { if (it == "flip" || it == "type") "math" else it }
        useTimerOn = prefs.getBoolean("useTimerOn", false)
        useUntil = prefs.getLong("useUntil", 0)
        useMin = prefs.getInt("useMin", 0)
        morningTasksOn = prefs.getBoolean("morningTasks", true)
        taskStepDay = prefs.getString("taskStepDay", "")!!
        focusQuiet = prefs.getBoolean("focusQuiet", true)
        nightQuiet = prefs.getBoolean("nightQuiet", true)
        JSONArray(prefs.getString("nightApps", "[]")).let { a -> for (i in 0 until a.length()) nightApps.add(a.getString(i)) }
        nightAppsUntil = prefs.getLong("nightAppsUntil", 0)
        // 前の版で足したアプリには期限が無い → 今の（無ければ次の）おやすみ時間が終わるまでにする
        if (nightApps.isNotEmpty() && !prefs.contains("nightAppsUntil")) resetNightAppsUntil()
        purgeNightApps()
        nightDelayDay = prefs.getString("nightDelayDay", "")!!
        nightDelayMin = prefs.getInt("nightDelayMin", 0)
        nightDelayWeek = prefs.getString("nightDelayWeek", "")!!
        memos["night"] = prefs.getString("memo_night", "")!!
        memos["focus"] = prefs.getString("memo_focus", "")!!
        JSONArray(prefs.getString("unlockLogs", "[]")).let { a ->
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                unlockLogs.add(UnlockLog(o.getLong("t"), o.optString("doing"), o.optString("purpose")))
            }
        }
        goalOn = prefs.getBoolean("goalOn", true)
        JSONObject(prefs.getString("dailyGoals", "{}")!!).let { o -> o.keys().forEach { dailyGoals[it] = o.getString(it) } }
        JSONArray(prefs.getString("goalDone", "[]")).let { a -> for (i in 0 until a.length()) goalDone.add(a.getString(i)) }
        loadFocus()
    }

    // ---- 設定 ----
    /**
     * 1日の上限を決める。短くする・新しく決めるのはすぐ反映。
     * 長くするのは「明日から」の予約にする（2026-12-01 ユーザーの依頼：もっとやりたくなって簡単に延ばせないように）。
     * 戻り値 true＝すぐ反映した、false＝明日からの予約にした
     */
    fun setLimit(pkg: String, minutes: Int): Boolean {
        val cur = limits[pkg]
        if (cur == null || minutes <= cur) {
            limits[pkg] = minutes
            pendingLimits.remove(pkg)
            saveLimits(); return true
        }
        pendingLimits[pkg] = minutes to LocalDate.now().plusDays(1).toString()
        saveLimits(); return false
    }
    /** 使いすぎ防止から外す。延ばすのと同じで、明日からの予約 */
    fun removeLimit(pkg: String) {
        if (pkg !in limits) { pendingLimits.remove(pkg); saveLimits(); return }
        pendingLimits[pkg] = -1 to LocalDate.now().plusDays(1).toString()
        saveLimits()
    }
    /** 予約を取り消す（今の上限のまま） */
    fun cancelPendingLimit(pkg: String) { pendingLimits.remove(pkg); saveLimits() }
    /** 予約が入っていれば、明日からの分数（-1＝外す） */
    fun pendingLimit(pkg: String): Int? = pendingLimits[pkg]?.first

    /** 上限の予約：パッケージ名 → (新しい分数。-1＝外す, 反映する日) */
    val pendingLimits = mutableStateMapOf<String, Pair<Int, String>>()
    private var pendingCheckedDay = ""

    /** 反映する日になった予約を、上限に移す（日付が変わったときだけ調べる） */
    private fun applyPendingLimits() {
        val today = LocalDate.now().toString()
        if (pendingCheckedDay == today) return
        pendingCheckedDay = today
        val due = pendingLimits.filter { it.value.second <= today }
        if (due.isEmpty()) return
        due.forEach { (pkg, v) -> if (v.first < 0) limits.remove(pkg) else limits[pkg] = v.first; pendingLimits.remove(pkg) }
        saveLimits()
    }

    private fun saveLimits() {
        val o = JSONObject(); limits.forEach { (k, v) -> o.put(k, v) }
        val p = JSONObject(); pendingLimits.forEach { (k, v) -> p.put(k, JSONArray().put(v.first).put(v.second)) }
        prefs.edit().putString("limits", o.toString()).putString("pendingLimits", p.toString()).apply()
    }
    fun setAppBlock(pkg: String, start: Int, end: Int) { appBlocks[pkg] = start to end; saveAppBlocks() }
    fun removeAppBlock(pkg: String) { appBlocks.remove(pkg); saveAppBlocks() }
    private fun saveAppBlocks() {
        val o = JSONObject(); appBlocks.forEach { (k, v) -> o.put(k, JSONArray(listOf(v.first, v.second))) }
        prefs.edit().putString("appBlocks", o.toString()).apply()
    }
    /** そのアプリが今、使えない時間か（毎日同じ時間） */
    fun appBlockedNow(pkg: String, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val (start, end) = appBlocks[pkg] ?: return false
        return LockRange(true, start, end, (1..7).toSet()).activeAt(now)
    }
    /** 「5:00〜10:00」の形 */
    fun appBlockText(pkg: String): String? = appBlocks[pkg]?.let { (a, b) ->
        val x = HabitRemind.timeText(a); val y = HabitRemind.timeText(b)
        appContext?.getString(R.string.ab_range, x, y) ?: "$x–$y"
    }

    fun updateWaitSec(v: Int) { waitSec = v; prefs.edit().putInt("waitSec", v).apply() }
    fun updateFloatingBar(v: Boolean) { floatingBar = v; prefs.edit().putBoolean("floatingBar", v).apply() }
    fun updateHomeOnScreenOff(v: Boolean) { homeOnScreenOff = v; prefs.edit().putBoolean("homeOnScreenOff", v).apply() }
    fun updateMorning(r: LockRange) { morning = r; prefs.edit().putString("morning", rangeJson(r)).apply() }
    fun updateNight(r: LockRange) {
        night = r; prefs.edit().putString("night", rangeJson(r)).apply()
        if (nightApps.isNotEmpty()) resetNightAppsUntil()
    }

    private fun rangeJson(r: LockRange) = JSONObject().put("enabled", r.enabled).put("start", r.start)
        .put("end", r.end).put("days", JSONArray(r.days.sorted())).toString()

    private fun parseRange(s: String): LockRange {
        val o = JSONObject(s); val d = o.getJSONArray("days")
        return LockRange(o.getBoolean("enabled"), o.getInt("start"), o.getInt("end"), (0 until d.length()).map { d.getInt(it) }.toSet())
    }

    // ---- 使えない時間帯 ----
    /** 今が使えない時間なら (名前, 解除時刻) を返す */
    fun activeLock(now: LocalDateTime = LocalDateTime.now()): Pair<Int, String>? {
        val s = night.sessionStart(now) ?: return null
        // 今夜だけ遅らせた回は、遅らせた時刻まで使える
        if (nightDelayMin > 0 && nightDelayDay == s.toLocalDate().toString() && now.isBefore(s.plusMinutes(nightDelayMin.toLong()))) return null
        return R.string.lock_night to minutesText(night.end)
    }

    // ---- 今夜だけ遅らせる（2026-12-16） ----
    /*
     * 友だちと夜までゲームするなど、当日決まった楽しい予定のため。ユーザーと相談して決めたルール：
     * - おやすみ時間が始まる前に、その夜の始まりだけを最大2時間遅らせる（理由を書くか算数を1問）
     * - 週に1回まで（月曜に戻る）。元に戻すのはすぐできるが、回数は戻らない
     * - 次の日は元の時刻のまま（遅らせた日付で覚えているだけ）
     */
    const val NIGHT_DELAY_MAX = 120
    /** 遅らせた回の始まりの日付（yyyy-MM-dd）と、遅らせた分 */
    var nightDelayDay by mutableStateOf("")
        private set
    var nightDelayMin by mutableIntStateOf(0)
        private set
    /** 最後に遅らせた週（その週の月曜の日付） */
    private var nightDelayWeek = ""

    private fun weekKey(d: LocalDate) = d.with(DayOfWeek.MONDAY).toString()

    /** 遅らせる対象の回（24時間以内に始まる次の回）。始まってからは選べない */
    fun delayTarget(now: LocalDateTime = LocalDateTime.now()): LocalDateTime? =
        night.nextStart(now)?.takeIf { Duration.between(now, it).toMinutes() < 24 * 60 }

    fun delayUsedThisWeek(now: LocalDateTime = LocalDateTime.now()) = nightDelayWeek == weekKey(now.toLocalDate())

    /** 遅らせた後の始まり（遅らせていなければ null） */
    fun delayedStart(): LocalDateTime? {
        if (nightDelayMin <= 0 || nightDelayDay.isEmpty()) return null
        return runCatching { LocalDate.parse(nightDelayDay) }.getOrNull()
            ?.atStartOfDay()?.plusMinutes((night.start + nightDelayMin).toLong())
    }

    fun delayTonight(min: Int, now: LocalDateTime = LocalDateTime.now()) {
        val target = delayTarget(now) ?: return
        if (delayUsedThisWeek(now)) return
        nightDelayDay = target.toLocalDate().toString()
        nightDelayMin = min.coerceIn(1, NIGHT_DELAY_MAX)
        nightDelayWeek = weekKey(now.toLocalDate())
        prefs.edit().putString("nightDelayDay", nightDelayDay).putInt("nightDelayMin", nightDelayMin)
            .putString("nightDelayWeek", nightDelayWeek).apply()
    }

    fun cancelDelay() {
        nightDelayMin = 0
        prefs.edit().putInt("nightDelayMin", 0).apply()
    }

    // ---- おやすみ時間でも使えるアプリ（2026-12-14） ----
    /**
     * 急な飲み会などで、夜も割り勘・乗換・地図だけは使いたいときのためのリスト（パッケージ名）。
     * ユーザーと相談して決めたルール：
     * - 足すとすぐ使える。ただし、おやすみ時間の最中に足すときは、理由を書くか算数を1問解いてから（NightApps.kt）
     * - ゲーム（アプリの種類が「ゲーム」）は足せない。外すのはいつでもすぐ
     * 電話とカメラはこのリストに関係なく、いつでも使える（GuardService.isBlockable）
     */
    val nightApps = mutableStateListOf<String>()

    fun setNightApp(pkg: String, on: Boolean) {
        nightApps.remove(pkg)
        if (on) nightApps.add(pkg)
        prefs.edit().putString("nightApps", JSONArray(nightApps.toList()).toString()).apply()
        if (on) resetNightAppsUntil()
    }

    fun nightAllows(pkg: String) = pkg in nightApps

    /*
     * 足したアプリは、おやすみ時間が終わると全部外れる（2026-12-16、ユーザーの指示）。
     * 昼に足したら今夜まで、夜中に足したらその夜まで。毎晩「本当に要る？」から始めるため
     */
    private var nightAppsUntil = 0L

    private fun resetNightAppsUntil() {
        nightAppsUntil = night.endAfter(LocalDateTime.now())?.millis() ?: 0L
        prefs.edit().putLong("nightAppsUntil", nightAppsUntil).apply()
    }

    /** 期限を過ぎていたら全部外す（見守りサービスが2秒ごとに呼ぶ） */
    fun purgeNightApps(now: Long = System.currentTimeMillis()) {
        if (nightApps.isEmpty() || nightAppsUntil <= 0 || now < nightAppsUntil) return
        nightApps.clear()
        prefs.edit().putString("nightApps", "[]").remove("nightAppsUntil").apply()
        nightAppsUntil = 0
    }

    /*
     * おやすみ時間に使えるアプリは、開いてから5分でおやすみの画面に戻す（2026-12-16、ユーザーの指示）。
     * 夜の画面のボタンから開くたびに5分。ほかの所（履歴など）から開いても、5分を過ぎていれば戻す
     */
    const val NIGHT_USE_MS = 5 * 60_000L
    var nightUseUntil = 0L

    fun openNightApp(pkg: String) {
        focusOpened = pkg
        nightUseUntil = System.currentTimeMillis() + NIGHT_USE_MS
    }

    // ---- 使用時間 ----
    fun isLimited(pkg: String): Boolean { applyPendingLimits(); return limits.containsKey(pkg) }

    private fun rollDay() {
        applyPendingLimits()
        val today = LocalDate.now().toString()
        if (usageDay != today) {
            usageDay = today; usage.clear()
            prefs.edit().putString("usageDay", today).putString("usage", "{}").apply()
        }
    }

    /**
     * 今日の使用時間。「使用状況へのアクセス」が許可されていれば、スマホ本体の使用記録
     * （Digital Wellbeing と同じ元データ）から数える → 通知・履歴・ウィジェットから開いた分も入る。
     * 許可が無いときは、このホーム画面から開いて使っていた間だけ（自前の記録）。
     */
    fun usedMs(pkg: String): Long {
        rollDay()
        val own = usage[pkg] ?: 0
        val sys = systemUsage()?.get(pkg) ?: return own
        return maxOf(own, sys)
    }

    private var appContext: Context? = null
    private var sysCache = emptyMap<String, Long>()
    private var sysAt = 0L
    private var sysDay = ""

    /** 今日0時からの、アプリごとの前面にあった時間（15秒ごとに作り直す）。許可が無ければ null */
    fun systemUsage(): Map<String, Long>? {
        val ctx = appContext ?: return null
        if (!hasUsageAccess(ctx)) return null
        val now = System.currentTimeMillis()
        val today = LocalDate.now().toString()
        if (sysDay == today && now - sysAt < 15_000) return sysCache
        val start = LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val result = usageBetween(ctx, start, now)
        // 動作確認用の記録（adb logcat -s Loosen で見られる）
        android.util.Log.d("Loosen", "usage since=$start limited=" +
            limits.keys.joinToString { "$it:${(result[it] ?: 0) / 1000}s" })
        sysCache = result; sysAt = now; sysDay = today
        return result
    }

    /**
     * from〜to の間の、アプリごとの使用時間（スマホ本体の記録から）。数え方は UsageTimeline を参照。
     * 開始時点の状態（画面がついていたか・開きっぱなしのアプリ）を知るため、少し前から読む
     */
    private fun usageBetween(ctx: Context, from: Long, to: Long): Map<String, Long> =
        runCatching {
            val usm = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
            val events = usm.queryEvents(from - 6 * 3600_000L, to)
            val e = android.app.usage.UsageEvents.Event()
            val list = ArrayList<UsageEv>()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType in UsageTimeline.TYPES) list += UsageEv(e.eventType, e.timeStamp, e.packageName ?: "", e.className ?: "")
            }
            UsageTimeline.compute(list, from, to)
        }.getOrElse { android.util.Log.w("Loosen", "usage query failed", it); emptyMap() }

    /** スマホの使用時間に数えないアプリ：このホーム画面と、画面の飾り（ステータスバーなど） */
    fun notCounted(): Set<String> = setOfNotNull(appContext?.packageName, "com.android.systemui")

    /**
     * スマホの使用時間＝アプリを使っていた時間の合計。「今日のスマホ」と円グラフで同じ数え方にする。
     * 画面をつけていた時間で数えると、音楽を流しながら画面をつけたままの時間などで円グラフと合わなくなるため
     */
    fun appTotalMs(usage: Map<String, Long>): Long = usage.filterKeys { it !in notCounted() }.values.sum()

    fun remainingMs(pkg: String): Long = (limits[pkg] ?: 0) * 60_000L + extraMs(pkg) - usedMs(pkg)

    // ---- 1日1回だけの「あと5分」（2026-12-05 ユーザーの依頼） ----
    // 上限を使い切ったときに、その日1回だけ、そのアプリに5分足せる。翌日は元に戻る
    const val EXTRA_MIN = 5
    /** 延長を使った日と、延長したアプリ */
    private var extraDay by mutableStateOf("")
    private var extraPkg = ""
    private fun extraMs(pkg: String) = if (extraDay == LocalDate.now().toString() && extraPkg == pkg) EXTRA_MIN * 60_000L else 0L
    /** 今日はまだ延長を使っていないか */
    fun canExtend() = extraDay != LocalDate.now().toString()
    fun useExtension(pkg: String) {
        if (!canExtend()) return
        extraDay = LocalDate.now().toString(); extraPkg = pkg
        prefs.edit().putString("extraDay", extraDay).putString("extraPkg", pkg).apply()
    }

    fun addUsage(pkg: String, ms: Long) {
        rollDay()
        usage[pkg] = (usage[pkg] ?: 0) + ms
        val o = JSONObject(); usage.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("usage", o.toString()).apply()
    }

    fun sessionActive(pkg: String) = (sessionEnd[pkg] ?: 0) > System.currentTimeMillis()

    /** 直近（3時間以内）に使った時間が切れたばかりか。「延長しますか？」の表示に使う */
    fun hadSession(pkg: String): Boolean {
        val end = sessionEnd[pkg] ?: return false
        val now = System.currentTimeMillis()
        return end <= now && now - end < 3 * 3600_000L
    }

    /** 今回の残り時間の割合（フローティングバー用）。0〜1 */
    fun sessionFraction(pkg: String): Float {
        val end = sessionEnd[pkg] ?: return 0f
        val len = sessionLen[pkg] ?: return 0f
        return ((end - System.currentTimeMillis()).toFloat() / len).coerceIn(0f, 1f)
    }

    // ---- 簡易モード（使用状況データの許可がないとき）用 ----
    /** このアプリから最後に開いた、使用中のリマインダー対象アプリ */
    var currentPkg: String? = null
    /** ホーム画面（このアプリ）が今表示されているか */
    var launcherResumed = false
    /** ロック画面の「電話をかける」を押してから、この時刻までは閉じない */
    var allowUntil = 0L

    /** 簡易モードで、ホームに戻ってきたら今回の利用を終わりにする */
    fun endCurrentSession() {
        val pkg = currentPkg ?: return
        if (sessionActive(pkg)) {
            sessionEnd[pkg] = System.currentTimeMillis()
            saveSessions()
        }
        currentPkg = null
    }

    fun startSession(pkg: String, minutes: Int) {
        currentPkg = pkg
        val len = minOf(minutes * 60_000L, remainingMs(pkg)).coerceAtLeast(0)
        sessionEnd[pkg] = System.currentTimeMillis() + len
        sessionLen[pkg] = len.coerceAtLeast(1)
        saveSessions()
    }

    private fun saveSessions() {
        val o = JSONObject()
        sessionEnd.forEach { (k, v) -> o.put(k, JSONArray().put(v).put(sessionLen[k] ?: 1)) }
        prefs.edit().putString("sessions", o.toString()).apply()
    }

    // ---- スマホ全体の使用時間 ----
    /** 画面がついていて、ロックが解除されている間に呼ばれる */
    fun addScreenTime(ms: Long) {
        val today = LocalDate.now().toString()
        screenMs[today] = (screenMs[today] ?: 0) + ms
        // 書き込みは30秒に1回で十分（画面を消したときにも保存する）
        if (System.currentTimeMillis() - screenSavedAt > 30_000) saveScreen()
    }

    fun saveScreen() {
        screenSavedAt = System.currentTimeMillis()
        // 古い記録は400日分だけ残す
        val keep = LocalDate.now().minusDays(400).toString()
        screenMs.keys.filter { it < keep }.forEach { screenMs.remove(it) }
        unlocks.keys.filter { it < keep }.forEach { unlocks.remove(it) }
        val s = JSONObject(); screenMs.forEach { (k, v) -> s.put(k, v) }
        val u = JSONObject(); unlocks.forEach { (k, v) -> u.put(k, v) }
        prefs.edit().putString("screen", s.toString()).putString("unlocks", u.toString()).apply()
    }

    /**
     * スマホ本体の記録から、ロックを解除して画面を使っていた時間帯（ミリ秒の区間）を出す。
     * 「使用状況へのアクセス」が無いときは null。本体の記録は数日〜1週間ほどで消える
     */
    fun unlockedIntervals(from: Long, to: Long): List<Pair<Long, Long>>? {
        val ctx = appContext ?: return null
        if (!hasUsageAccess(ctx)) return null
        return runCatching {
            val usm = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
            // 区間の始まりの時点で画面がついていたかを知るため、少し前から読む
            val events = usm.queryEvents(from - 6 * 3600_000L, to)
            val e = android.app.usage.UsageEvents.Event()
            val list = mutableListOf<Pair<Int, Long>>()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType in 15..18) list += e.eventType to e.timeStamp
            }
            // ロック画面を使っていない人（鍵の表示・解除の記録が無い）は、画面がついている間を数える
            val noLock = list.none { it.first == 17 || it.first == 18 }
            var on = false
            var locked = !noLock
            var start = 0L
            val out = mutableListOf<Pair<Long, Long>>()
            for ((type, t) in list) {
                val was = on && !locked
                when (type) {
                    15 -> on = true                                   // 画面がついた
                    16 -> { on = false; if (!noLock) locked = true }  // 画面が消えた
                    17 -> locked = true                               // ロック画面が出た
                    18 -> { locked = false; on = true }               // ロックを解除した
                }
                val now = on && !locked
                if (!was && now) start = t
                if (was && !now) out += start to t
            }
            if (on && !locked) out += start to to
            out.mapNotNull { (a, b) -> val x = maxOf(a, from); val y = minOf(b, to); if (y > x) x to y else null }
        }.getOrNull()
    }

    /** from〜to の間にスマホを使っていた分数。分からなければ null */
    fun phoneMinutesBetween(from: Long, to: Long): Int? =
        unlockedIntervals(from, to)?.sumOf { it.second - it.first }?.let { (it / 60_000).toInt() }

    private var syncedAt = 0L

    /**
     * 直近7日分の使用時間とロック解除の回数を、スマホ本体の記録で補う。
     * 見守りが止められていた日（電池の節約などで）も数えられるようにするため。多い方を使う
     */
    fun syncFromSystem() {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        if (now - syncedAt < 10 * 60_000L || !hasUsageAccess(ctx)) return
        syncedAt = now
        Thread {
            val zone = java.time.ZoneId.systemDefault()
            val today = LocalDate.now()
            val found = (0L..7L).mapNotNull { back ->
                val d = today.minusDays(back)
                val from = d.atStartOfDay(zone).toInstant().toEpochMilli()
                val to = minOf(d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
                val iv = unlockedIntervals(from, to) ?: return@mapNotNull null
                Triple(d.toString(), appTotalMs(usageBetween(ctx, from, to)), iv.count { it.first > from })
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                found.forEach { (d, ms, n) ->
                    // 本体の記録が残っている日は、円グラフと同じ数え方（アプリを使っていた時間の合計）に置き換える
                    if (ms > 0) screenMs[d] = ms
                    if (n > (unlocks[d] ?: 0)) unlocks[d] = n
                }
                saveScreen()
            }
        }.start()
    }

    /** その日のスマホ使用時間（分）。今日は、許可があればスマホ本体の記録から（円グラフと同じ数え方） */
    fun screenMinutes(date: LocalDate): Int {
        // 見守りが数え足すたびに画面を描き直すよう、保存してある値は必ず読む
        val stored = screenMs[date.toString()] ?: 0
        if (date == LocalDate.now()) systemUsage()?.let { return (appTotalMs(it) / 60_000).toInt() }
        return (stored / 60_000).toInt()
    }
    fun unlockCount(date: LocalDate) = unlocks[date.toString()] ?: 0

    // ---- ロック解除時の質問 ----
    /** 前の答えからこの時間は聞かない */
    private const val ASK_GAP_MS = 5 * 60_000L

    fun updateAskEnabled(v: Boolean) {
        askEnabled = v
        if (!v) setPending(false)
        prefs.edit().putBoolean("askEnabled", v).apply()
    }

    /** ロックを解除したときに見守りサービスから呼ばれる。質問を出すなら true */
    fun onUnlock(): Boolean {
        val today = LocalDate.now().toString()
        unlocks[today] = (unlocks[today] ?: 0) + 1
        saveScreen()
        // 夜のおやすみ時間のあと最初の解除：まず今日の目標（このときは「今何してる？」は聞かない）
        if (needGoal() || needMorningTasks()) return true
        // 集中タイム中は「今何してる？」を聞かない（集中の画面を出す）
        if (focusActive()) return false
        if (!askEnabled || askPending) return askPending
        if (System.currentTimeMillis() - lastAnswerAt < ASK_GAP_MS) return false
        // 使えない時間帯は、そもそもスマホを使えないので聞かない
        if (activeLock() != null) return false
        setPending(true)
        return true
    }

    // ---- おやすみ時間・集中タイムの間のメモ（終わったら MemoScreen で見せる。「閉じる」で消す） ----
    private val memos = mutableStateMapOf("night" to "", "focus" to "")
    fun memo(kind: String) = memos[kind] ?: ""
    fun setMemo(kind: String, text: String) { memos[kind] = text; prefs.edit().putString("memo_$kind", text).apply() }
    fun clearMemo(kind: String) = setMemo(kind, "")
    /** 見せるメモ（"night" か "focus"）。その時間が終わっていて、メモが書いてあれば */
    fun memoDue(now: LocalDateTime = LocalDateTime.now()): String? = when {
        memo("night").isNotBlank() && activeLock(now) == null -> "night"
        memo("focus").isNotBlank() && !focusActive() -> "focus"
        else -> null
    }

    fun updateAskMode(v: String) { askMode = v; prefs.edit().putString("askMode", v).apply() }
    fun updateFocusQuiet(v: Boolean) { focusQuiet = v; prefs.edit().putBoolean("focusQuiet", v).apply() }
    fun updateNightQuiet(v: Boolean) { nightQuiet = v; prefs.edit().putBoolean("nightQuiet", v).apply(); appContext?.let { FocusQuiet.sync(it) } }

    // ---- 算数（2桁×2桁。2026-12-05 に復活） ----
    /** 今出している算数の問題。解くまで変えない（アプリを行き来して問題を選び直せないように） */
    private var mathNow: MathProblem? = null
    fun currentMath(): MathProblem = mathNow ?: newMath()
    fun newMath(): MathProblem = MathQuiz.make().also { mathNow = it }

    /** 算数を解いたとき。答えの記録は残さず、質問を閉じる（5分は聞かない） */
    fun solvedMath() {
        mathNow = null
        markAnswered()
    }

    private fun markAnswered() {
        val now = System.currentTimeMillis()
        lastAnswerAt = now
        prefs.edit().putLong("lastAnswerAt", now).apply()
        setPending(false)
    }

    // ---- 何分使うか（時間が来たらお知らせ。UseTimer.kt） ----
    var useTimerOn by mutableStateOf(false)
        private set
    /** この時刻（ミリ秒）になったらお知らせ。0＝決めていない */
    var useUntil = 0L
        private set
    var useMin = 0
        private set
    fun updateUseTimerOn(v: Boolean) { useTimerOn = v; prefs.edit().putBoolean("useTimerOn", v).apply() }
    fun startUseTimer(minutes: Int) {
        useMin = minutes
        useUntil = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit().putLong("useUntil", useUntil).putInt("useMin", minutes).apply()
    }
    fun clearUseTimer() { if (useUntil == 0L) return; useUntil = 0; prefs.edit().putLong("useUntil", 0).apply() }

    // ---- 朝の「今日のタスク」（今日の目標のあとに入れる） ----
    var morningTasksOn by mutableStateOf(true)
        private set
    fun updateMorningTasksOn(v: Boolean) { morningTasksOn = v; if (!v) finishMorningTasks(); prefs.edit().putBoolean("morningTasks", v).apply() }
    /** タスクを入れる日（今日の目標を決めた日）。この日のうちは、タスクを入れるまで出す */
    private var taskStepDay by mutableStateOf("")
    fun startMorningTasks() { taskStepDay = LocalDate.now().toString(); prefs.edit().putString("taskStepDay", taskStepDay).apply() }
    fun finishMorningTasks() { taskStepDay = ""; prefs.edit().putString("taskStepDay", "").apply() }
    fun needMorningTasks(now: LocalDateTime = LocalDateTime.now()) =
        morningTasksOn && taskStepDay == now.toLocalDate().toString() && activeLock(now) == null

    fun answer(doing: String, purpose: String) {
        val now = System.currentTimeMillis()
        lastAnswerAt = now
        unlockLogs.add(UnlockLog(now, doing, purpose))
        // 古い答えは120日分だけ残す
        val keep = now - 120 * 86_400_000L
        unlockLogs.removeAll { it.time < keep }
        val a = JSONArray()
        unlockLogs.forEach { a.put(JSONObject().put("t", it.time).put("doing", it.doing).put("purpose", it.purpose)) }
        prefs.edit().putString("unlockLogs", a.toString()).putLong("lastAnswerAt", now).apply()
        setPending(false)
    }

    private fun setPending(v: Boolean) {
        askPending = v
        prefs.edit().putBoolean("askPending", v).apply()
    }

    fun logsOn(date: LocalDate): List<UnlockLog> {
        val zone = java.time.ZoneId.systemDefault()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return unlockLogs.filter { it.time in from until to }.sortedBy { it.time }
    }

    // ---- 今日の目標（夜のおやすみ時間が終わったら最初に決める） ----
    var goalOn by mutableStateOf(true)
        private set
    /** 日付 → その日の目標 */
    val dailyGoals = mutableStateMapOf<String, String>()

    /** 目標を達成した日 */
    val goalDone = mutableStateListOf<String>()

    fun isGoalDone(date: LocalDate = LocalDate.now()) = date.toString() in goalDone

    fun setGoalDone(date: LocalDate, done: Boolean) {
        val k = date.toString()
        goalDone.remove(k)
        if (done) goalDone.add(k)
        val keep = date.minusDays(400).toString()
        goalDone.removeAll { it < keep }
        prefs.edit().putString("goalDone", JSONArray(goalDone.toList()).toString()).apply()
    }

    fun updateGoalOn(v: Boolean) { goalOn = v; prefs.edit().putBoolean("goalOn", v).apply() }

    fun dailyGoal(date: LocalDate = LocalDate.now()) = dailyGoals[date.toString()] ?: ""

    // ---- 日めくり（その日に初めて目標・タスクを登録したとき、残り日数の紙を1枚ちぎる演出） ----
    /** true の間、MainActivity が日めくりの演出を出す */
    var tearPending by mutableStateOf(false)

    /** 今日まだ日めくりをしていなければ出す（1日1回） */
    fun tearToday() {
        if (!ready) return
        val today = LocalDate.now().toString()
        if (prefs.getString("tornDay", "") == today) return
        prefs.edit().putString("tornDay", today).apply()
        tearPending = true
    }

    fun setDailyGoal(date: LocalDate, text: String) {
        val t = text.trim()
        if (t.isEmpty()) dailyGoals.remove(date.toString()) else dailyGoals[date.toString()] = t
        if (t.isNotEmpty() && date == LocalDate.now()) tearToday()
        // 古い目標は400日分だけ残す
        val keep = date.minusDays(400).toString()
        dailyGoals.keys.filter { it < keep }.forEach { dailyGoals.remove(it) }
        val o = JSONObject(); dailyGoals.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("dailyGoals", o.toString()).apply()
    }

    /**
     * 今日の「夜のおやすみ時間」が終わったあとで、まだ今日の目標を決めていないか。
     * true の間は、目標を決めるまでホーム画面（目標の入力）に戻し続ける。
     * 夜のおやすみ時間を使っていない人には出さない。
     */
    fun needGoal(now: LocalDateTime = LocalDateTime.now()): Boolean {
        val n = night
        if (!goalOn || !n.enabled || n.start == n.end) return false
        if (activeLock(now) != null) return false
        if (dailyGoal(now.toLocalDate()).isNotBlank()) return false
        val t = now.hour * 60 + now.minute
        val dow = now.dayOfWeek.value
        val yesterday = (dow + 5) % 7 + 1
        // 22時〜6時のように日付をまたぐなら「昨日の夜」、またがないなら「今日」の分が終わったか
        val endedToday = if (n.start > n.end) yesterday in n.days else dow in n.days
        return endedToday && t >= n.end
    }

    // ---- 集中タイム（終わるまで、電話と選んだアプリ以外は使えない） ----
    /**
     * 今の集中の始まりと終わり（ミリ秒）。終わりを過ぎたら集中していない。
     * 2026-12-05 から時間を決めないカウントアップ式：始めると終わりは OPEN（ずっと先）で、やめた時刻が終わりになる
     */
    var focusStart by mutableLongStateOf(0L)
        private set
    var focusUntil by mutableLongStateOf(0L)
        private set
    /** 「おつかれさまでした」を見た集中（focusUntil の値）。これと違えば、終わった後にお祝いを出す */
    private var focusSeen by mutableLongStateOf(0L)
    /** 時間を決めずに始めた集中の「終わり」（やめるまで続く） */
    private const val OPEN = Long.MAX_VALUE
    /** 集中タイム中も使えるアプリ（パッケージ名） */
    val focusApps = mutableStateListOf<String>()
    /** これまでの集中（開始, 終了）。途中でやめたら終了をその時刻に書き換える。AI の分析用 */
    val focusLog = mutableStateListOf<Pair<Long, Long>>()
    /** 簡易モード（使用状況の許可なし）用：集中の画面・おやすみ時間の画面から開いた「使えるアプリ」（カメラも）。ホームに戻ったら null */
    var focusOpened: String? = null

    private fun loadFocus() {
        focusStart = prefs.getLong("focusStart", 0)
        focusUntil = prefs.getLong("focusUntil", 0)
        focusSeen = prefs.getLong("focusSeen", 0)
        JSONArray(prefs.getString("focusApps", "[]")).let { a -> for (i in 0 until a.length()) focusApps.add(a.getString(i)) }
        JSONArray(prefs.getString("focusLog", "[]")).let { a ->
            for (i in 0 until a.length()) { val x = a.getJSONArray(i); focusLog.add(x.getLong(0) to x.getLong(1)) }
        }
    }

    private fun saveFocus() {
        val log = JSONArray(); focusLog.forEach { (a, b) -> log.put(JSONArray().put(a).put(b)) }
        prefs.edit().putLong("focusStart", focusStart).putLong("focusUntil", focusUntil).putLong("focusSeen", focusSeen)
            .putString("focusApps", JSONArray(focusApps.toList()).toString())
            .putString("focusLog", log.toString()).apply()
    }

    fun focusActive(now: Long = System.currentTimeMillis()) = now < focusUntil

    /** 終わったのに、まだ「おつかれさまでした」を見ていない */
    fun focusCelebrate(now: Long = System.currentTimeMillis()) = focusUntil in 1..now && focusSeen != focusUntil

    fun startFocus() {
        val now = System.currentTimeMillis()
        focusStart = now
        focusUntil = OPEN
        focusLog.add(now to focusUntil)
        // 古い記録は400日分だけ残す
        val keep = now - 400 * 86_400_000L
        focusLog.removeAll { it.second < keep }
        saveFocus()
        if (focusQuiet) FocusQuiet.on(appContext)
    }

    /** 長押しで終える。集中した時間は終えた時刻までで記録し、「おつかれさまでした」を出す */
    fun stopFocus() {
        val now = System.currentTimeMillis()
        if (!focusActive(now)) return
        val i = focusLog.indexOfLast { it.first == focusStart }
        if (i >= 0) focusLog[i] = focusStart to now
        focusUntil = now
        saveFocus()
        FocusQuiet.off(appContext)
    }

    fun dismissFocusCelebration() { focusSeen = focusUntil; saveFocus() }

    /** 集中の画面が「時間になった」と知らせると増える。ホーム画面はこれを読んで、すぐにお祝いの画面に切り替える */
    var focusEndSignal by mutableIntStateOf(0)
        private set

    fun focusTimeUp() { focusEndSignal++ }

    fun setFocusApp(pkg: String, on: Boolean) {
        focusApps.remove(pkg)
        if (on) focusApps.add(pkg)
        saveFocus()
    }

    /** 集中タイム中でも開いてよいアプリか */
    fun focusAllows(pkg: String) = pkg in focusApps

    /** その日に集中した分数（日をまたいだ集中は、それぞれの日に分ける。今の集中は今の時刻まで） */
    fun focusMinutes(date: LocalDate): Int {
        val zone = java.time.ZoneId.systemDefault()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val ms = focusLog.sumOf { (a, b) -> (minOf(b, now, to) - maxOf(a, from)).coerceAtLeast(0) }
        return (ms / 60_000).toInt()
    }

    /** from 以降の集中（開始, 終了）。終わっていない集中は今の時刻まで */
    fun focusSessionsSince(from: Long): List<Pair<Long, Long>> {
        val now = System.currentTimeMillis()
        return focusLog.filter { it.first >= from }.map { (a, b) -> a to minOf(b, now) }.filter { it.second > it.first }
    }

    // ---- 許可の確認 ----
    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasOverlay(context: Context) = Settings.canDrawOverlays(context)
}
