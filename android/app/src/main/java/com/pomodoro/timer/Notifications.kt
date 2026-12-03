package com.pomodoro.timer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifications {
    const val CH_TIMER = "timer"
    const val CH_DONE = "done"
    const val ID_TIMER = 1
    const val ID_DONE = 2

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_TIMER, "타이머 진행", NotificationManager.IMPORTANCE_LOW).apply {
                description = "타이머가 도는 동안 남은 시간을 알림창에 보여줘요"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "세션 종료", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "집중·휴식 시간이 끝나면 알려줘요"
                setSound(null, null) // 소리·진동은 앱이 직접 재생
                enableVibration(false)
            },
        )
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun serviceIntent(ctx: Context, action: String, code: Int): PendingIntent = PendingIntent.getService(
        ctx, code, Intent(ctx, TimerService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("MissingPermission")
    fun showFinished(ctx: Context, title: String, body: String) {
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx))
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_DONE, n)
    }

    @SuppressLint("MissingPermission")
    fun updateTimer(ctx: Context, s: TimerState) {
        if (!canPost(ctx)) return
        NotificationManagerCompat.from(ctx).notify(ID_TIMER, timer(ctx, s))
    }

    /** 타이머 진행 알림 (남은 시간은 시스템 카운트다운 크로노미터가 매초 갱신) */
    fun timer(ctx: Context, s: TimerState): Notification {
        val rem = s.remainingMs()
        val dur = maxOf(s.sessionTotal, rem, 1L)
        val task = s.activeTask?.title
        val b = NotificationCompat.Builder(ctx, CH_TIMER)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(s.mode.color)
            .setContentIntent(openAppIntent(ctx))
            .setProgress((dur / 1000).toInt(), ((dur - rem) / 1000).toInt(), false)

        if (s.running) {
            b.setContentTitle("${s.mode.label} 중")
                .setContentText(task ?: "남은 시간")
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(s.endAt)
                .setShowWhen(true)
        } else {
            b.setContentTitle("${s.mode.label} · 일시정지")
                .setContentText("${formatTime(rem)} 남음" + (task?.let { " · $it" } ?: ""))
                .setShowWhen(false)
        }

        b.addAction(0, if (s.running) "일시정지" else "계속", serviceIntent(ctx, TimerService.ACTION_TOGGLE, 10))
        b.addAction(0, "리셋", serviceIntent(ctx, TimerService.ACTION_RESET, 11))
        b.addAction(0, "건너뛰기", serviceIntent(ctx, TimerService.ACTION_SKIP, 12))
        return b.build()
    }
}
