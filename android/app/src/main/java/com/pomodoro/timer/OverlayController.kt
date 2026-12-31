package com.pomodoro.timer

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.min

/**
 * 앱 밖에서 다른 앱 위에 떠 있는 미니 다이얼.
 * - 끌어서 옮기면 가까운 화면 가장자리에 붙고 위치를 기억
 * - 안쪽 아래 모서리를 끌면 크기 조절 (크기도 기억)
 * - X를 누르거나 화면 아래 X 위에 끌어다 놓으면 닫기
 * - 탭하면 앱 열기
 */
class OverlayController(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val prefs = ctx.getSharedPreferences("overlay", Context.MODE_PRIVATE)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private var root: FrameLayout? = null
    private var body: LinearLayout? = null
    private var dial: DialView? = null
    private var time: TextView? = null
    private var grip: CornerButton? = null
    private var target: CornerButton? = null
    private lateinit var lp: WindowManager.LayoutParams

    /** 다이얼 한 변의 길이(dp) */
    private var size = DEFAULT_SIZE

    /** 사용자가 닫은 상태. 앱을 다시 열면 서비스가 풀어 준다. */
    var dismissed = false

    private fun dp(v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** 떠 있는 창이 실제로 놓일 수 있는 영역 (상태바·내비게이션바·카메라 구멍 제외) */
    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val m = wm.currentWindowMetrics
            val i = m.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            (m.bounds.width() - i.left - i.right) to (m.bounds.height() - i.top - i.bottom)
        } else {
            val m = ctx.resources.displayMetrics
            m.widthPixels to m.heightPixels
        }

    private fun maxSize(): Float {
        val (sw, sh) = screenSize()
        val shortSide = min(sw, sh) / ctx.resources.displayMetrics.density
        return min(MAX_SIZE, shortSide * 0.68f).coerceAtLeast(MIN_SIZE)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (root != null || dismissed) return
        val d = DialView(ctx).apply { interactive = false }
        val t = TextView(ctx).apply {
            setTextColor(0xFFF2F2F4.toInt())
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
        }
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(d)
            addView(
                t,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
        }
        val close = CornerButton(ctx, CornerButton.CLOSE).apply {
            contentDescription = "미니 타이머 닫기"
            setOnClickListener { dismiss() }
        }
        val g = CornerButton(ctx, CornerButton.RESIZE).apply {
            contentDescription = "크기 조절"
            setOnTouchListener(ResizeListener())
        }
        val r = FrameLayout(ctx).apply {
            addView(
                b,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(dp(MARGIN), dp(MARGIN), dp(MARGIN), dp(MARGIN)) },
            )
            addView(close, FrameLayout.LayoutParams(dp(TOUCH), dp(TOUCH), Gravity.TOP or Gravity.END))
            addView(g, FrameLayout.LayoutParams(dp(TOUCH), dp(TOUCH), Gravity.BOTTOM or Gravity.START))
            setOnTouchListener(DragListener())
        }
        root = r
        body = b
        dial = d
        time = t
        grip = g

        lp = overlayParams(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        applySize(prefs.getFloat("size", DEFAULT_SIZE))
        val (sw, sh) = screenSize()
        lp.x = prefs.getInt("x", sw)
        lp.y = prefs.getInt("y", (sh * 0.62f).toInt())
        dock()

        try {
            wm.addView(r, lp)
        } catch (e: Exception) {
            Log.w("Overlay", "addView failed", e)
            clear()
        }
    }

    fun hide() {
        hideTarget()
        root?.let { runCatching { wm.removeView(it) } }
        clear()
    }

    private fun clear() {
        root = null
        body = null
        dial = null
        time = null
        grip = null
    }

    fun update(s: TimerState) {
        val rem = s.remainingMs()
        dial?.setState(rem / 60_000f, s.colorOf(), s.running)
        time?.text = if (s.running) formatTime(rem) else "일시정지 ${formatTime(rem)}"
        time?.alpha = if (s.running) 1f else 0.7f
    }

    private fun dismiss() {
        dismissed = true
        // 터치를 처리하는 도중에 뷰를 떼지 않도록 한 박자 뒤에
        root?.post { hide() }
        Toast.makeText(ctx, "미니 타이머를 닫았어요. 앱을 열었다 나가면 다시 떠요.", Toast.LENGTH_SHORT).show()
    }

    private fun openApp() {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { ctx.startActivity(i) }
    }

    private fun overlayParams(flags: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    )

    // ---------- 크기와 위치 ----------

    /** 다이얼 크기에 맞춰 여백·글자·모서리를 함께 키우고 창 크기를 다시 잰다 */
    private fun applySize(newSize: Float) {
        val r = root ?: return
        size = newSize.coerceIn(MIN_SIZE, maxSize())
        val k = size / DEFAULT_SIZE
        dial?.apply {
            showNumbers = size >= NUMBERS_FROM
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        }
        time?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f * k)
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(5f * k)
        }
        body?.apply {
            setPadding(dp(7f * k), dp(7f * k), dp(7f * k), dp(6f * k))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF2A2B2F.toInt(), 0xFF121214.toInt(), 0xFF0A0A0B.toInt()),
            ).apply { cornerRadius = dp(22f * k).toFloat() }
        }
        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        r.measure(any, any)
        lp.width = r.measuredWidth
        lp.height = r.measuredHeight
    }

    private fun onRightSide(): Boolean = lp.x + lp.width / 2 >= screenSize().first / 2

    private fun clamp() {
        val (sw, sh) = screenSize()
        lp.x = lp.x.coerceIn(0, (sw - lp.width).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(0, (sh - lp.height).coerceAtLeast(0))
    }

    /** 가까운 가장자리에 붙이고, 크기 조절 손잡이는 화면 안쪽 모서리로 옮긴다 */
    private fun dock() {
        val right = onRightSide()
        lp.x = if (right) screenSize().first - lp.width - dp(EDGE) else dp(EDGE)
        clamp()
        grip?.let {
            it.mirrored = right
            (it.layoutParams as FrameLayout.LayoutParams).gravity =
                Gravity.BOTTOM or if (right) Gravity.START else Gravity.END
            it.requestLayout()
        }
    }

    private fun relayout() {
        root?.let { runCatching { wm.updateViewLayout(it, lp) } }
    }

    private fun save() {
        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).putFloat("size", size).apply()
    }

    private fun pressed(down: Boolean) {
        val s = if (down) 0.95f else 1f
        body?.animate()?.scaleX(s)?.scaleY(s)?.setDuration(90)?.start()
    }

    // ---------- 끌어다 놓아 닫는 자리 ----------

    private fun showTarget() {
        if (target != null) return
        val v = CornerButton(ctx, CornerButton.TARGET)
        val p = overlayParams(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        ).apply {
            width = dp(TARGET_SIZE)
            height = dp(TARGET_SIZE)
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(36f)
        }
        runCatching { wm.addView(v, p) }.onSuccess { target = v }
    }

    private fun hideTarget() {
        target?.let { runCatching { wm.removeView(it) } }
        target = null
    }

    private fun isOverTarget(rawX: Float, rawY: Float): Boolean {
        val t = target ?: return false
        if (t.width == 0) return false
        val at = IntArray(2)
        t.getLocationOnScreen(at)
        return hypot(rawX - at[0] - t.width / 2f, rawY - at[1] - t.height / 2f) < dp(TARGET_SIZE * 0.8f)
    }

    // ---------- 터치 ----------

    private inner class DragListener : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    pressed(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        showTarget()
                    }
                    if (dragging) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        clamp()
                        relayout()
                        val over = isOverTarget(e.rawX, e.rawY)
                        target?.let {
                            if (over && !it.hot) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            it.hot = over
                        }
                        v.alpha = if (over) 0.5f else 1f
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val drop = dragging && isOverTarget(e.rawX, e.rawY)
                    settle(v)
                    when {
                        // 닫을 때는 저장하지 않아, 다음에 원래 자리에서 다시 뜬다
                        drop -> dismiss()
                        dragging -> {
                            dock()
                            relayout()
                            save()
                        }
                        else -> {
                            v.performClick()
                            openApp()
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    settle(v)
                    dock()
                    relayout()
                }
            }
            return true
        }

        private fun settle(v: View) {
            pressed(false)
            hideTarget()
            v.alpha = 1f
        }
    }

    private inner class ResizeListener : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startSize = 0f
        private var right = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startSize = size
                    right = onRightSide()
                }
                MotionEvent.ACTION_MOVE -> {
                    // 붙어 있는 가장자리는 그대로 두고 화면 안쪽으로만 커진다
                    val dx = if (right) downX - e.rawX else e.rawX - downX
                    val grow = (dx + e.rawY - downY) / 2f / ctx.resources.displayMetrics.density
                    val edge = lp.x + lp.width
                    applySize(startSize + grow)
                    if (right) lp.x = edge - lp.width
                    clamp()
                    relayout()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dock()
                    relayout()
                    save()
                }
            }
            return true
        }
    }

    private companion object {
        const val DEFAULT_SIZE = 84f
        const val MIN_SIZE = 72f
        const val MAX_SIZE = 260f
        const val NUMBERS_FROM = 140f
        const val MARGIN = 8f
        const val EDGE = 2f
        const val TOUCH = 40f
        const val TARGET_SIZE = 64f
    }
}

