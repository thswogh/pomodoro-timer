package com.pomodoro.timer.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pomodoro.timer.DialView
import com.pomodoro.timer.Feedback
import com.pomodoro.timer.Mode
import com.pomodoro.timer.R
import com.pomodoro.timer.Task
import com.pomodoro.timer.TimerEngine
import com.pomodoro.timer.TimerState
import com.pomodoro.timer.formatTime
import com.pomodoro.timer.Ambient
import com.pomodoro.timer.FocusColor
import com.pomodoro.timer.FocusSound
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import java.time.LocalDate
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private val Tnum = TextStyle(fontFeatureSettings = "tnum")

// ====================================================================
// 루트
// ====================================================================

@Composable
fun PomodoroRoot() {
    val s by TimerEngine.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    // 실행 중일 때 화면 갱신용 현재 시각
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s.running, s.endAt) {
        while (true) {
            now = System.currentTimeMillis()
            if (!s.running) break
            delay(200)
        }
    }
    val remaining = s.remainingMs(now)

    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var overlayPrompt by remember { mutableStateOf(false) }

    // Android 13+ 알림 권한
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val onToggle: () -> Unit = {
        val cur = TimerEngine.state.value
        // 처음 시작할 때 한 번, 떠 있는 다이얼 권한 안내
        if (!cur.running && cur.settings.overlay && !Settings.canDrawOverlays(ctx) && !TimerEngine.overlayAsked) {
            TimerEngine.overlayAsked = true
            overlayPrompt = true
        }
        TimerEngine.toggle()
    }

    // 집중 완료 → 토마토가 배지로 날아가고 숫자가 올라감
    val cel = remember { Celebration(s.statsCount) }
    LaunchedEffect(s.statsCount) {
        val gained = s.statsCount > cel.display
        if (!gained || fullscreen || !cel.badgeAnchor.isSpecified || !cel.dialCenter.isSpecified) {
            cel.display = s.statsCount
            if (gained) cel.bumpBadge()
            return@LaunchedEffect
        }
        cel.flying = true
        cel.fly.snapTo(0f)
        cel.fly.animateTo(1f, tween(1250, easing = LinearEasing))
        cel.flying = false
        cel.display = s.statsCount
        cel.bumpBadge()
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (fullscreen) {
            FullscreenTimer(s, remaining, onToggle, onExit = { fullscreen = false })
        } else {
            MainScreen(
                s = s,
                remaining = remaining,
                cel = cel,
                onToggle = onToggle,
                onFullscreen = { fullscreen = true },
                onSettings = { showSettings = true },
            )
        }
        if (cel.flying) FlyingTomato(cel)
    }

    if (showSettings) SettingsSheet(s, onDismiss = { showSettings = false })

    if (overlayPrompt) {
        AlertDialog(
            onDismissRequest = { overlayPrompt = false },
            containerColor = Surface1,
            title = { Text("떠 있는 미니 타이머") },
            text = {
                Text(
                    "앱을 나가도 화면 위에 작은 다이얼로 남은 시간을 보여주려면 " +
                        "'다른 앱 위에 표시' 권한이 필요해요.\n\n설정 화면에서 '뽀모도로'를 찾아 허용해 주세요.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    overlayPrompt = false
                    openOverlaySettings(ctx)
                }) { Text("허용하러 가기") }
            },
            dismissButton = {
                TextButton(onClick = { overlayPrompt = false }) { Text("나중에", color = Muted) }
            },
        )
    }
}

