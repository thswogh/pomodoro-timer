package com.pomodoro.timer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 실물 60분 아날로그 타이머 다이얼.
 * 300x300 좌표계로 그린 뒤 뷰 크기에 맞춰 확대/축소한다 (데스크톱 앱 SVG와 같은 치수).
 */
class DialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var showNumbers = true
        set(v) { field = v; applyTickWidths(); invalidate() }

    /** false면 터치를 처리하지 않고 부모(떠 있는 창)에게 넘긴다 */
    var interactive = true

    var onDrag: ((Int) -> Unit)? = null
    var onKnobTap: (() -> Unit)? = null

    private var minutes = 25f
    private var discColor = Mode.FOCUS.color
    private var running = false

    fun setState(min: Float, color: Int, isRunning: Boolean) {
        if (min == minutes && color == discColor && isRunning == running) return
        minutes = min
        discColor = color
        running = isRunning
        invalidate()
    }

    // ---------- 그리기 ----------

    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF6F6F3.toInt() }
    private val faceStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f; color = 0xFFDCDCD6.toInt()
    }
    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF26262A.toInt() }
    private val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF26262A.toInt() }
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2A2A2E.toInt()
        textSize = 19f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6B6B70.toInt()
        textSize = 10f
        letterSpacing = 0.06f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val knobShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2E000000 }
    private val knobBody = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFBFBF9.toInt() }
    private val knobBodyStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f; color = 0xFFD2D2CC.toInt()
    }
    private val knobGrip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 5f; color = 0xFFDEDCD5.toInt()
        pathEffect = DashPathEffect(floatArrayOf(2.2f, 2.6f), 0f)
    }
    private val knobCap = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val knobCapStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1f; color = 0xFFE6E5DF.toInt()
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6E6E73.toInt() }
    private val playPath = Path().apply {
        moveTo(144f, 139f); lineTo(160f, 150f); lineTo(144f, 161f); close()
    }

    init {
        applyTickWidths()
    }

    private fun applyTickWidths() {
        // 작은 위젯에서는 눈금을 조금 두껍게
        minorPaint.strokeWidth = if (showNumbers) 1.4f else 2f
        majorPaint.strokeWidth = if (showNumbers) 3.2f else 4.5f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = when {
            MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED -> w
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED -> h
            else -> min(w, h)
        }
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        val scale = width / 300f
        canvas.save()
        canvas.scale(scale, scale)

        canvas.drawRoundRect(1f, 1f, 299f, 299f, 30f, 30f, facePaint)
        canvas.drawRoundRect(1f, 1f, 299f, 299f, 30f, 30f, faceStroke)
        canvas.drawCircle(C, C, DISC_R, wellPaint)

        // 남은 시간만큼의 원판 (12시 방향에서 시계 방향)
        discPaint.color = discColor
        val sweep = minutes.coerceIn(0f, MAX_MINUTES.toFloat()) * 6f
        if (sweep >= 359.9f) {
            canvas.drawCircle(C, C, DISC_R, discPaint)
        } else if (sweep > 0.05f) {
            canvas.drawArc(C - DISC_R, C - DISC_R, C + DISC_R, C + DISC_R, -90f, sweep, true, discPaint)
        }

        // 눈금
        for (m in 0 until 60) {
            val major = m % 5 == 0
            val a = Math.toRadians(m * 6.0)
            val s = sin(a).toFloat()
            val c = cos(a).toFloat()
            val r1 = if (major) 86f else 95f
            canvas.drawLine(C + r1 * s, C - r1 * c, C + 106f * s, C - 106f * c, if (major) majorPaint else minorPaint)
        }

        // 숫자
        if (showNumbers) {
            val baseline = (numPaint.descent() + numPaint.ascent()) / 2f
            for (m in 0 until 60 step 5) {
                val a = Math.toRadians(m * 6.0)
                val x = C + 128f * sin(a).toFloat()
                val y = C - 128f * cos(a).toFloat()
                canvas.drawText(m.toString(), x, y - baseline, numPaint)
            }
            canvas.drawText("60 MIN", 26f, 283f, badgePaint)
        }

        // 가운데 손잡이
        canvas.drawCircle(C, C + 3f, 33f, knobShadow)
        canvas.drawCircle(C, C, 31f, knobBody)
        canvas.drawCircle(C, C, 31f, knobBodyStroke)
        canvas.drawCircle(C, C, 28f, knobGrip)
        canvas.drawCircle(C, C, 18f, knobCap)
        canvas.drawCircle(C, C, 18f, knobCapStroke)
        if (running) {
            canvas.drawRoundRect(141f, 140f, 147f, 160f, 1.5f, 1.5f, iconPaint)
            canvas.drawRoundRect(153f, 140f, 159f, 160f, 1.5f, 1.5f, iconPaint)
        } else {
            canvas.drawPath(playPath, iconPaint)
        }

        canvas.restore()
    }

    // ---------- 터치: 드래그로 시간 설정, 손잡이 탭으로 시작/일시정지 ----------

    private var knobDown = false
    private var dragging = false
    private var lastDragMin: Int? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        val scale = width / 300f
        val x = e.x / scale - C
        val y = e.y / scale - C
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (hypot(x, y) <= 36f) {
                    knobDown = true
                } else {
                    dragging = true
                    lastDragMin = null
                    applyDrag(x, y)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) applyDrag(x, y)
                if (knobDown && hypot(x, y) > 42f) knobDown = false
            }
            MotionEvent.ACTION_UP -> {
                if (knobDown) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    performClick()
                }
                endTouch()
            }
            MotionEvent.ACTION_CANCEL -> endTouch()
        }
        return true
    }

    private fun endTouch() {
        knobDown = false
        dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun performClick(): Boolean {
        super.performClick()
        onKnobTap?.invoke()
        return true
    }

    private fun applyDrag(x: Float, y: Float) {
        var deg = Math.toDegrees(atan2(x.toDouble(), (-y).toDouble()))
        if (deg < 0) deg += 360.0
        var m = (deg / 6.0).roundToInt()
        // 12시 방향을 넘어갈 때 0 ↔ 60으로 튀지 않도록 고정
        lastDragMin?.let { last ->
            if (last > 45 && m < 15) m = 60 else if (last < 15 && m > 45) m = 0
        }
        if (m != lastDragMin) {
            if (lastDragMin != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            lastDragMin = m
            onDrag?.invoke(m)
        }
    }

    private companion object {
        const val C = 150f
        const val DISC_R = 106f
    }
}
