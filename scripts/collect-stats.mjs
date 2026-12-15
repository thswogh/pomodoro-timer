#!/usr/bin/env node
/**
 * 다운로드 수와 레포 방문 통계를 stats/ 폴더에 쌓아 두는 스크립트.
 *
 * - stats/downloads.csv : 날짜별 설치 파일 누적 다운로드 수 (하루 한 줄씩, 같은 날 다시 돌리면 덮어씀)
 * - stats/traffic.csv   : 날짜별 페이지 조회·클론 수 (GitHub는 최근 14일치만 주므로 여기 계속 보관)
 * - stats/README.md     : 위 두 파일을 요약한 표
 *
 * 환경 변수
 *   GH_TOKEN / GITHUB_TOKEN : 릴리스 조회용 토큰 (Actions 기본 토큰이면 충분)
 *   TRAFFIC_TOKEN           : 방문 통계 조회용 토큰 (관리 권한 필요, 없으면 GH_TOKEN으로 시도 후 건너뜀)
 *   GITHUB_REPOSITORY       : owner/repo (기본값 thswogh/pomodoro-timer)
 *
 * 로컬 실행:  $env:GH_TOKEN = (gh auth token); node scripts/collect-stats.mjs
 */
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const STATS = path.join(ROOT, 'stats');
const REPO = process.env.GITHUB_REPOSITORY || 'thswogh/pomodoro-timer';
const TOKEN = process.env.GH_TOKEN || process.env.GITHUB_TOKEN || '';
const TRAFFIC_TOKEN = process.env.TRAFFIC_TOKEN || TOKEN;

const DOWNLOAD_COLS = ['date', 'tag', 'asset', 'platform', 'downloads'];
const TRAFFIC_COLS = ['date', 'views', 'unique_views', 'clones', 'unique_clones'];
const PLATFORMS = ['Windows', 'macOS', 'Android'];

/** 한국 시간 기준 오늘 날짜 (YYYY-MM-DD) */
function todayKst() {
  return new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
}

function nowKst() {
  return new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 16).replace('T', ' ');
}

function platformOf(name) {
  const n = name.toLowerCase();
  if (n.endsWith('.apk')) return 'Android';
  if (n.endsWith('.dmg') || n.includes('-mac-')) return 'macOS';
  if (n.endsWith('.exe') || n.endsWith('.msi')) return 'Windows';
  return 'Other';
}

async function gh(url, token) {
  const res = await fetch(`https://api.github.com${url}`, {
    headers: {
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
      'User-Agent': 'pomodoro-stats',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
  });
  if (!res.ok) {
    const err = new Error(`GitHub API ${res.status} ${url}`);
    err.status = res.status;
    throw err;
  }
  return res.json();
}

// ---------- CSV ----------

function cell(v) {
  const s = String(v ?? '');
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}

function parseLine(line) {
  const out = [];
  let cur = '';
  let quoted = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (quoted) {
      if (c === '"' && line[i + 1] === '"') { cur += '"'; i++; }
      else if (c === '"') quoted = false;
      else cur += c;
    } else if (c === '"') quoted = true;
    else if (c === ',') { out.push(cur); cur = ''; }
    else cur += c;
  }
  out.push(cur);
  return out;
}

async function readCsv(file, cols) {
  let text;
  try {
    text = await readFile(file, 'utf8');
  } catch {
    return [];
  }
  return text.split(/\r?\n/).slice(1).filter(Boolean).map((line) => {
    const v = parseLine(line);
    return Object.fromEntries(cols.map((c, i) => [c, v[i] ?? '']));
  });
}

async function writeCsv(file, cols, rows) {
  const body = [cols.join(','), ...rows.map((r) => cols.map((c) => cell(r[c])).join(','))].join('\n');
  await writeFile(file, body + '\n', 'utf8');
}

// ---------- 수집 ----------

async function collectDownloads(date) {
  const rows = [];
  for (let page = 1; ; page++) {
    const releases = await gh(`/repos/${REPO}/releases?per_page=100&page=${page}`, TOKEN);
    for (const r of releases) {
      for (const a of r.assets) {
        rows.push({ date, tag: r.tag_name, asset: a.name, platform: platformOf(a.name), downloads: a.download_count });
      }
    }
    if (releases.length < 100) break;
  }
  return rows;
}

/** 최근 14일 방문 통계. 권한이 없으면 null */
async function collectTraffic() {
  try {
    const [views, clones] = await Promise.all([
      gh(`/repos/${REPO}/traffic/views`, TRAFFIC_TOKEN),
      gh(`/repos/${REPO}/traffic/clones`, TRAFFIC_TOKEN),
    ]);
    const byDate = new Map();
    const day = (ts) => ts.slice(0, 10);
    const get = (d) => {
      if (!byDate.has(d)) byDate.set(d, { date: d, views: 0, unique_views: 0, clones: 0, unique_clones: 0 });
      return byDate.get(d);
    };
    for (const v of views.views) Object.assign(get(day(v.timestamp)), { views: v.count, unique_views: v.uniques });
    for (const c of clones.clones) Object.assign(get(day(c.timestamp)), { clones: c.count, unique_clones: c.uniques });
    return [...byDate.values()];
  } catch (e) {
    if (e.status === 403 || e.status === 401 || e.status === 404) {
      console.log('::notice::방문 통계 권한이 없어 건너뜁니다. (TRAFFIC_TOKEN 시크릿을 설정하면 함께 기록돼요)');
      return null;
    }
    throw e;
  }
}

// ---------- 요약 ----------

const num = (v) => Number(v) || 0;