fun openOverlaySettings(ctx: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

// ====================================================================
// 완료 애니메이션
// ====================================================================

@Stable
private class Celebration(initial: Int) {
    /** 배지에 보이는 숫자 (토마토가 도착한 뒤에 올라감) */
    var display by mutableIntStateOf(initial)
    var badgeAnchor by mutableStateOf(Offset.Unspecified)
    var dialCenter by mutableStateOf(Offset.Unspecified)
    val fly = Animatable(0f)
    var flying by mutableStateOf(false)
    val bump = Animatable(1f)
    val plus = Animatable(1f)

    suspend fun bumpBadge() = coroutineScope {
        launch {
            plus.snapTo(0f)
            plus.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        }
        bump.animateTo(1.28f, tween(150))
        bump.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t.coerceIn(0f, 1f)

@Composable
private fun FlyingTomato(cel: Celebration) {
    val density = LocalDensity.current
    val p = cel.fly.value
    val start = cel.dialCenter
    val end = cel.badgeAnchor
    val lift = with(density) { 130.dp.toPx() }
    val side = with(density) { 40.dp.toPx() }

    // 다이얼 위에서 톡 튀어나온 뒤, 포물선을 그리며 배지로
    val pos: Offset
    val scale: Float
    val alpha: Float
    val rot: Float
    when {
        p < 0.16f -> {
            val t = p / 0.16f
            pos = start
            scale = lerp(0.2f, 2.6f, t)
            alpha = t
            rot = -8f * t
        }
        p < 0.34f -> {
            val t = (p - 0.16f) / 0.18f
            pos = Offset(start.x, start.y - 8f * t)
            scale = lerp(2.6f, 2.3f, t)
            alpha = 1f
            rot = lerp(-8f, 6f, t)
        }
        else -> {
            val t = FastOutSlowInEasing.transform((p - 0.34f) / 0.66f)
            val cx = (start.x + end.x) / 2f + side
            val cy = minOf(start.y, end.y) - lift
            val u = 1f - t
            pos = Offset(
                u * u * start.x + 2 * u * t * cx + t * t * end.x,
                u * u * start.y + 2 * u * t * cy + t * t * end.y,
            )
            scale = lerp(2.3f, 0.6f, t)
            alpha = 1f
            rot = lerp(6f, -20f, t)
        }
    }
    val half = with(density) { 20.dp.toPx() }
    Box(
        Modifier
            .offset { IntOffset((pos.x - half).toInt(), (pos.y - half).toInt()) }
            .size(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationZ = rot
                this.alpha = alpha
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("🍅", fontSize = 22.sp)
    }
}

@Composable
private fun TodayBadge(cel: Celebration, accent: Color) {
    Box {
        Text(
            "오늘 🍅 ${cel.display}개",
            fontSize = 12.sp,
            color = Muted,
            modifier = Modifier
                .graphicsLayer {
                    scaleX = cel.bump.value
                    scaleY = cel.bump.value
                }
                .clip(RoundedCornerShape(50))
                .background(Surface1)
                .onGloballyPositioned { c ->
                    val b = c.boundsInRoot()
                    cel.badgeAnchor = Offset(b.left + b.width * 0.47f, b.center.y)
                }
                .padding(horizontal = 9.dp, vertical = 3.dp),
        )
        val pv = cel.plus.value
        if (pv < 1f) {
            Text(
                "+1",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-4).dp - (14 * pv).dp)
                    .graphicsLayer { alpha = 1f - pv },
            )
        }
    }
}

// ====================================================================
// 메인 화면
// ====================================================================

@Composable
private fun MainScreen(
    s: TimerState,
    remaining: Long,
    cel: Celebration,
    onToggle: () -> Unit,
    onFullscreen: () -> Unit,
    onSettings: () -> Unit,
) {
    val accent = Color(s.colorOf())
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val dialSize = min(min(maxWidth - 48.dp, maxHeight * 0.42f), 330.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            // 헤더
            Row(
                Modifier.fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text("뽀모도로", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextC)
                Spacer(Modifier.width(8.dp))
                TodayBadge(cel, Color(s.colorOf(Mode.FOCUS)))
                Spacer(Modifier.weight(1f))
                AmbientBtn(s)
                IconBtn(R.drawable.ic_fullscreen, "전체화면 타이머", onFullscreen)
                IconBtn(R.drawable.ic_settings, "설정", onSettings)
            }

            ModeTabs(s) { TimerEngine.setMode(it) }

            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { c -> cel.dialCenter = c.boundsInRoot().center },
                contentAlignment = Alignment.Center,
            ) {
                Dial(s, remaining, dialSize, showNumbers = true, onToggle = onToggle)
            }

            // 남은 시간
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(s.mode.label, color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Text(formatTime(remaining), fontSize = 34.sp, fontWeight = FontWeight.Light, color = TextC, style = Tnum)
                Spacer(Modifier.width(10.dp))
                CycleDots(s)
            }
            val task = s.activeTask
            Text(
                if (task != null) "지금 할 일 · ${task.title}" else "아래에서 할 일을 선택하세요",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                fontSize = 13.sp,
                color = if (task != null) TextC else Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Controls(s, accent, onToggle)

            TaskPanel(s, accent, Modifier.weight(1f))
        }
    }
}

/** 집중 사운드 빠른 켜기/끄기 */
@Composable
private fun AmbientBtn(s: TimerState) {
    val on = s.settings.ambient != Ambient.OFF
    val tint = if (on) Color(s.colorOf(Mode.FOCUS)) else Faint
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (on) tint.copy(alpha = 0.14f) else Color.Transparent)
            .clickable {
                TimerEngine.updateSettings {
                    if (it.ambient == Ambient.OFF) it.copy(ambient = it.ambientLast)
                    else it.copy(ambient = Ambient.OFF, ambientLast = it.ambient)
                }
                val now = TimerEngine.state.value.settings
                if (now.ambient != Ambient.OFF) FocusSound.preview(now.ambient, now.ambientVolume)
                else FocusSound.preview(Ambient.OFF, now.ambientVolume)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_wave),
            contentDescription = if (on) "집중 사운드 끄기 (${s.settings.ambient.label})" else "집중 사운드 켜기",
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun IconBtn(icon: Int, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = desc, tint = Muted, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun ModeTabs(s: TimerState, onSelect: (Mode) -> Unit) {
    val current = s.mode
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface1)
            .padding(4.dp),
    ) {
        Mode.entries.forEach { m ->
            val sel = m == current
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (sel) Surface2 else Color.Transparent)
                    .clickable { if (!sel) onSelect(m) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    m.label,
                    fontSize = 14.sp,
                    color = if (sel) TextC else Muted,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (sel) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(0.5f)
                            .height(2.dp)
                            .background(Color(s.colorOf(m))),
                    )
                }
            }
        }
    }
}

