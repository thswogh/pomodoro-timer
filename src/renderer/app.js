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
  focusColor: 'red',
  ambient: 'off', // off | rain | tick | noise
  ambientLast: 'rain',
  ambientVolume: 0.5,
};
const MAX_MIN = 60; // 다이얼 눈금 한계

const MODE_LABEL = { focus: '집중', short: '짧은 휴식', long: '긴 휴식' };
const MODE_COLOR = { focus: '#e53b30', short: '#23a979', long: '#3a78d8' };

// 집중 모드 원판 색 (휴식 색은 모드 구분을 위해 고정)
const FOCUS_COLORS = [
  { id: 'red', name: '토마토', hex: '#e53b30' },
  { id: 'orange', name: '오렌지', hex: '#f0761c' },
  { id: 'yellow', name: '레몬', hex: '#eab308', dark: true },
  { id: 'green', name: '라임', hex: '#3fa34d' },
  { id: 'blue', name: '블루', hex: '#2f7be5' },
  { id: 'purple', name: '퍼플', hex: '#8b5cf6' },
];

const AMBIENT_LABEL = { off: '끄기', rain: '빗소리', tick: '시계 째깍', noise: '백색소음' };

const state = {
  settings: { ...DEFAULT_SETTINGS, ...store.get('settings', {}) },
  tasks: store.get('tasks', []),
  activeTaskId: store.get('activeTaskId', null),
  pinned: store.get('pinned', false),
  cycleCount: store.get('cycleCount', 0),
  stats: store.get('stats', { date: todayKey(), count: 0 }),
  history: store.get('history', null), // { 'YYYY-MM-DD': 완료한 집중 수 }
  mode: 'focus',
  running: false,
  started: false, // 이번 세션을 한 번이라도 시작했는지
  endAt: 0,
  remainingMs: 0,
  badgeLag: 0, // 토마토가 배지에 도착하기 전까지 숫자를 잠깐 늦게 보여줌
};
for (const k of ['focus', 'short', 'long']) {
  state.settings[k] = Math.min(MAX_MIN, Math.max(1, state.settings[k]));
}
if (!state.history) {
  // 기록 기능 이전 버전: 오늘 개수만 옮겨 옴
  state.history = {};
  if (state.stats.date === todayKey() && state.stats.count > 0) state.history[isoDay()] = state.stats.count;
  store.set('history', state.history);
}

function todayKey() {
  const d = new Date();
  return `${d.getFullYear()}-${d.getMonth() + 1}-${d.getDate()}`;
}

function isoDay(d = new Date()) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function focusColor() {
  return FOCUS_COLORS.find((c) => c.id === state.settings.focusColor) || FOCUS_COLORS[0];
}

function modeColor(mode = state.mode) {
  return mode === 'focus' ? focusColor().hex : MODE_COLOR[mode];
}

