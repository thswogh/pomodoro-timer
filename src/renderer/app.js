'use strict';

// 브라우저 미리보기에서도 동작하도록 API가 없으면 빈 구현 사용
const bridge = window.api || {
  setAlwaysOnTop: async (v) => v,
  enterMini() {},
  minimize() {},
  close() {},
  notify() {},
  sendState() {},
  onCommand() {},
};

const $ = (id) => document.getElementById(id);

// ---------- 저장소 ----------
const store = {
  get(key, fallback) {
    try {
      const v = localStorage.getItem(key);
      return v === null ? fallback : JSON.parse(v);
    } catch {
      return fallback;
    }
  },
  set(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch {}
  },
};

const DEFAULT_SETTINGS = {
  focus: 25,
  short: 5,
  long: 15,
  interval: 4,
  sound: true,
  volume: 0.6,
  notify: true,
};
const MAX_MIN = 60; // 다이얼 눈금 한계

const MODE_LABEL = { focus: '집중', short: '짧은 휴식', long: '긴 휴식' };
const MODE_COLOR = { focus: '#e53b30', short: '#23a979', long: '#3a78d8' };

const state = {
  settings: { ...DEFAULT_SETTINGS, ...store.get('settings', {}) },
  tasks: store.get('tasks', []),
  activeTaskId: store.get('activeTaskId', null),
  pinned: store.get('pinned', false),
  cycleCount: store.get('cycleCount', 0),
  stats: store.get('stats', { date: todayKey(), count: 0 }),
  mode: 'focus',
  running: false,
  started: false, // 이번 세션을 한 번이라도 시작했는지
  endAt: 0,
  remainingMs: 0,
};
for (const k of ['focus', 'short', 'long']) {
  state.settings[k] = Math.min(MAX_MIN, Math.max(1, state.settings[k]));
}

function todayKey() {
  const d = new Date();
  return `${d.getFullYear()}-${d.getMonth() + 1}-${d.getDate()}`;
}

function saveTasks() {
  store.set('tasks', state.tasks);
  store.set('activeTaskId', state.activeTaskId);
}

function durationMs(mode = state.mode) {
  return state.settings[mode] * 60 * 1000;
}

function ensureToday() {
  if (state.stats.date !== todayKey()) {
    state.stats = { date: todayKey(), count: 0 };
    store.set('stats', state.stats);
  }
}

// ---------- 타이머 ----------
function setMode(mode) {
  state.mode = mode;
  state.running = false;
  state.started = false;
  state.remainingMs = durationMs(mode);
  render();
}

function start() {
  if (state.remainingMs <= 0) state.remainingMs = durationMs();
  state.endAt = Date.now() + state.remainingMs;
  state.running = true;
  state.started = true;
  unlockAudio();
  render();
}

function pause() {
  if (!state.running) return;
  state.remainingMs = Math.max(0, state.endAt - Date.now());
  state.running = false;
  render();
}

function toggle() {
  state.running ? pause() : start();
}

function reset() {
  state.running = false;
  state.started = false;
  state.remainingMs = durationMs();
  render();
}

// 다이얼을 돌려 남은 시간을 직접 지정
function setRemaining(ms) {
  state.remainingMs = Math.max(0, Math.min(MAX_MIN * 60000, ms));
  if (state.running) {
    if (state.remainingMs <= 0) {
      state.running = false;
      state.started = false;
    }
    else state.endAt = Date.now() + state.remainingMs;
  }
  render();
}

function nextMode(countedFocus) {
  if (state.mode === 'focus') {
    if (countedFocus && state.cycleCount > 0 && state.cycleCount % state.settings.interval === 0) {
      return 'long';
    }
    return 'short';
  }
  return 'focus';
}

function skip() {
  if (state.mode === 'long') setCycle(0);
  setMode(nextMode(false));
}

function setCycle(n) {
  state.cycleCount = n;
  store.set('cycleCount', n);
}

function complete() {
  const finished = state.mode;
  state.running = false;

  if (finished === 'focus') {
    ensureToday();
    state.stats.count += 1;
    store.set('stats', state.stats);
    setCycle(state.cycleCount + 1);
    const task = state.tasks.find((t) => t.id === state.activeTaskId);
    if (task) {
      task.count += 1;
      saveTasks();
      renderTasks();
    }
  } else if (finished === 'long') {
    setCycle(0);
  }

  const next = nextMode(true);
  playChime();

  if (state.settings.notify) {
    if (finished === 'focus') {
      bridge.notify(
        '집중 시간이 끝났어요 🍅',
        `${next === 'long' ? '긴 휴식' : '짧은 휴식'} ${state.settings[next]}분을 시작해 보세요.`
      );
    } else {
      bridge.notify('휴식이 끝났어요', `다시 ${state.settings.focus}분 집중해 볼까요?`);
    }
  }

  setMode(next);
}