/** 검은 테두리 + 흰 다이얼 (실물 타이머 모양) */
@Composable
private fun Dial(s: TimerState, remaining: Long, size: Dp, showNumbers: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(size * 0.155f)
    Box(
        Modifier
            .size(size)
            .shadow(18.dp, shape)
            .clip(shape)
            .background(
                Brush.linearGradient(listOf(Color(0xFF2A2B2F), Color(0xFF121214), Color(0xFF0A0A0B))),
            )
            .padding(size * 0.046f),
    ) {
        AndroidView(
            factory = { c ->
                DialView(c).apply {
                    this.showNumbers = showNumbers
                    onDrag = { m -> TimerEngine.setRemaining(m * 60_000L) }
                    contentDescription = "타이머 다이얼. 드래그해서 시간 설정, 가운데를 눌러 시작"
                }
            },
            update = { v ->
                v.onKnobTap = onToggle
                v.setState(remaining / 60_000f, s.colorOf(), s.running)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun CycleDots(s: TimerState) {
    val n = s.settings.interval
    val filled = minOf(s.cycleCount, n)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(n) { i ->
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (i < filled) Color(s.colorOf(Mode.FOCUS)) else Surface2))
        }
    }
}

@Composable
private fun Controls(s: TimerState, accent: Color, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleBtn(R.drawable.ic_reset, "리셋") { TimerEngine.reset() }
        PlayPill(s, accent, onToggle)
        CircleBtn(R.drawable.ic_skip, "건너뛰기") { TimerEngine.skip() }
    }
}

@Composable
private fun PlayPill(s: TimerState, accent: Color, onToggle: () -> Unit) {
    val label = when {
        s.running -> "일시정지"
        s.active -> "계속"
        else -> "시작"
    }
    Row(
        Modifier
            .height(50.dp)
            .widthIn(min = 140.dp)
            .shadow(10.dp, RoundedCornerShape(50), ambientColor = accent, spotColor = accent)
            .clip(RoundedCornerShape(50))
            .background(accent)
            .clickable(onClick = onToggle)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val onAccent = if (s.darkOnAccent()) Color(0xFF1D1F22) else Color.White
        Icon(
            painterResource(if (s.running) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = null,
            tint = onAccent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, color = onAccent, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

@Composable
private fun CircleBtn(icon: Int, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Surface1).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = desc, tint = Muted, modifier = Modifier.size(20.dp))
    }
}

// ====================================================================
// 할 일
// ====================================================================

@Composable
private fun TaskPanel(s: TimerState, accent: Color, modifier: Modifier) {
    var input by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf("tasks") }
    val submit = {
        TimerEngine.addTask(input)
        input = ""
    }
    val streak = remember(s.history) { streakInfo(s.history) }
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface1)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PanelTab("할 일", tab == "tasks") { tab = "tasks" }
            Spacer(Modifier.width(6.dp))
            PanelTab(
                "기록",
                tab == "history",
                badge = if (streak.current > 0) "🔥${streak.current}" else null,
            ) { tab = "history" }
            Spacer(Modifier.weight(1f))
            if (tab == "tasks") {
                Text(
                    "완료 항목 지우기",
                    fontSize = 12.sp,
                    color = Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { TimerEngine.clearDone() }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
        if (tab == "history") HistoryPane(s, streak) else TaskList(s, accent, input, { input = it }, submit)
    }
}