function applyTheme() {
  const c = focusColor();
  const root = document.documentElement.style;
  root.setProperty('--focus', c.hex);
  root.setProperty('--on-focus', c.dark ? '#1d1f22' : '#ffffff');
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
    const day = isoDay();
    state.history[day] = (state.history[day] || 0) + 1;
    store.set('history', state.history);
    setCycle(state.cycleCount + 1);
    celebrate();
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

// ---------- 집중 사운드 (코드로 합성, 외부 음원 없음) ----------
const AMBIENT_BASE = { rain: 0.9, tick: 0.55, noise: 0.8 };
const ambient = { type: null, src: null, gain: null, buffers: {}, previewTimer: null };

function pinkNoise() {
  let b0 = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, b5 = 0, b6 = 0;
  return () => {
    const w = Math.random() * 2 - 1;
    b0 = 0.99886 * b0 + w * 0.0555179;
    b1 = 0.99332 * b1 + w * 0.0750759;
    b2 = 0.969 * b2 + w * 0.153852;
    b3 = 0.8665 * b3 + w * 0.3104856;
    b4 = 0.55 * b4 + w * 0.5329522;
    b5 = -0.7616 * b5 - w * 0.016898;
    const out = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362;
    b6 = w * 0.115926;
    return out * 0.11;
  };
}

function brownNoise() {
  let last = 0;
  return () => {
    last = (last + 0.02 * (Math.random() * 2 - 1)) / 1.02;
    return last * 3.5;
  };
}

/** 반복 재생할 소리 조각을 만든다 (끊김 없이 이어지도록 노이즈 기반) */
function makeAmbientBuffer(type) {
  const sr = audioCtx.sampleRate;
  const seconds = type === 'tick' ? 2 : 12;
  const len = Math.floor(sr * seconds);
  const buf = audioCtx.createBuffer(2, len, sr);

  for (let ch = 0; ch < 2; ch++) {
    const data = buf.getChannelData(ch);
    if (type === 'tick') {
      // 째깍(높은 음) - 딱(낮은 음) 이 1초 간격으로 반복
      [
        [0, 2600],
        [1, 1900],
      ].forEach(([at, freq]) => {
        const start = Math.floor(at * sr);
        for (let i = 0; i < sr * 0.04; i++) {
          const t = i / sr;
          const env = Math.exp(-t * 160);
          const click = (Math.random() * 2 - 1) * Math.exp(-t * 900) * 0.6;
          data[start + i] += (Math.sin(2 * Math.PI * freq * t) * 0.5 + click) * env;
        }
      });
      continue;
    }
    if (type === 'noise') {
      const brown = brownNoise();
      const pink = pinkNoise();
      for (let i = 0; i < len; i++) data[i] = brown() * 0.55 + pink() * 0.25;
      continue;
    }
    // rain: 고역 노이즈(빗줄기) + 무작위 빗방울 + 느린 세기 변화
    const pink = pinkNoise();
    let hpY = 0;
    let hpX = 0;
    for (let i = 0; i < len; i++) {
      const x = pink();
      hpY = 0.985 * (hpY + x - hpX); // 낮은 웅웅거림 제거
      hpX = x;
      const swell = 0.85 + 0.15 * Math.sin((2 * Math.PI * i) / len + ch);
      data[i] = hpY * 0.75 * swell;
    }
    const drops = Math.floor(seconds * 22);
    for (let d = 0; d < drops; d++) {
      const start = Math.floor(Math.random() * (len - sr * 0.06));
      const amp = 0.04 + Math.random() * 0.22;
      const freq = 1400 + Math.random() * 3200;
      const decay = 90 + Math.random() * 160;
      for (let i = 0; i < sr * 0.05; i++) {
        const t = i / sr;
        const env = Math.exp(-t * decay);
        data[start + i] += amp * env * ((Math.random() * 2 - 1) * 0.6 + Math.sin(2 * Math.PI * freq * t) * 0.4);
      }
    }
  }
  // 클리핑 방지
  for (let ch = 0; ch < 2; ch++) {
    const data = buf.getChannelData(ch);
    for (let i = 0; i < len; i++) data[i] = Math.max(-0.95, Math.min(0.95, data[i]));
  }
  return buf;
}

function ambientLevel(type) {
  return (AMBIENT_BASE[type] || 0.7) * state.settings.ambientVolume * 0.6;
}

function playAmbient(type) {
  if (ambient.type === type) {
    if (ambient.gain) ambient.gain.gain.setTargetAtTime(ambientLevel(type), audioCtx.currentTime, 0.15);
    return;
  }
  stopAmbient();
  if (!type) return;
  unlockAudio();
  if (!audioCtx) return;
  if (!ambient.buffers[type]) ambient.buffers[type] = makeAmbientBuffer(type);
  const src = audioCtx.createBufferSource();
  src.buffer = ambient.buffers[type];
  src.loop = true;
  const gain = audioCtx.createGain();
  gain.gain.setValueAtTime(0, audioCtx.currentTime);
  gain.gain.setTargetAtTime(ambientLevel(type), audioCtx.currentTime, 0.4);
  src.connect(gain).connect(audioCtx.destination);
  src.start();
  Object.assign(ambient, { type, src, gain });
}

function stopAmbient() {
  if (!ambient.src) return;
  const { src, gain } = ambient;
  const t = audioCtx.currentTime;
  gain.gain.cancelScheduledValues(t);
  gain.gain.setTargetAtTime(0, t, 0.25);
  src.stop(t + 1.2);
  Object.assign(ambient, { type: null, src: null, gain: null });
}

/** 집중 중일 때만 집중 사운드를 튼다 (설정에서 미리 듣는 중이면 그대로 둠) */
function syncAmbient() {
  if (ambient.previewTimer) return;
  const s = state.settings.ambient;
  playAmbient(state.running && state.mode === 'focus' && s !== 'off' ? s : null);
}

function previewAmbient(type) {
  clearTimeout(ambient.previewTimer);
  ambient.previewTimer = null;
  if (type === 'off' || (state.running && state.mode === 'focus')) {
    syncAmbient();
    return;
  }
  playAmbient(type);
  ambient.previewTimer = setTimeout(() => {
    ambient.previewTimer = null;
    syncAmbient();
  }, 3500);
}

// ---------- 완료 애니메이션 ----------
let pendingCelebrate = false;

function celebrate() {
  if (document.hidden) {
    // 창이 숨어 있으면 다시 보일 때 배지만 통통 튀게
    pendingCelebrate = true;
    return;
  }
  const from = $('dial').getBoundingClientRect();
  const to = $('today').getBoundingClientRect();
  if (!from.width || !to.width) return bumpBadge();

  state.badgeLag = 1;
  const el = document.createElement('div');
  el.className = 'fly-tomato';
  el.textContent = '🍅';
  document.body.appendChild(el);

  const sx = from.left + from.width / 2;
  const sy = from.top + from.height / 2;
  const ex = to.left + 44; // 배지 안 토마토 자리
  const ey = to.top + to.height / 2;
  const at = (x, y, s, r = 0) => `translate(${x}px, ${y}px) translate(-50%, -50%) scale(${s}) rotate(${r}deg)`;
  const anim = el.animate(
    [
      { transform: at(sx, sy, 0.2), opacity: 0 },
      { transform: at(sx, sy, 2.6, -8), opacity: 1, offset: 0.16, easing: 'ease-out' },
      { transform: at(sx, sy - 6, 2.3, 6), opacity: 1, offset: 0.34, easing: 'ease-in' },
      { transform: at((sx + ex) / 2 + 30, Math.min(sy, ey) - 40, 1.4, -20), opacity: 1, offset: 0.68, easing: 'ease-in' },
      { transform: at(ex, ey, 0.6, 0), opacity: 0.9 },
    ],
    { duration: 1250, fill: 'forwards' }
  );
  // 창이 가려지면 애니메이션 이벤트가 안 올 수 있어 타이머로도 마무리
  let landed = false;
  const land = () => {
    if (landed) return;
    landed = true;
    el.remove();
    state.badgeLag = 0;
    render();
    bumpBadge();
  };
  anim.onfinish = land;
  setTimeout(land, 1400);
}

function bumpBadge() {
  const badge = $('today');
  badge.classList.remove('bump');
  void badge.offsetWidth; // 애니메이션 다시 시작
  badge.classList.add('bump');
  const plus = document.createElement('span');
  plus.className = 'plus-one';
  plus.textContent = '+1';
  badge.appendChild(plus);
  setTimeout(() => plus.remove(), 900);
}

document.addEventListener('visibilitychange', () => {
  if (!document.hidden && pendingCelebrate) {
    pendingCelebrate = false;
    setTimeout(bumpBadge, 250);
  }
});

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
  const color = modeColor();

  $('time').textContent = text;
  dial.setMinutes(minutes, color);
  document.title = state.running ? `${text} · ${MODE_LABEL[state.mode]}` : '뽀모도로';

  // 메인 프로세스(트레이·코너 위젯)로는 표시가 바뀔 때만 전송
  const active = sessionActive();
  const iconKey = `${Math.round(minutes * 2)}|${state.running}|${state.mode}|${color}`;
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
  const shown = Math.max(0, state.stats.count - state.badgeLag);
  const badge = $('today');
  if (badge.firstChild && badge.firstChild.nodeType === Node.TEXT_NODE) badge.firstChild.textContent = `오늘 🍅 ${shown}개`;
  else badge.prepend(document.createTextNode(`오늘 🍅 ${shown}개`));

  $('btnAmbient').classList.toggle('on', state.settings.ambient !== 'off');
  $('btnAmbient').title =
    state.settings.ambient === 'off'
      ? `집중 사운드 켜기 (${AMBIENT_LABEL[state.settings.ambientLast] || '빗소리'})`
      : `집중 사운드: ${AMBIENT_LABEL[state.settings.ambient]} · 눌러서 끄기`;
  syncAmbient();
  renderHistory();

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

// ---------- 기록 (잔디 · 연속 기록) ----------
const GRASS_WEEKS = 19;

function addDays(d, n) {
  const x = new Date(d);
  x.setDate(x.getDate() + n);
  return x;
}

function countOn(d) {
  return state.history[isoDay(d)] || 0;
}

function streakInfo() {
  // 오늘 아직 안 했으면 어제까지 이어진 기록을 보여줌
  let d = new Date();
  if (!countOn(d)) d = addDays(d, -1);
  let current = 0;
  while (countOn(d) > 0) {
    current++;
    d = addDays(d, -1);
  }
  let best = 0;
  let run = 0;
  let prev = null;
  for (const k of Object.keys(state.history).filter((k) => state.history[k] > 0).sort()) {
    const t = new Date(`${k}T00:00:00`).getTime();
    run = prev !== null && Math.round((t - prev) / 86400000) === 1 ? run + 1 : 1;
    best = Math.max(best, run);
    prev = t;
  }
  return { current, best: Math.max(best, current) };
}

function level(n) {
  if (n <= 0) return 0;
  if (n <= 2) return 1;
  if (n <= 4) return 2;
  if (n <= 6) return 3;
  return 4;
}

let lastHistoryKey = '';
function renderHistory() {
  const today = new Date();
  const todayIso = isoDay(today);
  const { current, best } = streakInfo();
  const key = `${todayIso}|${JSON.stringify(state.history)}|${state.badgeLag}`;

  $('streakChip').textContent = current > 0 ? `🔥${current}` : '';
  if (key === lastHistoryKey) return;
  lastHistoryKey = key;

  // 이번 주 (월요일 시작)
  const monday = addDays(today, -((today.getDay() + 6) % 7));
  let week = 0;
  for (let i = 0; i < 7; i++) week += countOn(addDays(monday, i));
  week -= state.badgeLag;
  const total = Object.values(state.history).reduce((a, b) => a + b, 0) - state.badgeLag;

  $('histStreak').textContent = `${current}일`;
  $('histBest').textContent = `${best}일`;
  $('histWeek').textContent = `${week}개`;
  $('histTotal').textContent = `${total}개`;
  $('histMessage').textContent =
    current === 0
      ? '오늘 첫 🍅를 완료하면 연속 기록이 시작돼요.'
      : countOn(today) > 0
        ? `${current}일째 이어가는 중! 내일도 하나만 해 볼까요?`
        : `오늘 하나만 하면 🔥 ${current + 1}일 연속이에요.`;

  // 잔디: 열 = 주 (월~일), 오른쪽 끝이 이번 주
  const grass = $('grass');
  const months = $('grassMonths');
  grass.innerHTML = '';
  months.innerHTML = '';
  const start = addDays(monday, -7 * (GRASS_WEEKS - 1));
  let lastMonth = -1;
  for (let w = 0; w < GRASS_WEEKS; w++) {
    const colStart = addDays(start, w * 7);
    const m = document.createElement('span');
    if (colStart.getMonth() !== lastMonth) {
      // 그 주 안에 1일이 있거나 첫 열이면 월 표시
      const hasFirst = w === 0 || [...Array(7)].some((_, i) => addDays(colStart, i).getDate() === 1);
      if (hasFirst) {
        const labelDate = w === 0 ? colStart : [...Array(7)].map((_, i) => addDays(colStart, i)).find((d) => d.getDate() === 1);
        m.textContent = `${labelDate.getMonth() + 1}월`;
        lastMonth = labelDate.getMonth();
      }
    }
    months.appendChild(m);
    for (let i = 0; i < 7; i++) {
      const d = addDays(colStart, i);
      const cell = document.createElement('i');
      const iso = isoDay(d);
      if (iso > todayIso) {
        cell.className = 'future';
      } else {
        const n = iso === todayIso ? Math.max(0, countOn(d) - state.badgeLag) : countOn(d);
        cell.className = `l${level(n)}` + (iso === todayIso ? ' is-today' : '');
        cell.title = `${d.getMonth() + 1}월 ${d.getDate()}일 · ${n ? `🍅 ${n}개` : '기록 없음'}`;
      }
      grass.appendChild(cell);
    }
  }
}

function showTab(name) {
  document.querySelectorAll('.panel-tab').forEach((b) => b.classList.toggle('active', b.dataset.tab === name));
  $('paneTasks').hidden = name !== 'tasks';
  $('paneHistory').hidden = name !== 'history';
  $('btnClearDone').hidden = name !== 'tasks';
  store.set('panelTab', name);
}
document.querySelectorAll('.panel-tab').forEach((b) => b.addEventListener('click', () => showTab(b.dataset.tab)));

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
  $('setAmbientVolume').value = state.settings.ambientVolume;
  renderSettingsChoices();
  $('settings').hidden = false;
}