/** 미니 다이얼 모서리의 닫기·크기 조절 버튼과, 끌어다 놓아 닫는 자리 */
@SuppressLint("ViewConstructor")
private class CornerButton(ctx: Context, private val kind: Int) : View(ctx) {
    /** 크기 조절 화살표가 왼쪽 아래를 향하게 */
    var mirrored = true
        set(v) { field = v; invalidate() }

    /** 다이얼이 닫는 자리 위에 올라왔을 때 */
    var hot = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFFF2F2F4.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        // 터치 영역은 넉넉하게, 보이는 동그라미는 바깥쪽 모서리에 작게
        val r = if (kind == TARGET) width / 2f * (if (hot) 1f else 0.84f) else 11f * d
        val cx = when {
            kind == TARGET -> width / 2f
            kind == RESIZE && mirrored -> r + d
            else -> width - r - d
        }
        val cy = when (kind) {
            TARGET -> height / 2f
            RESIZE -> height - r - d
            else -> r + d
        }
        fill.color = if (hot) 0xFFE53B30.toInt() else 0xF03A3B40.toInt()
        canvas.drawCircle(cx, cy, r, fill)

        val a = r * 0.36f
        line.strokeWidth = if (kind == TARGET) 2.6f * d else 1.8f * d
        if (kind != RESIZE) {
            canvas.drawLine(cx - a, cy - a, cx + a, cy + a, line)
            canvas.drawLine(cx - a, cy + a, cx + a, cy - a, line)
            return
        }
        val m = if (mirrored) -1f else 1f
        canvas.drawLine(cx - a * m, cy - a, cx + a * m, cy + a, line)
        for (s in floatArrayOf(-1f, 1f)) {
            val x = cx + a * m * s
            val y = cy + a * s
            canvas.drawLine(x, y, x - a * m * s, y, line)
            canvas.drawLine(x, y, x, y - a * s, line)
        }
    }

    companion object {
        const val CLOSE = 0
        const val RESIZE = 1
        const val TARGET = 2
    }
}
