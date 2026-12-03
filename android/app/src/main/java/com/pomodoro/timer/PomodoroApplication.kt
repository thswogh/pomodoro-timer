package com.pomodoro.timer

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow

/** 앱 화면이 사용자에게 보이는지 (떠 있는 다이얼 표시 여부 판단용) */
object AppVisibility {
    val foreground = MutableStateFlow(false)
}

class PomodoroApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        TimerEngine.init(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> AppVisibility.foreground.value = true
                    Lifecycle.Event.ON_STOP -> AppVisibility.foreground.value = false
                    else -> Unit
                }
            },
        )
    }
}
