'use strict';
// 60분 아날로그 타이머 다이얼 (메인 창과 코너 위젯에서 함께 사용)
(function () {
  const NS = 'http://www.w3.org/2000/svg';
  const C = 150; // 중심
  const DISC_R = 106; // 빨간 원판 반지름

  function el(tag, attrs, parent) {
    const e = document.createElementNS(NS, tag);
    for (const k in attrs) e.setAttribute(k, attrs[k]);
    if (parent) parent.appendChild(e);
    return e;
  }

  function polar(r, minutes) {
    const a = (minutes * 6 * Math.PI) / 180;
    return [C + r * Math.sin(a), C - r * Math.cos(a)];
  }

  // 12시 방향(0)에서 시계 방향으로 남은 분만큼의 부채꼴
  function wedgePath(min) {
    if (min <= 0.001) return '';
    if (min >= 59.999) {
      return `M${C} ${C - DISC_R} A${DISC_R} ${DISC_R} 0 1 1 ${C} ${C + DISC_R} A${DISC_R} ${DISC_R} 0 1 1 ${C} ${C - DISC_R} Z`;
    }
    const [x, y] = polar(DISC_R, min);
    const large = min > 30 ? 1 : 0;
    return `M${C} ${C} L${C} ${C - DISC_R} A${DISC_R} ${DISC_R} 0 ${large} 1 ${x.toFixed(2)} ${y.toFixed(2)} Z`;
  }

  function createDial(svg, { numbers = true } = {}) {
    svg.setAttribute('viewBox', '0 0 300 300');
    svg.innerHTML = '';

    el('rect', { x: 0, y: 0, width: 300, height: 300, rx: 30, class: 'dial-face' }, svg);
    el('circle', { cx: C, cy: C, r: DISC_R, class: 'dial-well' }, svg);
    const disc = el('path', { class: 'dial-disc' }, svg);

    const ticks = el('g', { class: 'dial-ticks' }, svg);
    for (let m = 0; m < 60; m++) {
      const major = m % 5 === 0;
      const [x1, y1] = polar(major ? 86 : 95, m);
      const [x2, y2] = polar(106, m);
      el('line', { x1, y1, x2, y2, class: major ? 'major' : 'minor' }, ticks);
    }

    if (numbers) {
      const g = el('g', { class: 'dial-nums' }, svg);
      for (let m = 0; m < 60; m += 5) {
        const [x, y] = polar(128, m);
        const t = el('text', { x, y }, g);
        t.textContent = m;
      }
      el('text', { x: 26, y: 280, class: 'dial-badge' }, svg).textContent = '60 MIN';
    }

    // 가운데 손잡이
    const knob = el('g', { class: 'dial-knob' }, svg);
    el('circle', { cx: C, cy: C + 3, r: 33, class: 'knob-shadow' }, knob);
    el('circle', { cx: C, cy: C, r: 31, class: 'knob-body' }, knob);
    el('circle', { cx: C, cy: C, r: 28, class: 'knob-grip' }, knob);
    el('circle', { cx: C, cy: C, r: 18, class: 'knob-cap' }, knob);
    const icon = el('g', { class: 'knob-icon' }, knob);
    el('path', { d: 'M144 139 L160 150 L144 161 Z', class: 'icon-play' }, icon);
    el('rect', { x: 141, y: 140, width: 6, height: 20, rx: 1.5, class: 'icon-pause' }, icon);
    el('rect', { x: 153, y: 140, width: 6, height: 20, rx: 1.5, class: 'icon-pause' }, icon);

    let lastD = null;
    return {
      knob,
      setMinutes(min, color) {
        const d = wedgePath(Math.max(0, Math.min(60, min)));
        if (d !== lastD) {
          disc.setAttribute('d', d);
          lastD = d;
        }
        if (color) disc.style.fill = color;
      },
    };
  }

  // 포인터 위치 → 다이얼의 분 값 (0~60, 소수)
  function pointerMinutes(svg, e) {
    const r = svg.getBoundingClientRect();
    const x = e.clientX - (r.left + r.width / 2);
    const y = e.clientY - (r.top + r.height / 2);
    let deg = (Math.atan2(x, -y) * 180) / Math.PI;
    if (deg < 0) deg += 360;
    return deg / 6;
  }

  window.Dial = { createDial, pointerMinutes };
})();
