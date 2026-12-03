package com.pomodoro.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/** 정확한 알람: 세션 종료 시각에 깨어나 마무리 + 소리·진동 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TimerEngine.init(context)
        val pending = goAsync()
        TimerEngine.complete(feedback = true)
        // 차임이 끝날 때까지 프로세스를 유지
        Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 2700)
    }
}

/** 재부팅·업데이트 후 예약된 알람을 다시 걸어준다 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TimerEngine.init(context)
    }
}
