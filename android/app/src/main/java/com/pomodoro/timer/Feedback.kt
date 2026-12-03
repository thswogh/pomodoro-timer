package com.pomodoro.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** 세션 종료 시 알림 + 차임 + 진동 */
object Feedback {
    fun onSessionFinished(ctx: Context, finished: Mode, next: TimerState) {
        val (title, body) = if (finished == Mode.FOCUS) {
            "집중 시간이 끝났어요 🍅" to "${next.mode.label} ${next.settings.minutes(next.mode)}분을 시작해 보세요."
        } else {
            "휴식이 끝났어요" to "다시 ${next.settings.focus}분 집중해 볼까요?"
        }
        Notifications.showFinished(ctx, title, body)
        alert(ctx, next.settings)
    }

    /** 무음 모드에서는 소리 없이 진동만 */
    fun alert(ctx: Context, settings: TimerSettings, forceSound: Boolean = false) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val ringerNormal = am == null || am.ringerMode == AudioManager.RINGER_MODE_NORMAL
        if (forceSound || (settings.sound && ringerNormal)) Chime.play()
        if (settings.vibrate) vibrate(ctx)
    }

    private fun vibrate(ctx: Context) {
        val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Vibrator::class.java)
        }
        vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 700), -1))
    }
}

/** 데스크톱 앱과 같은 3음 차임 (C6-E6-G6, 두 번)을 직접 합성해서 재생 */
object Chime {
    private const val RATE = 44_100

    private val pcm: ShortArray by lazy {
        val notes = doubleArrayOf(1046.5, 1318.5, 1568.0)
        val total = (RATE * 2.0).toInt()
        val buf = FloatArray(total)
        for (rep in 0..1) {
            notes.forEachIndexed { i, freq ->
                val start = ((rep * 0.9 + i * 0.16) * RATE).toInt()
                val len = (0.9 * RATE).toInt()
                for (n in 0 until len) {
                    val idx = start + n
                    if (idx >= total) break
                    val t = n.toDouble() / RATE
                    val env = if (t < 0.02) t / 0.02 else exp(-(t - 0.02) * 6.0)
                    buf[idx] += (sin(2 * PI * freq * t) * env * 0.22).toFloat()
                }
            }
        }
        ShortArray(total) { (buf[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
    }

    fun play() {
        val data = pcm
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(data.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: return
        track.write(data, 0, data.size)
        track.play()
        Handler(Looper.getMainLooper()).postDelayed({ runCatching { track.release() } }, 2600)
    }
}
