package com.pomodoro.timer

/** 다이얼 눈금 한계 (60분 타이머) */
const val MAX_MINUTES = 60

enum class Mode(val label: String, val color: Int) {
    FOCUS("집중", 0xFFE53B30.toInt()),
    SHORT("짧은 휴식", 0xFF23A979.toInt()),
    LONG("긴 휴식", 0xFF3A78D8.toInt()),
}

/** 집중 모드 원판 색 (휴식 색은 모드 구분을 위해 고정) */
enum class FocusColor(val label: String, val argb: Int, val darkText: Boolean = false) {
    RED("토마토", 0xFFE53B30.toInt()),
    ORANGE("오렌지", 0xFFF0761C.toInt()),
    YELLOW("레몬", 0xFFEAB308.toInt(), darkText = true),
    GREEN("라임", 0xFF3FA34D.toInt()),
    BLUE("블루", 0xFF2F7BE5.toInt()),
    PURPLE("퍼플", 0xFF8B5CF6.toInt()),
}

/** 집중하는 동안 깔리는 소리 (코드로 합성) */
enum class Ambient(val label: String) {
    OFF("끄기"),
    RAIN("빗소리"),
    TICK("시계 째깍"),
    NOISE("백색소음"),
}

data class TimerSettings(
    val focus: Int = 25,
    val short: Int = 5,
    val long: Int = 15,
    val interval: Int = 4,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val overlay: Boolean = true,
    val focusColor: FocusColor = FocusColor.RED,
    val ambient: Ambient = Ambient.OFF,
    val ambientLast: Ambient = Ambient.RAIN,
    val ambientVolume: Float = 0.5f,
) {
    fun minutes(mode: Mode): Int = when (mode) {
        Mode.FOCUS -> focus
        Mode.SHORT -> short
        Mode.LONG -> long
    }
}

data class Task(
    val id: String,
    val title: String,
    val count: Int = 0,
    val done: Boolean = false,
)

data class TimerState(
    val mode: Mode = Mode.FOCUS,
    val running: Boolean = false,
    /** 이번 세션을 한 번이라도 시작했는지 (일시정지 중에도 true) */
    val started: Boolean = false,
    /** 실행 중일 때 끝나는 시각 (epoch ms) */
    val endAt: Long = 0L,
    /** 멈춰 있을 때 남은 시간 */
    val pausedRemaining: Long = 25 * 60_000L,
    /** 이번 세션의 전체 길이 (진행 막대 기준, 다이얼로 바꾼 값 포함) */
    val sessionTotal: Long = 25 * 60_000L,
    val settings: TimerSettings = TimerSettings(),
    val cycleCount: Int = 0,
    val tasks: List<Task> = emptyList(),
    val activeTaskId: String? = null,
    val statsDate: String = "",
    val statsCount: Int = 0,
    /** 날짜(YYYY-MM-DD)별 완료한 집중 수 — 잔디·연속 기록용 */
    val history: Map<String, Int> = emptyMap(),
) {
    fun durationMs(m: Mode = mode): Long = settings.minutes(m) * 60_000L

    /** 원판·강조 색 (집중은 사용자가 고른 색) */
    fun colorOf(m: Mode = mode): Int = if (m == Mode.FOCUS) settings.focusColor.argb else m.color

    /** 강조 색 위에 올릴 글자색이 어두워야 하는지 (노란색 등) */
    fun darkOnAccent(m: Mode = mode): Boolean = m == Mode.FOCUS && settings.focusColor.darkText

    fun remainingMs(now: Long = System.currentTimeMillis()): Long =
        if (running) (endAt - now).coerceAtLeast(0L) else pausedRemaining

    /** 진행 중인 세션이 있는지 (실행 중이거나, 시작 후 일시정지) */
    val active: Boolean get() = running || (started && pausedRemaining > 0)

    val activeTask: Task? get() = tasks.firstOrNull { it.id == activeTaskId }
}

fun formatTime(ms: Long): String {
    val total = ((ms + 999) / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
