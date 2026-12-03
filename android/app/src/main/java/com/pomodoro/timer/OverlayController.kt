package com.pomodoro.timer

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * 앱 밖에서 다른 앱 위에 떠 있는 미니 다이얼.
 * - 끌어서 옮기면 가까운 화면 가장자리에 붙고 위치를 기억
 * - 탭하면 앱 열기
 */
class OverlayController(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val prefs = ctx.getSharedPreferences("overlay", Context.MODE_PRIVATE)
    private var root: LinearLayout? = null
    private var dial: DialView? = null
    private var time: TextView? = null

    private fun dp(v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = ctx.resources.displayMetrics
            m.widthPixels to m.heightPixels
        }

    val isShown: Boolean get() = root != null

    fun show() {
        if (root != null) return
        val d = DialView(ctx).apply {
            showNumbers = false
            interactive = false
        }
        val t = TextView(ctx).apply {
            setTextColor(0xFFF2F2F4.toInt())
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(7f), dp(7f), dp(7f), dp(6f))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF2A2B2F.toInt(), 0xFF121214.toInt(), 0xFF0A0A0B.toInt()),
            ).apply { cornerRadius = dp(22f).toFloat() }
            addView(d, LinearLayout.LayoutParams(dp(84f), dp(84f)))
            addView(
                t,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(5f) },
            )
        }

        val (sw, sh) = screenSize()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", sw - dp(98f) - dp(10f))
            y = prefs.getInt("y", (sh * 0.62f).toInt())
        }
        r.setOnTouchListener(DragListener(lp))

        try {
            wm.addView(r, lp)
        } catch (e: Exception) {
            Log.w("Overlay", "addView failed", e)
            return
        }
        root = r
        dial = d
        time = t
    }

    fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        dial = null
        time = null
    }

    fun update(s: TimerState) {
        val rem = s.remainingMs()
        dial?.setState(rem / 60_000f, s.mode.color, s.running)
        time?.text = if (s.running) formatTime(rem) else "일시정지 ${formatTime(rem)}"
        time?.alpha = if (s.running) 1f else 0.7f
    }

    private fun openApp() {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { ctx.startActivity(i) }
    }

    private inner class DragListener(private val lp: WindowManager.LayoutParams) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) dragging = true
                    if (dragging) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        clamp(v)
                        runCatching { wm.updateViewLayout(v, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                    if (dragging) {
                        snapToEdge(v)
                        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    } else {
                        v.performClick()
                        openApp()
                    }
                }
                MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
            }
            return true
        }

        private fun clamp(v: View) {
            val (sw, sh) = screenSize()
            lp.x = lp.x.coerceIn(0, (sw - v.width).coerceAtLeast(0))
            lp.y = lp.y.coerceIn(0, (sh - v.height).coerceAtLeast(0))
        }

        private fun snapToEdge(v: View) {
            val (sw, _) = screenSize()
            lp.x = if (lp.x + v.width / 2 < sw / 2) dp(10f) else sw - v.width - dp(10f)
            clamp(v)
            runCatching { wm.updateViewLayout(v, lp) }
        }
    }
}