function tick() {
  if (state.running) {
    state.remainingMs = state.endAt - Date.now();
    if (state.remainingMs <= 0) {
      state.remainingMs = 0;
      complete();
      return;
    }
  }
  renderTime();
}

// ---------- 소리 ----------
let audioCtx = null;
function unlockAudio() {
  if (!audioCtx) {
    try {
      audioCtx = new AudioContext();
    } catch {
      return;
    }
  }
  if (audioCtx.state === 'suspended') audioCtx.resume();
}

function playChime(force = false) {
  if (!state.settings.sound && !force) return;
  unlockAudio();
  if (!audioCtx) return;
  const vol = state.settings.volume;
  const now = audioCtx.currentTime;
  // 부드러운 3음 차임 (C6 - E6 - G6), 두 번 반복
  const notes = [1046.5, 1318.5, 1568.0];
  for (let rep = 0; rep < 2; rep++) {
    notes.forEach((freq, i) => {
      const t = now + rep * 0.9 + i * 0.16;
      const osc = audioCtx.createOscillator();
      const gain = audioCtx.createGain();
      osc.type = 'sine';
      osc.frequency.value = freq;
      gain.gain.setValueAtTime(0, t);
      gain.gain.linearRampToValueAtTime(0.25 * vol, t + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.0001, t + 0.9);
      osc.connect(gain).connect(audioCtx.destination);
      osc.start(t);
      osc.stop(t + 1);
    });
  }
}

// ---------- 다이얼 ----------
const dialSvg = $('dial');
const dial = window.Dial.createDial(dialSvg, { numbers: true });

dial.knob.addEventListener('click', toggle);

let dragging = false;
let lastDragMin = null;
dialSvg.addEventListener('pointerdown', (e) => {
  if (e.button !== 0 || e.target.closest('.dial-knob')) return;
  dragging = true;
  lastDragMin = null;
  dialSvg.setPointerCapture(e.pointerId);
  dialSvg.classList.add('dragging');
  applyDrag(e);
});
dialSvg.addEventListener('pointermove', (e) => {
  if (dragging) applyDrag(e);
});
const endDrag = () => {
  dragging = false;
  dialSvg.classList.remove('dragging');
};
dialSvg.addEventListener('pointerup', endDrag);
dialSvg.addEventListener('pointercancel', endDrag);

function applyDrag(e) {
  let m = Math.round(window.Dial.pointerMinutes(dialSvg, e));
  // 12시 방향을 넘어갈 때 0 ↔ 60으로 튀지 않도록 고정
  if (lastDragMin !== null) {
    if (lastDragMin > 45 && m < 15) m = 60;
    else if (lastDragMin < 15 && m > 45) m = 0;
  }
  lastDragMin = m;
  setRemaining(m * 60000);
}