@Composable
private fun ColumnScope.TaskList(
    s: TimerState,
    accent: Color,
    input: String,
    onInput: (String) -> Unit,
    submit: () -> Unit,
) {
    run {
        BasicTextField(
            value = input,
            onValueChange = onInput,
            singleLine = true,
            textStyle = TextStyle(color = TextC, fontSize = 15.sp),
            cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Bg)
                .border(1.dp, BorderC, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            decorationBox = { inner ->
                Box {
                    if (input.isEmpty()) Text("할 일을 입력하고 완료를 누르세요", color = Faint, fontSize = 15.sp)
                    inner()
                }
            },
        )
        if (s.tasks.isEmpty()) {
            Text(
                "아직 할 일이 없어요. 집중할 작업을 추가해 보세요.",
                color = Faint,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp)) {
            items(s.tasks, key = { it.id }) { t ->
                TaskRow(t, t.id == s.activeTaskId, accent)
            }
        }
    }
}

@Composable
private fun PanelTab(label: String, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = if (selected) TextC else Faint)
        if (badge != null) {
            Spacer(Modifier.width(4.dp))
            Text(badge, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFF9F43))
        }
    }
}

// ====================================================================
// 기록 (잔디 · 연속 기록)
// ====================================================================

private const val GRASS_WEEKS = 19
private val MONTH_ROW = 14.dp

private data class Streak(val current: Int, val best: Int)

private fun streakInfo(h: Map<String, Int>): Streak {
    fun on(d: LocalDate) = (h[d.toString()] ?: 0) > 0
    var d = LocalDate.now()
    if (!on(d)) d = d.minusDays(1) // 오늘 아직 안 했으면 어제까지 이어진 기록
    var current = 0
    while (on(d)) {
        current++
        d = d.minusDays(1)
    }
    var best = 0
    var run = 0
    var prev: LocalDate? = null
    for (k in h.filterValues { it > 0 }.keys.sorted()) {
        val day = runCatching { LocalDate.parse(k) }.getOrNull() ?: continue
        run = if (prev != null && prev.plusDays(1) == day) run + 1 else 1
        best = maxOf(best, run)
        prev = day
    }
    return Streak(current, maxOf(best, current))
}

private fun grassLevel(n: Int) = when {
    n <= 0 -> 0
    n <= 2 -> 1
    n <= 4 -> 2
    n <= 6 -> 3
    else -> 4
}

