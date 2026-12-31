'use strict';
const $ = (id) => document.getElementById(id);

// ---------- 직접 돌려 보는 다이얼 (앱과 같은 코드) ----------
const COLORS = [
  { name: '토마토', hex: '#e53b30' },
  { name: '오렌지', hex: '#f0761c', dark: true },
  { name: '레몬', hex: '#eab308', dark: true },
  { name: '라임', hex: '#3fa34d', dark: true },
  { name: '블루', hex: '#2f7be5' },
  { name: '퍼플', hex: '#8b5cf6' },
];
const svg = $('dial');
const dial = window.Dial.createDial(svg);
const title = document.title;
let left = 25 * 60000;
let endAt = 0;
let timer = null;
let hex = COLORS[0].hex;

// 앱의 구석 위젯과 같은 작은 타이머
function makeMini(box) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  s.setAttribute('class', 'dial');
  const clock = document.createElement('span');
  clock.className = 'clock';
  box.append(s, clock);
  const d = window.Dial.createDial(s, { numbers: false });
  return {
    knob: d.knob,
    set(min, text, running) {
      d.setMinutes(min, hex);
      clock.textContent = text;
      s.classList.toggle('running', running);
    },
  };
}
const deskMini = makeMini($('deskMini'));
const follow = makeMini($('follow'));
let heroSeen = true;

function render() {
  const ms = timer ? Math.max(0, endAt - Date.now()) : left;
  const min = ms / 60000;
  const sec = Math.ceil(ms / 1000);
  dial.setMinutes(min);
  const clock = `${String(Math.floor(sec / 60)).padStart(2, '0')}:${String(sec % 60).padStart(2, '0')}`;
  const shown = Math.ceil(min);
  $('mins').textContent = `${shown || 25}분`;
  svg.setAttribute('aria-valuenow', shown);
  svg.setAttribute('aria-valuetext', `${shown}분`);
  $('run').textContent = timer ? `멈춤 ${clock}` : '시작';
  svg.classList.toggle('running', !!timer);
  deskMini.set(min || 25, min ? clock : '25:00', true);
  follow.set(min, clock, !!timer);
  $('follow').hidden = heroSeen || !timer;
  document.title = timer ? `${clock} 집중 중` : title;
  if (timer && ms <= 0) {
    stop();
    left = 25 * 60000;
    render();
    $('run').textContent = '잘했어요! 한 번 더';
  }
}
function stop() {
  if (timer) left = Math.max(0, endAt - Date.now());
  clearInterval(timer);
  timer = null;
}
function toggle() {
  if (timer) stop();
  else {
    if (left <= 0) left = 25 * 60000;
    endAt = Date.now() + left;
    timer = setInterval(render, 250);
  }
  render();
}
function setMin(m) {
  stop();
  left = Math.max(0, Math.min(60, m)) * 60000;
  render();
}

let last = null;
const drag = (e) => {
  let m = Math.round(window.Dial.pointerMinutes(svg, e));
  if (last !== null && Math.abs(m - last) > 30) m = last > 30 ? 60 : 0; // 0과 60 사이를 넘지 않게
  last = m;
  setMin(m);
};
svg.addEventListener('pointerdown', (e) => {
  if (dial.knob.contains(e.target)) return toggle();
  last = null;
  svg.setPointerCapture(e.pointerId);
  drag(e);
});
svg.addEventListener('pointermove', (e) => svg.hasPointerCapture(e.pointerId) && drag(e));
svg.addEventListener('keydown', (e) => {
  const step = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1, PageUp: 5, PageDown: -5 }[e.key];
  if (step) setMin(Math.round(left / 60000) + step);
  else if (e.key === ' ' || e.key === 'Enter') toggle();
  else return;
  e.preventDefault();
});
$('run').addEventListener('click', toggle);

for (const c of COLORS) {
  const b = document.createElement('button');
  b.type = 'button';
  b.style.setProperty('--c', c.hex);
  b.setAttribute('aria-label', c.name);
  b.setAttribute('aria-pressed', String(c === COLORS[0]));
  b.addEventListener('click', () => {
    const root = document.documentElement.style;
    root.setProperty('--disc', c.hex);
    root.setProperty('--on-disc', c.dark ? '#17181a' : '#fff');
    hex = c.hex;
    dial.setMinutes(left / 60000, c.hex);
    for (const x of $('colors').children) x.setAttribute('aria-pressed', String(x === b));
    document.querySelector('meta[name=theme-color]').content = c.hex;
    render();
  });
  $('colors').append(b);
}
render();

// 타이머를 켜고 아래로 내리면 앱처럼 화면 구석에 따라온다
new IntersectionObserver(([e]) => {
  heroSeen = e.isIntersecting;
  render();
}, { threshold: 0.25 }).observe(document.querySelector('.device'));
follow.knob.addEventListener('click', toggle);

// ---------- 방문한 기기에 맞는 다운로드 ----------
const ua = navigator.userAgent;
const os = /Android/i.test(ua) ? 'android'
  : /iPhone|iPad|iPod/i.test(ua) || (/Mac/i.test(ua) && navigator.maxTouchPoints > 1) ? 'ios'
  : /Mac/i.test(ua) ? 'mac'
  : /Windows/i.test(ua) ? 'win' : '';
const LABEL = { win: 'Windows용 무료 다운로드', mac: 'Mac용 무료 다운로드', android: '안드로이드용 무료 다운로드' };

function applyOs() {
  const link = LABEL[os] && document.querySelector(`#others [data-os="${os}"]`);
  if (link) {
    $('get').textContent = LABEL[os];
    $('get').href = link.href;
    link.hidden = true;
  } else {
    $('get').textContent = os === 'ios' ? '아이폰은 아직 없어요. PC에서 받아 주세요' : '무료로 다운로드';
    $('get').href = '#install';
  }
}
applyOs();
const mine = document.querySelector(`details[data-os="${os || 'win'}"]`);
if (mine) mine.open = true;

// 새 버전이 나오면 페이지를 고치지 않아도 최신 파일을 가리키게 함 (실패하면 기본 링크 그대로)
fetch(document.body.dataset.repo.replace('github.com', 'api.github.com/repos') + '/releases/latest')
  .then((r) => (r.ok ? r.json() : Promise.reject(r.status)))
  .then(({ assets }) => {
    const ext = { win: '.exe', mac: '.dmg', android: '.apk' };
    for (const a of document.querySelectorAll('a[data-os]')) {
      const f = assets.find((x) => x.name.endsWith(ext[a.dataset.os]));
      if (f) a.href = f.browser_download_url;
    }
    applyOs();
  })
  .catch(() => {});

// ---------- 데모 영상: 보일 때만 재생 ----------
const demo = $('demo');
if (matchMedia('(prefers-reduced-motion: reduce)').matches) demo.controls = true;
else new IntersectionObserver(([e]) => (e.isIntersecting ? demo.play().catch(() => (demo.controls = true)) : demo.pause()), { threshold: 0.4 }).observe(demo);