// ---------- 렌더링 ----------
function fmt(ms) {
  const total = Math.ceil(Math.max(0, ms) / 1000);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

function sessionActive() {
  return state.running || (state.started && state.remainingMs > 0);
}

let lastSentKey = '';
let lastIconKey = '';
function renderTime() {
  const text = fmt(state.remainingMs);
  const minutes = state.remainingMs / 60000;
  const color = MODE_COLOR[state.mode];

  $('time').textContent = text;
  dial.setMinutes(minutes, color);
  document.title = state.running ? `${text} · ${MODE_LABEL[state.mode]}` : '뽀모도로';

  // 메인 프로세스(트레이·코너 위젯)로는 표시가 바뀔 때만 전송
  const active = sessionActive();
  const iconKey = `${Math.round(minutes * 2)}|${state.running}|${state.mode}`;
  const key = `${text}|${iconKey}|${state.pinned}|${active}`;
  if (key === lastSentKey) return;
  const iconChanged = iconKey !== lastIconKey;
  lastSentKey = key;
  lastIconKey = iconKey;

  const task = state.tasks.find((t) => t.id === state.activeTaskId);
  bridge.sendState({
    tooltip:
      `뽀모도로 · ${MODE_LABEL[state.mode]} ${text}` +
      (state.running ? '' : ' (일시정지)') +
      (task ? `\n${task.title}` : ''),
    running: state.running,
    pinned: state.pinned,
    active,
    icon: iconChanged ? trayIcon(minutes, color) : null,
    widget: {
      minutes,
      text,
      label: MODE_LABEL[state.mode],
      mode: state.mode,
      color,
      running: state.running,
      task: task ? task.title : '',
    },
  });
}

// 32x32 트레이 아이콘: 흰 원판 위에 남은 시간만큼의 부채꼴
const trayCanvas = document.createElement('canvas');
trayCanvas.width = trayCanvas.height = 32;
function trayIcon(minutes, color) {
  const c = trayCanvas.getContext('2d');
  c.clearRect(0, 0, 32, 32);
  c.beginPath();
  c.arc(16, 16, 15, 0, Math.PI * 2);
  c.fillStyle = '#1a1a1c';
  c.fill();
  c.beginPath();
  c.arc(16, 16, 12.5, 0, Math.PI * 2);
  c.fillStyle = '#f6f6f3';
  c.fill();
  const frac = Math.min(1, minutes / MAX_MIN);
  if (frac > 0) {
    c.beginPath();
    c.moveTo(16, 16);
    c.arc(16, 16, 11, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * frac);
    c.closePath();
    c.fillStyle = color;
    c.fill();
  }
  c.beginPath();
  c.arc(16, 16, 3.5, 0, Math.PI * 2);
  c.fillStyle = '#ffffff';
  c.fill();
  return trayCanvas.toDataURL('image/png');
}

function render() {
  document.body.dataset.mode = state.mode;
  document.body.classList.toggle('running', state.running);

  document.querySelectorAll('.mode-btn').forEach((b) => {
    b.classList.toggle('active', b.dataset.mode === state.mode);
  });
  $('phaseLabel').textContent = MODE_LABEL[state.mode];
  $('toggleLabel').textContent = state.running ? '일시정지' : sessionActive() ? '계속' : '시작';
  $('btnPin').classList.toggle('active', state.pinned);
  $('btnPin').title = state.pinned ? '항상 위에 표시 끄기' : '항상 위에 표시';

  ensureToday();
  $('today').textContent = `오늘 🍅 ${state.stats.count}개`;

  const dots = $('cycleDots');
  const n = state.settings.interval;
  const filled = Math.min(state.cycleCount, n);
  dots.innerHTML = '';
  for (let i = 0; i < n; i++) {
    const s = document.createElement('span');
    if (i < filled) s.className = 'on';
    dots.appendChild(s);
  }
  dots.title = `긴 휴식까지 ${Math.max(0, n - filled)}회`;

  const task = state.tasks.find((t) => t.id === state.activeTaskId);
  const ct = $('currentTask');
  ct.textContent = task ? `지금 할 일 · ${task.title}` : '아래에서 할 일을 선택하세요';
  ct.classList.toggle('has-task', !!task);

  renderTime();
}

// ---------- 할 일 ----------
const CHECK_SVG = '<svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';
const DEL_SVG = '<svg viewBox="0 0 24 24"><path d="M6 6l12 12M18 6 6 18"/></svg>';

function renderTasks() {
  const list = $('taskList');
  list.innerHTML = '';
  for (const t of state.tasks) {
    const li = document.createElement('li');
    li.className = 'task' + (t.done ? ' done' : '') + (t.id === state.activeTaskId ? ' active' : '');
    li.title = t.done ? '' : '클릭해서 지금 할 일로 선택';

    const check = document.createElement('button');
    check.className = 'check';
    check.title = t.done ? '완료 취소' : '완료';
    check.innerHTML = CHECK_SVG;
    check.addEventListener('click', (e) => {
      e.stopPropagation();
      t.done = !t.done;
      if (t.done && state.activeTaskId === t.id) state.activeTaskId = null;
      saveTasks();
      renderTasks();
      render();
    });

    const title = document.createElement('span');
    title.className = 'title';
    title.textContent = t.title;

    const count = document.createElement('span');
    count.className = 'count';
    count.textContent = `🍅 ${t.count}`;
    count.title = `완료한 뽀모도로 ${t.count}개`;

    const del = document.createElement('button');
    del.className = 'del';
    del.title = '삭제';
    del.innerHTML = DEL_SVG;
    del.addEventListener('click', (e) => {
      e.stopPropagation();
      state.tasks = state.tasks.filter((x) => x.id !== t.id);
      if (state.activeTaskId === t.id) state.activeTaskId = null;
      saveTasks();
      renderTasks();
      render();
    });

    li.append(check, title, count, del);
    li.addEventListener('click', () => {
      if (t.done) return;
      state.activeTaskId = state.activeTaskId === t.id ? null : t.id;
      saveTasks();
      renderTasks();
      render();
    });
    list.appendChild(li);
  }
  $('taskEmpty').style.display = state.tasks.length ? 'none' : 'block';
}

$('taskForm').addEventListener('submit', (e) => {
  e.preventDefault();
  const input = $('taskInput');
  const title = input.value.trim();
  if (!title) return;
  const task = {
    id: Date.now().toString(36) + Math.random().toString(36).slice(2, 6),
    title,
    count: 0,
    done: false,
  };
  state.tasks.push(task);
  if (!state.activeTaskId) state.activeTaskId = task.id;
  input.value = '';
  saveTasks();
  renderTasks();
  render();
});

$('btnClearDone').addEventListener('click', () => {
  state.tasks = state.tasks.filter((t) => !t.done);
  saveTasks();
  renderTasks();
});

// ---------- 설정 ----------
const fields = {
  focus: $('setFocus'),
  short: $('setShort'),
  long: $('setLong'),
  interval: $('setInterval'),
};

function openSettings() {
  for (const [k, el] of Object.entries(fields)) el.value = state.settings[k];
  $('setSound').checked = state.settings.sound;
  $('setVolume').value = state.settings.volume;
  $('setNotify').checked = state.settings.notify;
  $('settings').hidden = false;
}
function closeSettings() {
  $('settings').hidden = true;
}

function saveSettings() {
  store.set('settings', state.settings);
}

for (const [k, el] of Object.entries(fields)) {
  el.addEventListener('change', () => {
    const min = Number(el.min);
    const max = Number(el.max);
    let v = Math.round(Number(el.value));
    if (!Number.isFinite(v)) v = DEFAULT_SETTINGS[k];
    v = Math.min(max, Math.max(min, v));
    el.value = v;
    state.settings[k] = v;
    saveSettings();
    // 진행 중인 세션이 없으면 현재 모드 시간을 새 설정으로 맞춤
    if (!state.running && k === state.mode) state.remainingMs = durationMs();
    render();
  });
}
$('setSound').addEventListener('change', (e) => {
  state.settings.sound = e.target.checked;
  saveSettings();
});
$('setVolume').addEventListener('input', (e) => {
  state.settings.volume = Number(e.target.value);
  saveSettings();
});
$('setNotify').addEventListener('change', (e) => {
  state.settings.notify = e.target.checked;
  saveSettings();
});
$('btnTestSound').addEventListener('click', () => playChime(true));
$('btnResetStats').addEventListener('click', () => {
  state.stats = { date: todayKey(), count: 0 };
  store.set('stats', state.stats);
  setCycle(0);
  render();
});

$('btnSettings').addEventListener('click', () => {
  $('settings').hidden ? openSettings() : closeSettings();
});
$('btnSettingsClose').addEventListener('click', closeSettings);
$('settings').addEventListener('click', (e) => {
  if (e.target.id === 'settings') closeSettings();
});

// ---------- 창 제어 ----------
async function setPinned(v) {
  state.pinned = await bridge.setAlwaysOnTop(v);
  store.set('pinned', state.pinned);
  render();
}

$('btnPin').addEventListener('click', () => setPinned(!state.pinned));
$('btnMini').addEventListener('click', () => {
  closeSettings();
  bridge.enterMini();
});
$('btnMinimize').addEventListener('click', () => bridge.minimize());
$('btnClose').addEventListener('click', () => bridge.close());

$('btnToggle').addEventListener('click', toggle);
$('btnReset').addEventListener('click', reset);
$('btnSkip').addEventListener('click', skip);

document.querySelectorAll('.mode-btn').forEach((b) => {
  b.addEventListener('click', () => {
    if (b.dataset.mode !== state.mode) setMode(b.dataset.mode);
  });
});

document.addEventListener('keydown', (e) => {
  const typing =
    e.target instanceof HTMLInputElement && e.target.type !== 'checkbox' && e.target.type !== 'range';
  if (e.code === 'Space' && !typing) {
    e.preventDefault();
    toggle();
  } else if (e.key === 'Escape') {
    if (!$('settings').hidden) closeSettings();
    else if (typing) e.target.blur();
  }
});

// 버튼 클릭 후 포커스가 남아 Space가 버튼을 다시 누르지 않도록
document.addEventListener('mouseup', () => {
  if (document.activeElement instanceof HTMLButtonElement) document.activeElement.blur();
});

bridge.onCommand((cmd) => {
  if (cmd === 'toggle') toggle();
  else if (cmd === 'reset') reset();
  else if (cmd === 'skip') skip();
  else if (cmd === 'toggle-pin') setPinned(!state.pinned);
});

// ---------- 시작 ----------
state.remainingMs = durationMs();
renderTasks();
render();
if (state.pinned) setPinned(true);
setInterval(tick, 200);