@Composable
private fun HistoryPane(s: TimerState, streak: Streak) {
    val focus = Color(s.colorOf(Mode.FOCUS))
    val today = LocalDate.now()
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val week = (0..6).sumOf { s.history[monday.plusDays(it.toLong()).toString()] ?: 0 }
    val total = s.history.values.sum()
    var picked by remember { mutableStateOf<LocalDate?>(null) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatBox("${streak.current}일", "🔥 연속", Modifier.weight(1f))
            StatBox("${streak.best}일", "최고 연속", Modifier.weight(1f))
            StatBox("${week}개", "이번 주", Modifier.weight(1f))
            StatBox("${total}개", "전체", Modifier.weight(1f))
        }

        // 잔디: 열 = 주 (월~일), 오른쪽 끝이 이번 주
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            val labelW = 16.dp
            val gap = 3.dp
            val cell = minOf(((maxWidth - labelW - gap * GRASS_WEEKS) / GRASS_WEEKS), 16.dp)
            val start = monday.minusWeeks((GRASS_WEEKS - 1).toLong())
            Row(Modifier.align(Alignment.Center)) {
                Column(
                    Modifier.width(labelW).padding(top = MONTH_ROW + gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    listOf("월", "", "수", "", "금", "", "").forEach {
                        Box(Modifier.height(cell), contentAlignment = Alignment.CenterStart) {
                            Text(it, fontSize = 9.sp, color = Faint)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    var lastMonth = -1
                    for (w in 0 until GRASS_WEEKS) {
                        val colStart = start.plusWeeks(w.toLong())
                        val days = (0..6).map { colStart.plusDays(it.toLong()) }
                        val first = days.firstOrNull { it.dayOfMonth == 1 } ?: if (w == 0) colStart else null
                        val monthLabel = if (first != null && first.monthValue != lastMonth) {
                            lastMonth = first.monthValue
                            "${first.monthValue}월"
                        } else {
                            ""
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                            Box(Modifier.width(cell).height(MONTH_ROW), contentAlignment = Alignment.BottomStart) {
                                Text(
                                    monthLabel,
                                    fontSize = 9.sp,
                                    lineHeight = 10.sp,
                                    color = Faint,
                                    softWrap = false,
                                    maxLines = 1,
                                    modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                                )
                            }
                            days.forEach { d ->
                                val n = s.history[d.toString()] ?: 0
                                val color = when (grassLevel(n)) {
                                    0 -> Surface2
                                    1 -> focus.copy(alpha = 0.32f).compositeOver(Surface2)
                                    2 -> focus.copy(alpha = 0.55f).compositeOver(Surface2)
                                    3 -> focus.copy(alpha = 0.78f).compositeOver(Surface2)
                                    else -> focus
                                }
                                Box(
                                    Modifier
                                        .size(cell)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(if (d > today) Color.Transparent else color)
                                        .then(
                                            if (d == today) Modifier.border(1.5.dp, TextC, RoundedCornerShape(3.dp))
                                            else Modifier,
                                        )
                                        .then(if (d <= today) Modifier.clickable { picked = d } else Modifier),
                                )
                            }
                        }
                    }
                }
            }
        }

        val msg = picked?.let { d ->
            val n = s.history[d.toString()] ?: 0
            "${d.monthValue}월 ${d.dayOfMonth}일 · " + if (n > 0) "🍅 ${n}개" else "기록 없음"
        } ?: when {
            streak.current == 0 -> "오늘 첫 🍅를 완료하면 연속 기록이 시작돼요."
            (s.history[today.toString()] ?: 0) > 0 -> "${streak.current}일째 이어가는 중! 내일도 하나만 해 볼까요?"
            else -> "오늘 하나만 하면 🔥 ${streak.current + 1}일 연속이에요."
        }
        Text(
            msg,
            color = Muted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        )
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Bg)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = TextC, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, style = Tnum)
        Text(label, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun TaskRow(t: Task, active: Boolean, accent: Color) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(shape)
            .then(
                if (active) Modifier.background(accent.copy(alpha = 0.1f)).border(1.dp, accent.copy(alpha = 0.6f), shape)
                else Modifier,
            )
            .clickable { TimerEngine.selectTask(t.id) }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable { TimerEngine.toggleDone(t.id) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .then(if (t.done) Modifier.background(ShortGreen) else Modifier.border(1.5.dp, Faint, CircleShape)),
                contentAlignment = Alignment.Center,
            ) {
                if (t.done) {
                    Icon(painterResource(R.drawable.ic_check), "완료됨", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            t.title,
            modifier = Modifier.weight(1f),
            color = if (t.done) Faint else TextC,
            textDecoration = if (t.done) TextDecoration.LineThrough else TextDecoration.None,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("🍅 ${t.count}", fontSize = 12.sp, color = Muted)
        Box(
            Modifier.size(34.dp).clip(CircleShape).clickable { TimerEngine.deleteTask(t.id) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_close), "삭제", tint = Faint, modifier = Modifier.size(16.dp))
        }
    }
}

// ====================================================================
// 전체화면 타이머 (책상에 세워두고 실물 타이머처럼)
// ====================================================================

@Composable
private fun FullscreenTimer(s: TimerState, remaining: Long, onToggle: () -> Unit, onExit: () -> Unit) {
    val view = LocalView.current
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val window = ctx.findActivity()?.window
        val ctl = window?.let { WindowCompat.getInsetsController(it, view) }
        ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            view.keepScreenOn = false
            ctl?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(onBack = onExit)

    val accent = Color(s.colorOf())
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        val dialSize = if (landscape) min(maxHeight * 0.84f, maxWidth * 0.5f) else min(maxWidth * 0.88f, maxHeight * 0.58f)

        val info: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.mode.label, color = accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    formatTime(remaining),
                    color = Color.White,
                    fontSize = 68.sp,
                    fontWeight = FontWeight.Light,
                    style = Tnum,
                )
                s.activeTask?.let {
                    Text(it.title, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(20.dp))
                PlayPill(s, accent, onToggle)
            }
        }

        if (landscape) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dial(s, remaining, dialSize, showNumbers = true, onToggle = onToggle)
                Spacer(Modifier.width(48.dp))
                info()
            }
        } else {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Dial(s, remaining, dialSize, showNumbers = true, onToggle = onToggle)
                Spacer(Modifier.height(36.dp))
                info()
            }
        }

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(20.dp)
                .size(46.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onExit),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_close), "전체화면 닫기", tint = Muted, modifier = Modifier.size(22.dp))
        }
    }
}