function renderSettingsChoices() {
  document.querySelectorAll('#colorSwatches .swatch').forEach((b) => {
    b.classList.toggle('selected', b.dataset.color === state.settings.focusColor);
  });
  document.querySelectorAll('#ambientChoices .seg').forEach((b) => {
    b.classList.toggle('selected', b.dataset.ambient === state.settings.ambient);
  });
}

// 원판 색 견본
for (const c of FOCUS_COLORS) {
  const b = document.createElement('button');
  b.type = 'button';
  b.className = 'swatch';
  b.dataset.color = c.id;
  b.title = c.name;
  b.style.background = c.hex;
  b.addEventListener('click', () => {
    state.settings.focusColor = c.id;
    saveSettings();
    applyTheme();
    renderSettingsChoices();
    render();
  });
  $('colorSwatches').appendChild(b);
}

// 집중 사운드 선택
for (const [id, label] of Object.entries(AMBIENT_LABEL)) {
  const b = document.createElement('button');
  b.type = 'button';
  b.className = 'seg';
  b.dataset.ambient = id;
  b.textContent = label;
  b.addEventListener('click', () => {
    state.settings.ambient = id;
    if (id !== 'off') state.settings.ambientLast = id;
    saveSettings();
    renderSettingsChoices();
    previewAmbient(id);
    render();
  });
  $('ambientChoices').appendChild(b);
}
$('setAmbientVolume').addEventListener('input', (e) => {
  state.settings.ambientVolume = Number(e.target.value);
  saveSettings();
  if (ambient.type) playAmbient(ambient.type); // 음량만 갱신
});

$('btnAmbient').addEventListener('click', () => {
  const s = state.settings;
  if (s.ambient === 'off') s.ambient = s.ambientLast || 'rain';
  else {
    s.ambientLast = s.ambient;
    s.ambient = 'off';
  }
  saveSettings();
  if (s.ambient !== 'off') previewAmbient(s.ambient);
  render();
});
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
  delete state.history[isoDay()];
  store.set('history', state.history);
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
applyTheme();
showTab(store.get('panelTab', 'tasks') === 'history' ? 'history' : 'tasks');
renderTasks();
render();
if (state.pinned) setPinned(true);
setInterval(tick, 200);
