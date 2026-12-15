'use strict';

const dial = window.Dial.createDial(document.getElementById('dial'), { numbers: false });
const timeEl = document.getElementById('time');
const labelEl = document.getElementById('label');
const widgetEl = document.getElementById('widget');

dial.setMinutes(25, '#e53b30');

window.api.onWidgetState((s) => {
  dial.setMinutes(s.minutes, s.color);
  timeEl.textContent = s.text;
  labelEl.textContent = s.running ? s.label : '일시정지';
  labelEl.style.color = s.mode === 'focus' && s.running ? `color-mix(in srgb, ${s.color} 80%, white)` : '';
  document.body.dataset.mode = s.mode;
  document.body.classList.toggle('running', s.running);
  widgetEl.title = (s.task ? `${s.task}\n` : '') + '손잡이: 시작/일시정지 · 더블클릭: 크게 보기';
});

dial.knob.addEventListener('click', (e) => {
  e.stopPropagation();
  window.api.widgetCommand('toggle');
});
dial.knob.addEventListener('dblclick', (e) => e.stopPropagation());
document.getElementById('btnOpen').addEventListener('click', () => window.api.widgetCommand('open'));
widgetEl.addEventListener('dblclick', () => window.api.widgetCommand('open'));
