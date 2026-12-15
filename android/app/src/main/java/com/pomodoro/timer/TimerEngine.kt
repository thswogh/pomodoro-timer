package com.pomodoro.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 타이머의 단일 상태 저장소.
 * 화면·알림 서비스·떠 있는 다이얼·알람 리시버가 모두 이 상태를 공유한다.
 */
object TimerEngine {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(TimerState())
    val state: StateFlow<TimerState> = _state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("pomodoro", Context.MODE_PRIVATE)
        val s = load()
        _state.value = s
        if (s.running && s.endAt < now() - 60_000L) {
            // 앱이 꺼져 있는 동안 알람을 놓쳤다면 조용히 마무리
            complete(feedback = false)
        } else {
            syncAlarm(s)
        }
    }

    var overlayAsked: Boolean
        get() = prefs.getBoolean("overlayAsked", false)
        set(v) = prefs.edit().putBoolean("overlayAsked", v).apply()

    // ---------- 타이머 조작 ----------

    fun toggle() {
        if (_state.value.running) pause() else start()
    }

    fun start() {
        update { s ->
            if (s.running) return@update s
            val rem = if (s.pausedRemaining > 0) s.pausedRemaining else s.durationMs()
            s.copy(
                running = true,
                started = true,
                endAt = now() + rem,
                pausedRemaining = rem,
                sessionTotal = if (s.started) maxOf(s.sessionTotal, rem) else rem,
            )
        }
    }

    fun pause() {
        update { s -> if (!s.running) s else s.copy(running = false, pausedRemaining = s.remainingMs()) }
    }

    fun reset() {
        update { s ->
            s.copy(running = false, started = false, pausedRemaining = s.durationMs(), sessionTotal = s.durationMs())
        }
    }

    fun setMode(m: Mode) {
        update { s ->
            s.copy(
                mode = m,
                running = false,
                started = false,
                pausedRemaining = s.durationMs(m),
                sessionTotal = s.durationMs(m),
            )
        }
    }

    /** 다이얼을 돌려 남은 시간을 직접 지정 */
    fun setRemaining(ms: Long) {
        update { s ->
            val v = ms.coerceIn(0L, MAX_MINUTES * 60_000L)
            when {
                !s.running -> s.copy(pausedRemaining = v, sessionTotal = v)
                v <= 0L -> s.copy(running = false, started = false, pausedRemaining = 0L, sessionTotal = s.durationMs())
                else -> s.copy(endAt = now() + v, pausedRemaining = v, sessionTotal = v)
            }
        }
    }

    fun skip() {
        update { s ->
            val cycle = if (s.mode == Mode.LONG) 0 else s.cycleCount
            val next = nextMode(s.mode, cycle, s.settings.interval, counted = false)
            s.copy(
                cycleCount = cycle,
                mode = next,
                running = false,
                started = false,
                pausedRemaining = s.durationMs(next),
                sessionTotal = s.durationMs(next),
            )
        }
    }

    /** 세션 종료 처리. 알람 리시버나 서비스 틱에서 호출된다. */
    fun complete(feedback: Boolean) {
        var finished: Mode? = null
        val result = update { s ->
            if (!s.running || s.remainingMs() > 1500L) return@update s
            finished = s.mode
            var st = withToday(s)
            var cycle = st.cycleCount
            if (s.mode == Mode.FOCUS) {
                cycle += 1
                val day = today()
                st = st.copy(
                    statsCount = st.statsCount + 1,
                    tasks = st.tasks.map { if (it.id == st.activeTaskId) it.copy(count = it.count + 1) else it },
                    history = st.history + (day to (st.history[day] ?: 0) + 1),
                )
            } else if (s.mode == Mode.LONG) {
                cycle = 0
            }
            val next = nextMode(s.mode, cycle, s.settings.interval, counted = true)
            st.copy(
                cycleCount = cycle,
                mode = next,
                running = false,
                started = false,
                pausedRemaining = st.durationMs(next),
                sessionTotal = st.durationMs(next),
            )
        }
        val f = finished ?: return
        if (feedback) Feedback.onSessionFinished(app, f, result)
    }

    private fun nextMode(mode: Mode, cycle: Int, interval: Int, counted: Boolean): Mode = when (mode) {
        Mode.FOCUS -> if (counted && cycle > 0 && cycle % interval == 0) Mode.LONG else Mode.SHORT
        else -> Mode.FOCUS
    }

    // ---------- 할 일 ----------

    fun addTask(title: String) {
        val t = title.trim()
        if (t.isEmpty()) return
        update { s ->
            val task = Task(id = System.nanoTime().toString(36), title = t)
            s.copy(tasks = s.tasks + task, activeTaskId = s.activeTaskId ?: task.id)
        }
    }

    fun selectTask(id: String) {
        update { s ->
            val t = s.tasks.firstOrNull { it.id == id }
            if (t == null || t.done) s else s.copy(activeTaskId = if (s.activeTaskId == id) null else id)
        }
    }

    fun toggleDone(id: String) {
        update { s ->
            var active = s.activeTaskId
            val tasks = s.tasks.map {
                if (it.id != id) return@map it
                val done = !it.done
                if (done && active == id) active = null
                it.copy(done = done)
            }
            s.copy(tasks = tasks, activeTaskId = active)
        }
    }

    fun deleteTask(id: String) {
        update { s ->
            s.copy(
                tasks = s.tasks.filterNot { it.id == id },
                activeTaskId = if (s.activeTaskId == id) null else s.activeTaskId,
            )
        }
    }

    fun clearDone() {
        update { s -> s.copy(tasks = s.tasks.filterNot { it.done }) }
    }

    // ---------- 설정·기록 ----------

    fun updateSettings(transform: (TimerSettings) -> TimerSettings) {
        update { s ->
            val n = transform(s.settings)
            val clamped = n.copy(
                focus = n.focus.coerceIn(1, MAX_MINUTES),
                short = n.short.coerceIn(1, MAX_MINUTES),
                long = n.long.coerceIn(1, MAX_MINUTES),
                interval = n.interval.coerceIn(2, 12),
                ambientVolume = n.ambientVolume.coerceIn(0f, 1f),
            )
            val base = s.copy(settings = clamped)
            // 진행 중인 세션이 없으면 현재 모드 시간을 새 설정으로 맞춤
            if (!s.running && !s.started) {
                base.copy(pausedRemaining = base.durationMs(), sessionTotal = base.durationMs())
            } else {
                base
            }
        }
    }

    fun resetStats() {
        update { s -> s.copy(statsDate = today(), statsCount = 0, cycleCount = 0, history = s.history - today()) }
    }

    fun refreshDay() {
        update { withToday(it) }
    }

    // ---------- 내부 ----------

    private fun now() = System.currentTimeMillis()
    private fun today() = LocalDate.now().toString()

    private fun withToday(s: TimerState): TimerState =
        if (s.statsDate == today()) s else s.copy(statsDate = today(), statsCount = 0)

    @Synchronized
    private fun update(transform: (TimerState) -> TimerState): TimerState {
        val old = _state.value
        val new = transform(old)
        if (new == old) return new
        _state.value = new
        save(new)
        if (new.running != old.running || new.endAt != old.endAt) syncAlarm(new)
        if (new.active) TimerService.ensureRunning(app)
        return new
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        app, 1, Intent(app, AlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 화면이 꺼져 있어도 종료 시각에 깨어나도록 정확한 알람 예약 */
    private fun syncAlarm(s: TimerState) {
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent()
        if (!s.running) {
            am.cancel(pi)
            return
        }
        val exactOk = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endAt, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endAt, pi)
        }
    }

    private fun save(s: TimerState) {
        val arr = JSONArray()
        s.tasks.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("title", it.title)
                    .put("count", it.count).put("done", it.done),
            )
        }
        prefs.edit()
            .putString("mode", s.mode.name)
            .putBoolean("running", s.running)
            .putBoolean("started", s.started)
            .putLong("endAt", s.endAt)
            .putLong("pausedRemaining", s.pausedRemaining)
            .putLong("sessionTotal", s.sessionTotal)
            .putInt("focus", s.settings.focus)
            .putInt("short", s.settings.short)
            .putInt("long", s.settings.long)
            .putInt("interval", s.settings.interval)
            .putBoolean("sound", s.settings.sound)
            .putBoolean("vibrate", s.settings.vibrate)
            .putBoolean("overlay", s.settings.overlay)
            .putString("focusColor", s.settings.focusColor.name)
            .putString("ambient", s.settings.ambient.name)
            .putString("ambientLast", s.settings.ambientLast.name)
            .putFloat("ambientVolume", s.settings.ambientVolume)
            .putString("history", JSONObject(s.history as Map<*, *>).toString())
            .putInt("cycleCount", s.cycleCount)
            .putString("tasks", arr.toString())
            .putString("activeTaskId", s.activeTaskId)
            .putString("statsDate", s.statsDate)
            .putInt("statsCount", s.statsCount)
            .apply()
    }

    private fun load(): TimerState {
        val d = TimerSettings()
        val settings = TimerSettings(
            focus = prefs.getInt("focus", d.focus),
            short = prefs.getInt("short", d.short),
            long = prefs.getInt("long", d.long),
            interval = prefs.getInt("interval", d.interval),
            sound = prefs.getBoolean("sound", d.sound),
            vibrate = prefs.getBoolean("vibrate", d.vibrate),
            overlay = prefs.getBoolean("overlay", d.overlay),
            focusColor = enumPref("focusColor", d.focusColor),
            ambient = enumPref("ambient", d.ambient),
            ambientLast = enumPref("ambientLast", d.ambientLast),
            ambientVolume = prefs.getFloat("ambientVolume", d.ambientVolume),
        )
        val statsDate = prefs.getString("statsDate", "") ?: ""
        val statsCount = prefs.getInt("statsCount", 0)
        val history = runCatching {
            val o = JSONObject(prefs.getString("history", null) ?: error("none"))
            o.keys().asSequence().associateWith { o.optInt(it) }
        }.getOrElse {
            // 기록 기능 이전 버전: 오늘 개수만 옮겨 옴
            if (statsDate == today() && statsCount > 0) mapOf(today() to statsCount) else emptyMap()
        }
        val tasks = runCatching {
            val a = JSONArray(prefs.getString("tasks", "[]") ?: "[]")
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                Task(o.getString("id"), o.getString("title"), o.optInt("count"), o.optBoolean("done"))
            }
        }.getOrDefault(emptyList())
        val mode = runCatching { Mode.valueOf(prefs.getString("mode", null) ?: "FOCUS") }.getOrDefault(Mode.FOCUS)
        return withToday(
            TimerState(
                mode = mode,
                running = prefs.getBoolean("running", false),
                started = prefs.getBoolean("started", false),
                endAt = prefs.getLong("endAt", 0L),
                pausedRemaining = prefs.getLong("pausedRemaining", settings.minutes(mode) * 60_000L),
                sessionTotal = prefs.getLong("sessionTotal", settings.minutes(mode) * 60_000L),
                settings = settings,
                cycleCount = prefs.getInt("cycleCount", 0),
                tasks = tasks,
                activeTaskId = prefs.getString("activeTaskId", null),
                statsDate = statsDate,
                statsCount = statsCount,
                history = history,
            ),
        )
    }

    private inline fun <reified E : Enum<E>> enumPref(key: String, default: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, null) ?: default.name) }.getOrDefault(default)
}
