package com.enakagami.lifelauncher

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenPolicy

/**
 * 集中タイム中・おやすみ時間中だけ、電話以外の通知を止める（Android のおやすみモード）。
 * - Loosen 専用の「自動ルール」を集中用・おやすみ用に1つずつ作り、始まりでオン・終わりでオフにする。
 *   ユーザー自身のおやすみモードの設定は書き換えない
 * - 通るのは電話（誰からでも・2回目の着信も）とアラームだけ。音・バイブ・画面の上から出る通知・ロック画面の表示は止める
 * - 「通知の不要な中断（おやすみモード）へのアクセス」の許可が要る。Android 10 未満では何もしない
 * - おやすみ時間の分は 2026-12-19 に追加（ユーザーの依頼：おやすみ時間中は通知が来ないように）
 */
object FocusQuiet {
    /** kind ごとの条件の印・保存の名前・ルールの名前 */
    private class Kind(val cond: Uri, val ruleKey: String, val onKey: String, val name: Int)
    private val FOCUS = Kind(Uri.parse("condition://com.enakagami.loosen/focus"), "rule", "on", R.string.focus_quiet_rule)
    private val NIGHT = Kind(Uri.parse("condition://com.enakagami.loosen/night"), "nightRule", "nightOn", R.string.night_quiet_rule)

    /** この機能が使える Android か（Android 10 以上） */
    val supported get() = Build.VERSION.SDK_INT >= 29

    fun granted(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun openPermission(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("quiet", Context.MODE_PRIVATE)

    fun on(context: Context?) = turnOn(context, FOCUS)
    fun off(context: Context?) = turnOff(context, FOCUS)

    private fun turnOn(context: Context?, k: Kind) {
        val ctx = context ?: return
        if (!supported || !granted(ctx)) return
        runCatching {
            val id = ruleId(ctx, k) ?: return
            nm(ctx).setAutomaticZenRuleState(id, Condition(k.cond, ctx.getString(k.name), Condition.STATE_TRUE))
            prefs(ctx).edit().putBoolean(k.onKey, true).apply()
        }
    }

    private fun turnOff(context: Context?, k: Kind) {
        val ctx = context ?: return
        if (!supported) return
        prefs(ctx).edit().putBoolean(k.onKey, false).apply()
        if (!granted(ctx)) return
        runCatching {
            val id = prefs(ctx).getString(k.ruleKey, null) ?: return
            nm(ctx).setAutomaticZenRuleState(id, Condition(k.cond, ctx.getString(k.name), Condition.STATE_FALSE))
        }
    }

    /**
     * 見守りサービスから2秒ごとに呼ぶ（画面が消えていても）。
     * ・集中が時間どおりに終わったら通知を元に戻す
     * ・おやすみ時間（今夜だけ遅らせた分も含めて Guard.activeLock で判断）の始まりで止め、終わりで戻す
     */
    fun sync(context: Context) {
        if (!supported) return
        val p = prefs(context)
        if (p.getBoolean(FOCUS.onKey, false) && !Guard.focusActive()) turnOff(context, FOCUS)
        val wantNight = Guard.nightQuiet && Guard.activeLock() != null
        val nightOn = p.getBoolean(NIGHT.onKey, false)
        // 許可が後から出た場合も、次の確認でオンになる（turnOn は成功したときだけ nightOn を書く）
        if (wantNight && !nightOn) turnOn(context, NIGHT)
        else if (!wantNight && nightOn) turnOff(context, NIGHT)
    }

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    /** Loosen の自動ルール。無ければ作る */
    private fun ruleId(ctx: Context, k: Kind): String? {
        val p = prefs(ctx)
        p.getString(k.ruleKey, null)?.let { id -> if (nm(ctx).getAutomaticZenRule(id) != null) return id }
        if (Build.VERSION.SDK_INT < 29) return null
        val policy = ZenPolicy.Builder()
            .disallowAllSounds()
            .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
            .allowRepeatCallers(true)
            .allowAlarms(true)
            .hideAllVisualEffects()
            .build()
        val rule = AutomaticZenRule(
            ctx.getString(k.name), null, ComponentName(ctx, MainActivity::class.java),
            k.cond, policy, NotificationManager.INTERRUPTION_FILTER_PRIORITY, true,
        )
        val id = nm(ctx).addAutomaticZenRule(rule) ?: return null
        p.edit().putString(k.ruleKey, id).apply()
        return id
    }
}