function totalsByPlatform(rows) {
  const t = Object.fromEntries(PLATFORMS.map((p) => [p, 0]));
  for (const r of rows) t[r.platform] = (t[r.platform] ?? 0) + num(r.downloads);
  return t;
}

function sign(n) {
  return n > 0 ? `+${n}` : n < 0 ? `${n}` : '–';
}

function buildSummary(downloads, traffic) {
  const dates = [...new Set(downloads.map((r) => r.date))].sort();
  const latest = dates.at(-1);
  const prev = dates.at(-2);
  const latestRows = downloads.filter((r) => r.date === latest);
  const prevRows = downloads.filter((r) => r.date === prev);
  const now = totalsByPlatform(latestRows);
  const before = prev ? totalsByPlatform(prevRows) : null;
  const total = Object.values(now).reduce((a, b) => a + b, 0);
  const platforms = [...PLATFORMS, ...Object.keys(now).filter((p) => !PLATFORMS.includes(p))];

  const L = [];
  L.push('# 📊 다운로드 · 방문 통계');
  L.push('');
  L.push(`> 매일 GitHub Actions가 자동으로 갱신해요. 마지막 갱신: **${nowKst()} (KST)**`);
  L.push('> 다운로드 수는 사람 수가 아니라 받은 횟수예요. (같은 사람이 두 번 받으면 2)');
  L.push('');
  L.push(`## 누적 다운로드: **${total}회**`);
  L.push('');
  L.push(`| 기기 | 누적 | ${prev ? `전날(${prev}) 대비` : '전날 대비'} |`);
  L.push('|---|---:|---:|');
  for (const p of platforms) {
    L.push(`| ${p} | ${now[p] ?? 0} | ${before ? sign((now[p] ?? 0) - (before[p] ?? 0)) : '–'} |`);
  }
  L.push('');

  L.push('### 파일별');
  L.push('');
  L.push('| 버전 | 파일 | 다운로드 |');
  L.push('|---|---|---:|');
  for (const r of latestRows) L.push(`| ${r.tag} | \`${r.asset}\` | ${r.downloads} |`);
  L.push('');

  L.push('### 최근 30일 추이 (누적)');
  L.push('');
  L.push(`| 날짜 | ${platforms.join(' | ')} | 합계 |`);
  L.push(`|---|${platforms.map(() => '---:').join('|')}|---:|`);
  for (const d of dates.slice(-30).reverse()) {
    const t = totalsByPlatform(downloads.filter((r) => r.date === d));
    const sum = Object.values(t).reduce((a, b) => a + b, 0);
    L.push(`| ${d} | ${platforms.map((p) => t[p] ?? 0).join(' | ')} | ${sum} |`);
  }
  L.push('');

  L.push('## 레포 방문 (일별, UTC 기준)');
  L.push('');
  if (!traffic.length) {
    L.push('아직 기록이 없어요. `TRAFFIC_TOKEN` 시크릿을 설정하면 매일 함께 기록돼요.');
  } else {
    const sum = (k) => traffic.reduce((a, r) => a + num(r[k]), 0);
    L.push(`지금까지 기록된 페이지 조회 **${sum('views')}회**, 클론 **${sum('clones')}회**`);
    L.push('(방문자 수는 날마다 따로 세기 때문에 합치면 같은 사람이 여러 번 세질 수 있어요. 클론은 CI·봇이 대부분이에요.)');
    L.push('');
    L.push('| 날짜 | 조회 | 방문자 | 클론 | 클론(고유) |');
    L.push('|---|---:|---:|---:|---:|');
    for (const r of traffic.slice(-30).reverse()) {
      L.push(`| ${r.date} | ${r.views} | ${r.unique_views} | ${r.clones} | ${r.unique_clones} |`);
    }
  }
  L.push('');
  L.push('원본 데이터: [downloads.csv](downloads.csv) · [traffic.csv](traffic.csv)');
  return L.join('\n') + '\n';
}

// ---------- 실행 ----------

async function main() {
  await mkdir(STATS, { recursive: true });
  const date = todayKst();
  const dlFile = path.join(STATS, 'downloads.csv');
  const trFile = path.join(STATS, 'traffic.csv');

  // 다운로드: 오늘 날짜 줄만 새로 바꿔 씀
  const current = await collectDownloads(date);
  const downloads = (await readCsv(dlFile, DOWNLOAD_COLS)).filter((r) => r.date !== date).concat(current);
  downloads.sort((a, b) => a.date.localeCompare(b.date) || a.tag.localeCompare(b.tag) || a.asset.localeCompare(b.asset));
  await writeCsv(dlFile, DOWNLOAD_COLS, downloads);

  // 방문: 받은 14일치로 같은 날짜를 덮어쓰고, 그 전 기록은 그대로 보관
  const byDate = new Map((await readCsv(trFile, TRAFFIC_COLS)).map((r) => [r.date, r]));
  const fresh = await collectTraffic();
  if (fresh) for (const r of fresh) byDate.set(r.date, r);
  const traffic = [...byDate.values()].sort((a, b) => a.date.localeCompare(b.date));
  if (traffic.length) await writeCsv(trFile, TRAFFIC_COLS, traffic);

  await writeFile(path.join(STATS, 'README.md'), buildSummary(downloads, traffic), 'utf8');

  const t = totalsByPlatform(current);
  console.log(`${date} 다운로드 → ${Object.entries(t).map(([p, n]) => `${p} ${n}`).join(', ')}`);
  console.log(`방문 기록: ${fresh ? `${fresh.length}일치 갱신` : '건너뜀'} (총 ${traffic.length}일 보관)`);
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
