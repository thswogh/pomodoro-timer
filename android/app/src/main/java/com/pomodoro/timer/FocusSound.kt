package com.pomodoro.timer

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * 집중 사운드 (빗소리 · 시계 째깍 · 백색소음).
 * 외부 음원 없이 코드로 실시간 합성해서 AudioTrack으로 흘려보낸다.
 * 타이머 서비스가 sync()로 켜고 끄고, 설정 화면은 preview()로 잠깐 들려준다.
 */
object FocusSound {
    private const val SR = 22_050
    private const val PREVIEW_MS = 3_500L

    private val main = Handler(Looper.getMainLooper())
    private var player: Player? = null
    private var wanted: Ambient? = null
    private var wantedVolume = 0.5f
    private var previewUntil = 0L

    /** 서비스가 호출: 지금 틀어야 할 소리 (없으면 null) */
    @Synchronized
    fun sync(type: Ambient?, volume: Float) {
        wanted = type?.takeIf { it != Ambient.OFF }
        wantedVolume = volume
        if (SystemClock.uptimeMillis() < previewUntil) return
        apply(wanted, volume)
    }

    /** 설정 화면에서 고를 때 잠깐 들려주기 (집중 중이면 그 소리로 바로 바뀜) */
    @Synchronized
    fun preview(type: Ambient, volume: Float) {
        if (type == Ambient.OFF || wanted != null) {
            previewUntil = 0L
            if (wanted != null) wanted = type.takeIf { it != Ambient.OFF }
            apply(wanted, volume)
            return
        }
        previewUntil = SystemClock.uptimeMillis() + PREVIEW_MS
        apply(type, volume)
        main.postDelayed({
            synchronized(this) {
                if (SystemClock.uptimeMillis() >= previewUntil) apply(wanted, wantedVolume)
            }
        }, PREVIEW_MS + 50)
    }

    private fun apply(type: Ambient?, volume: Float) {
        val p = player
        if (type == null) {
            p?.fadeOutAndStop()
            player = null
            return
        }
        if (p != null && p.type == type && p.alive) {
            p.volume = volume
            return
        }
        p?.fadeOutAndStop()
        player = Player(type, volume).also { it.start() }
    }

    /** 소리 하나를 합성해 재생하는 스레드 */
    private class Player(val type: Ambient, @Volatile var volume: Float) : Thread("focus-sound") {
        @Volatile var alive = true
        @Volatile private var stopping = false
        private val rnd = Random(SystemClock.uptimeMillis())

        fun fadeOutAndStop() {
            stopping = true
        }

        override fun run() {
            val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SR)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, SR / 5 * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()
            if (track == null) {
                alive = false
                return
            }
            track.play()
            val chunk = ShortArray(SR / 20) // 50ms
            var gain = 0f
            try {
                while (true) {
                    val target = if (stopping) 0f else level()
                    for (i in chunk.indices) {
                        gain += (target - gain) * 0.0004f // 부드럽게 켜지고 꺼짐
                        val v = (next() * gain).coerceIn(-0.95f, 0.95f)
                        chunk[i] = (v * Short.MAX_VALUE).toInt().toShort()
                    }
                    track.write(chunk, 0, chunk.size)
                    if (stopping && gain < 0.002f) break
                }
            } finally {
                alive = false
                runCatching { track.stop() }
                track.release()
            }
        }

        private fun level(): Float {
            val base = when (type) {
                Ambient.RAIN -> 0.9f
                Ambient.TICK -> 0.55f
                else -> 0.8f
            }
            return base * volume * 0.6f
        }

        // ---------- 합성 ----------
        private var b0 = 0f; private var b1 = 0f; private var b2 = 0f; private var b3 = 0f
        private var b4 = 0f; private var b5 = 0f; private var b6 = 0f
        private var brown = 0f
        private var hpY = 0f; private var hpX = 0f
        private var n = 0L

        // 빗방울: 남은 길이, 세기, 주파수, 감쇠
        private val drops = ArrayList<FloatArray>()

        private fun white() = rnd.nextFloat() * 2f - 1f

        private fun pink(): Float {
            val w = white()
            b0 = 0.99886f * b0 + w * 0.0555179f
            b1 = 0.99332f * b1 + w * 0.0750759f
            b2 = 0.969f * b2 + w * 0.153852f
            b3 = 0.8665f * b3 + w * 0.3104856f
            b4 = 0.55f * b4 + w * 0.5329522f
            b5 = -0.7616f * b5 - w * 0.016898f
            val out = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362f
            b6 = w * 0.115926f
            return out * 0.11f
        }

        private fun brownNoise(): Float {
            brown = (brown + 0.02f * white()) / 1.02f
            return brown * 3.5f
        }

        private fun next(): Float {
            n++
            return when (type) {
                Ambient.NOISE -> brownNoise() * 0.55f + pink() * 0.25f
                Ambient.TICK -> tick()
                else -> rain()
            }
        }

        private fun tick(): Float {
            val pos = (n % (SR * 2)).toInt()
            val (start, freq) = if (pos < SR) 0 to 2600f else SR to 1900f
            val t = (pos - start).toFloat() / SR
            if (t > 0.04f) return 0f
            val env = exp(-t * 160f)
            val click = white() * exp(-t * 900f) * 0.6f
            return (sin(2 * PI * freq * t).toFloat() * 0.5f + click) * env
        }

        private fun rain(): Float {
            val x = pink()
            hpY = 0.985f * (hpY + x - hpX) // 낮은 웅웅거림 제거
            hpX = x
            val swell = 0.85f + 0.15f * sin(2 * PI * n / (SR * 12.0)).toFloat()
            var out = hpY * 0.75f * swell

            if (rnd.nextFloat() < 22f / SR) {
                drops.add(
                    floatArrayOf(
                        0f, // 경과 시간
                        0.04f + rnd.nextFloat() * 0.22f, // 세기
                        1400f + rnd.nextFloat() * 3200f, // 주파수
                        90f + rnd.nextFloat() * 160f, // 감쇠
                    ),
                )
            }
            val it = drops.iterator()
            while (it.hasNext()) {
                val d = it.next()
                val t = d[0]
                if (t > 0.05f) {
                    it.remove()
                    continue
                }
                val env = exp(-t * d[3])
                out += d[1] * env * (white() * 0.6f + sin(2 * PI * d[2] * t).toFloat() * 0.4f)
                d[0] = t + 1f / SR
            }
            return out
        }
    }
}
