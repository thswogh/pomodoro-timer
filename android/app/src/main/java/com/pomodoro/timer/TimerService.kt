package com.pomodoro.timer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 세션이 진행 중인 동안 떠 있는 포그라운드 서비스.
 * - 알림창에 남은 시간·진행 막대·조작 버튼 표시
 * - 앱 밖에서는 떠 있는 미니 다이얼 표시
 */
class TimerService : Service() {
    companion object {
        const val ACTION_TOGGLE = "com.pomodoro.timer.TOGGLE"
        const val ACTION_RESET = "com.pomodoro.timer.RESET"
        const val ACTION_SKIP = "com.pomodoro.timer.SKIP"
        private const val TAG = "TimerService"

        @Volatile
        var running = false
            private set

        fun ensureRunning(ctx: Context) {
            if (running) return
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, TimerService::class.java))
                running = true
            } catch (e: Exception) {
                Log.w(TAG, "foreground service start failed", e)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlay: OverlayController
    private var lastNotifKey = ""
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        TimerEngine.init(this)
        overlay = OverlayController(this)
        goForeground()
        scope.launch { TimerEngine.state.collect { render(it) } }
        scope.launch { AppVisibility.foreground.collect { render(TimerEngine.state.value) } }
        scope.launch {
            while (isActive) {
                val s = TimerEngine.state.value
                if (s.running && s.remainingMs() <= 0L) TimerEngine.complete(feedback = true) else render(s)
                delay(1000L - System.currentTimeMillis() % 1000L + 5L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        stopping = false
        goForeground()
        when (intent?.action) {
            ACTION_TOGGLE -> TimerEngine.toggle()
            ACTION_RESET -> TimerEngine.reset()
            ACTION_SKIP -> TimerEngine.skip()
        }
        render(TimerEngine.state.value)
        return START_NOT_STICKY
    }

    private fun goForeground() {
        lastNotifKey = ""
        try {
            ServiceCompat.startForeground(
                this, Notifications.ID_TIMER, Notifications.timer(this, TimerEngine.state.value),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
        }
    }

    private fun render(s: TimerState) {
        if (stopping) return
        // 집중 사운드: 집중 시간이 실제로 도는 동안에만
        FocusSound.sync(
            if (s.running && s.mode == Mode.FOCUS) s.settings.ambient else null,
            s.settings.ambientVolume,
        )
        if (!s.active) {
            stopping = true
            running = false
            overlay.hide()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        // 알림: 상태가 바뀌거나 진행 막대가 15초 이상 움직였을 때만 갱신
        val key = "${s.mode}|${s.running}|${s.endAt}|${s.pausedRemaining}|${s.activeTaskId}|${s.colorOf()}|${s.remainingMs() / 15_000}"
        if (key != lastNotifKey) {
            lastNotifKey = key
            Notifications.updateTimer(this, s)
        }

        val inApp = AppVisibility.foreground.value
        if (inApp) overlay.dismissed = false // 앱을 다시 열면 닫았던 미니 다이얼을 되살린다
        val showOverlay = s.settings.overlay && Settings.canDrawOverlays(this) && !inApp
        if (showOverlay) {
            overlay.show()
            overlay.update(s)
        } else {
            overlay.hide()
        }
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        overlay.hide()
        FocusSound.sync(null, 0f)
        super.onDestroy()
    }
}
