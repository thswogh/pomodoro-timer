package com.pomodoro.timer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.pomodoro.timer.ui.PomodoroRoot
import com.pomodoro.timer.ui.PomodoroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        TimerEngine.init(this)
        setContent {
            PomodoroTheme {
                PomodoroRoot()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        TimerEngine.refreshDay()
        // 프로세스가 재시작된 뒤 일시정지 상태로 남은 세션이 있으면 알림을 다시 띄움
        if (TimerEngine.state.value.active) TimerService.ensureRunning(this)
    }
}
