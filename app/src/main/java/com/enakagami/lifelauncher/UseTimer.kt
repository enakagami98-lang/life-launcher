package com.enakagami.lifelauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/**
 * ロック解除のときに選んだ「何分使うか」が過ぎたらお知らせする（2026-12-01）。
 * 見守りサービス（GuardService）が2秒ごとに呼ぶ。画面を消したら（使い終わったら）お知らせはやめる
 */
object UseTimer {
    private const val CHANNEL = "usetimer"
    private const val ID = 3001

    fun check(ctx: Context, screenOn: Boolean) {
        val until = Guard.useUntil
        if (until == 0L) return
        if (!screenOn) { Guard.clearUseTimer(); return }
        if (System.currentTimeMillis() < until) return
        Guard.clearUseTimer()
        notify(ctx, Guard.useMin)
    }

    private fun notify(ctx: Context, minutes: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.ut_channel), NotificationManager.IMPORTANCE_HIGH))
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(ctx.getString(R.string.ut_title, minutes))
            .setContentText(ctx.getString(R.string.ut_body))
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(ID, n) }
    }
}
