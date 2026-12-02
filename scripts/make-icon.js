// 의존성 없이 256x256 토마토 아이콘 PNG를 생성합니다.
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const SIZE = 1024; // macOS 아이콘은 512px 이상 필요
const UNIT = SIZE / 256; // 도형 좌표는 256 기준
const SS = 3; // 안티에일리어싱용 슈퍼샘플링

const RED = [255, 107, 91];
const RED_DARK = [226, 78, 66];
const GREEN = [76, 201, 160];
const WHITE = [255, 255, 255];

function inEllipse(px, py, cx, cy, rx, ry, rot) {
  const c = Math.cos(-rot), s = Math.sin(-rot);
  const dx = px - cx, dy = py - cy;
  const x = dx * c - dy * s, y = dx * s + dy * c;
  return (x * x) / (rx * rx) + (y * y) / (ry * ry) <= 1;
}

// 위에 그려지는 도형이 우선 (마지막으로 매칭된 색 사용)
function sample(x, y) {
  x /= UNIT;
  y /= UNIT;
  let color = null;
  // 몸통
  if (inEllipse(x, y, 128, 146, 100, 92, 0)) {
    color = inEllipse(x, y, 140, 160, 92, 80, 0) ? RED : RED_DARK;
  }
  // 하이라이트
  if (inEllipse(x, y, 84, 112, 18, 30, 0.6)) color = blend(color || RED, WHITE, 0.35);
  // 잎
  const leaves = [
    [128, 62, 40, 13, 0],
    [104, 66, 30, 11, 0.55],
    [152, 66, 30, 11, -0.55],
  ];
  for (const [cx, cy, rx, ry, r] of leaves) {
    if (inEllipse(x, y, cx, cy, rx, ry, r)) color = GREEN;
  }
  // 꼭지
  if (x >= 123 && x <= 133 && y >= 30 && y <= 62) color = GREEN;
  return color;
}

function blend(a, b, t) {
  return a.map((v, i) => Math.round(v + (b[i] - v) * t));
}

const raw = Buffer.alloc((SIZE * 4 + 1) * SIZE);
for (let y = 0; y < SIZE; y++) {
  raw[y * (SIZE * 4 + 1)] = 0;
  for (let x = 0; x < SIZE; x++) {
    let r = 0, g = 0, b = 0, a = 0;
    for (let sy = 0; sy < SS; sy++) {
      for (let sx = 0; sx < SS; sx++) {
        const c = sample(x + (sx + 0.5) / SS, y + (sy + 0.5) / SS);
        if (c) { r += c[0]; g += c[1]; b += c[2]; a += 1; }
      }
    }
    const o = y * (SIZE * 4 + 1) + 1 + x * 4;
    if (a > 0) {
      raw[o] = Math.round(r / a);
      raw[o + 1] = Math.round(g / a);
      raw[o + 2] = Math.round(b / a);
    }
    raw[o + 3] = Math.round((a / (SS * SS)) * 255);
  }
}

const CRC_TABLE = new Int32Array(256).map((_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c;
});
function crc32(buf) {
  let c = -1;
  for (const byte of buf) c = CRC_TABLE[(c ^ byte) & 0xff] ^ (c >>> 8);
  return (c ^ -1) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}

const ihdr = Buffer.alloc(13);
ihdr.writeUInt32BE(SIZE, 0);
ihdr.writeUInt32BE(SIZE, 4);
ihdr[8] = 8; // bit depth
ihdr[9] = 6; // RGBA
const png = Buffer.concat([
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
  chunk('IHDR', ihdr),
  chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
  chunk('IEND', Buffer.alloc(0)),
]);

const out = path.join(__dirname, '..', 'assets', 'icon.png');
fs.mkdirSync(path.dirname(out), { recursive: true });
fs.writeFileSync(out, png);
console.log('icon written:', out);