// ====================================================================
// 설정
// ====================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(s: TimerState, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val accent = Color(s.colorOf())
    var showLicenses by remember { mutableStateOf(false) }

    // 권한 화면에서 돌아왔을 때 다시 확인
    val lifecycleOwner = LocalLifecycleOwner.current
    var canDraw by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) canDraw = Settings.canDrawOverlays(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Surface1,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
        ) {
            Text("설정", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextC)

            SectionTitle("기본 시간 (분)")
            Stepper("집중", s.settings.focus, 1..60) { v -> TimerEngine.updateSettings { it.copy(focus = v) } }
            Stepper("짧은 휴식", s.settings.short, 1..60) { v -> TimerEngine.updateSettings { it.copy(short = v) } }
            Stepper("긴 휴식", s.settings.long, 1..60) { v -> TimerEngine.updateSettings { it.copy(long = v) } }
            Stepper("긴 휴식 주기 (집중 횟수)", s.settings.interval, 2..12) { v ->
                TimerEngine.updateSettings { it.copy(interval = v) }
            }

            SectionTitle("끝났을 때 알림")
            SwitchRow("알림음", s.settings.sound, accent) { on -> TimerEngine.updateSettings { it.copy(sound = on) } }
            SwitchRow("진동", s.settings.vibrate, accent) { on -> TimerEngine.updateSettings { it.copy(vibrate = on) } }
            Text(
                "미리 듣기",
                color = accent,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { Feedback.alert(ctx, s.settings, forceSound = true) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            )

            SectionTitle("원판 색 (집중)")
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FocusColor.entries.forEach { c ->
                    val sel = c == s.settings.focusColor
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .then(if (sel) Modifier.border(2.dp, TextC, CircleShape) else Modifier)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Color(c.argb))
                            .clickable { TimerEngine.updateSettings { it.copy(focusColor = c) } }
                            .semantics { contentDescription = c.label + if (sel) " (선택됨)" else "" },
                    )
                }
            }
            Text("휴식 시간은 구분하기 쉽도록 초록·파랑으로 유지돼요.", color = Faint, fontSize = 12.sp)

            SectionTitle("집중 사운드")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Bg)
                    .padding(3.dp),
            ) {
                Ambient.entries.forEach { a ->
                    val sel = a == s.settings.ambient
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) Surface2 else Color.Transparent)
                            .clickable {
                                TimerEngine.updateSettings {
                                    it.copy(ambient = a, ambientLast = if (a != Ambient.OFF) a else it.ambientLast)
                                }
                                FocusSound.preview(a, s.settings.ambientVolume)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            a.label,
                            fontSize = 13.sp,
                            color = if (sel) TextC else Muted,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("사운드 음량", color = TextC, fontSize = 15.sp)
                Spacer(Modifier.width(16.dp))
                Slider(
                    value = s.settings.ambientVolume,
                    onValueChange = { v -> TimerEngine.updateSettings { it.copy(ambientVolume = v) } },
                    onValueChangeFinished = {
                        val st = TimerEngine.state.value.settings
                        if (!TimerEngine.state.value.running && st.ambient != Ambient.OFF) {
                            FocusSound.preview(st.ambient, st.ambientVolume)
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Surface2,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                "집중 시간이 도는 동안에만 재생돼요. 위쪽 물결 버튼으로 바로 켜고 끌 수 있어요.",
                color = Faint,
                fontSize = 12.sp,
            )

            SectionTitle("앱 밖에서 보기")
            SwitchRow("떠 있는 미니 다이얼", s.settings.overlay, accent) { on ->
                TimerEngine.updateSettings { it.copy(overlay = on) }
                if (on && !canDraw) openOverlaySettings(ctx)
            }
            if (s.settings.overlay && !canDraw) {
                Text(
                    "⚠ '다른 앱 위에 표시' 권한이 꺼져 있어요. 여기를 눌러 허용해 주세요.",
                    color = Color(0xFFFF8A7A),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { openOverlaySettings(ctx) }
                        .padding(vertical = 8.dp),
                )
            }
            Text(
                "타이머가 도는 동안 홈 화면이나 다른 앱으로 나가면 작은 다이얼이 떠요. " +
                    "끌어서 옮기고, 아래 모서리를 끌어 크기를 바꿔요. X를 누르거나 화면 아래 X로 끌면 닫혀요. " +
                    "누르면 앱이 열리고, 알림창에서도 남은 시간을 볼 수 있어요.",
                color = Faint,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp),
            )

            SectionTitle("사용법")
            Text(
                "• 다이얼을 드래그해서 시간을 맞추고, 가운데 손잡이를 누르면 시작/일시정지\n" +
                    "• 오른쪽 위 전체화면 버튼: 화면이 꺼지지 않는 전체화면 타이머\n" +
                    "• 할 일을 선택해 두면 끝낸 뽀모도로가 그 작업에 🍅로 기록돼요",
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )

            Spacer(Modifier.height(16.dp))
            Text(
                "오늘 기록 초기화",
                color = Color(0xFFFF6B6B),
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { TimerEngine.resetStats() }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            )

            SectionTitle("정보")
            Text(
                "오픈소스 라이선스",
                color = TextC,
                fontSize = 15.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showLicenses = true }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            )
            Text(
                "Pomodoro® 는 Francesco Cirillo의 등록 상표이며, 이 앱은 그와 관련이 없는 독립 프로젝트예요.",
                color = Faint,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    if (showLicenses) LicensesDialog(onDismiss = { showLicenses = false })
}

/** 앱에 포함된 오픈소스 라이브러리와 라이선스 전문 */
private val OPEN_SOURCE_LIBS = listOf(
    "AndroidX Core" to "© The Android Open Source Project",
    "AndroidX Activity" to "© The Android Open Source Project",
    "AndroidX Lifecycle" to "© The Android Open Source Project",
    "Jetpack Compose (UI · Material 3)" to "© The Android Open Source Project",
    "Kotlin 표준 라이브러리" to "© JetBrains s.r.o. and Kotlin Programming Language contributors",
    "Kotlin Coroutines" to "© JetBrains s.r.o. and Kotlin Programming Language contributors",
)

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val apache = remember {
        runCatching {
            ctx.resources.openRawResource(R.raw.apache_license_2_0).bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Surface1)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "오픈소스 라이선스",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextC,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "닫기", tint = Muted)
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
            ) {
                SectionTitle("이 앱")
                Text(
                    "뽀모도로 타이머 © 2026 thswogh\nMIT 라이선스로 배포돼요.\ngithub.com/thswogh/pomodoro-timer",
                    color = TextC,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )

                SectionTitle("포함된 라이브러리 (Apache License 2.0)")
                OPEN_SOURCE_LIBS.forEach { (name, owner) ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(name, color = TextC, fontSize = 14.sp)
                        Text(owner, color = Faint, fontSize = 12.sp)
                    }
                }

                SectionTitle("Apache License 2.0 전문")
                Text(apache, color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 22.dp, bottom = 6.dp),
    )
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = TextC, fontSize = 15.sp)
        StepBtn("−", enabled = value > range.first) { onChange(value - 1) }
        Text(
            value.toString(),
            modifier = Modifier.width(48.dp),
            textAlign = TextAlign.Center,
            color = TextC,
            fontSize = 17.sp,
            style = Tnum,
        )
        StepBtn("+", enabled = value < range.last) { onChange(value + 1) }
    }
}

@Composable
private fun StepBtn(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Surface2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = if (enabled) TextC else Faint, fontSize = 20.sp)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = TextC, fontSize = 15.sp)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = accent,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = Surface2,
                uncheckedThumbColor = Muted,
                uncheckedBorderColor = BorderC,
            ),
        )
    }
}
