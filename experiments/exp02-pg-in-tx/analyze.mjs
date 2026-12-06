// EXP-02 실행 결과 요약: 실행 폴더(runs/<시각>-<조건>/)의 원시 결과 + Prometheus 질의로 실행마다 숫자를 뽑고,
// 조건별 중앙값과 범위(최소~최대)를 results/에 쓴다.
//
//   node experiments/exp02-pg-in-tx/analyze.mjs <run 폴더>... [--out experiments/exp02-pg-in-tx/results] [--prom http://localhost:9090] [--commit <해시>] [--print]
//
// 실행마다 뽑는 것
//   k6 (k6-requests.csv.gz, k6-summary.json): 반납·주변 조회·위치 보고 지연 분포와 실패 수, 1초 넘은 요청 수, dropped_iterations
//   Prometheus (실행 시작 ~ 끝): Hikari active·pending 최대, 획득 시간 초과 수, 획득·사용 시간 max, Tomcat busy·연결 수 최대,
//                               서버가 잰 API별 최대 지연, @Async 실행기 대기열 최대, 서킷 상태(끝 시점)와 열린 시각, 거부 호출 수
//   pg_stat_activity.csv: 1초 스냅숏마다 idle in transaction 세션 수, 가장 오래된 트랜잭션 나이
//   threaddump-return+{5,20,35}s.txt: 요청 스레드(http-nio-8080-exec-*)를 스택으로 분류한 수
//   db-after.txt: 결제·대여·PG 요청 기록 상태 분포
// 원시 결과가 없거나 질의가 비면 그 칸은 비운다 (값을 만들지 않는다).
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const args = process.argv.slice(2);
const opt = (flag, def) => (args.includes(flag) ? args[args.indexOf(flag) + 1] : def);
const optIdx = new Set(['--out', '--prom', '--commit'].flatMap((f) => (args.includes(f) ? [args.indexOf(f) + 1] : [])));
const runDirs = args.filter((a, i) => !a.startsWith('--') && !optIdx.has(i));
const OUT = opt('--out', path.join(path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1')), 'results'));
const PROM = opt('--prom', 'http://localhost:9090');
const JOB = 'job="whik-api-exp"';

// ---------- 도구 ----------
function parseCsv(text) {
  const rows = [];
  let row = [], field = '', q = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) {
      if (c === '"' && text[i + 1] === '"') { field += '"'; i++; }
      else if (c === '"') q = false;
      else field += c;
    } else if (c === '"') q = true;
    else if (c === ',') { row.push(field); field = ''; }
    else if (c === '\n') { row.push(field.replace(/\r$/, '')); rows.push(row); row = []; field = ''; }
    else field += c;
  }
  if (field || row.length) { row.push(field); rows.push(row); }
  const [header, ...body] = rows;
  return body.filter((r) => r.length === header.length).map((r) => Object.fromEntries(header.map((h, i) => [h, r[i]])));
}
const quantile = (sorted, p) => (sorted.length ? sorted[Math.min(sorted.length - 1, Math.ceil(p * sorted.length) - 1)] : null);
const median = (xs) => {
  const v = xs.filter((x) => x !== null && x !== undefined && !Number.isNaN(x)).sort((a, b) => a - b);
  if (!v.length) return null;
  return v.length % 2 ? v[(v.length - 1) / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2;
};
async function prom(query, timeSec) {
  const u = `${PROM}/api/v1/query?${new URLSearchParams({ query, time: String(timeSec) })}`;
  const res = await fetch(u);
  const body = await res.json();
  if (body.status !== 'success') throw new Error(`${query}: ${JSON.stringify(body)}`);
  return body.data.result;
}
async function promScalar(query, timeSec) {
  const r = await prom(query, timeSec);
  return r.length ? Number(r[0].value[1]) : null;
}
async function promRange(query, startSec, endSec, step = 1) {
  const u = `${PROM}/api/v1/query_range?${new URLSearchParams({ query, start: String(startSec), end: String(endSec), step: String(step) })}`;
  const body = await (await fetch(u)).json();
  if (body.status !== 'success') throw new Error(`${query}: ${JSON.stringify(body)}`);
  return body.data.result;
}

// ---------- k6 ----------
function k6Stats(runDir) {
  const text = zlib.gunzipSync(fs.readFileSync(path.join(runDir, 'k6-requests.csv.gz'))).toString('utf8');
  const lines = text.split('\n');
  const header = lines[0].split(',');
  const col = (n) => header.indexOf(n);
  const [iName, iTs, iVal, iStatus, iExtra] = ['metric_name', 'timestamp', 'metric_value', 'status', 'extra_tags'].map(col);
  const by = {};
  for (let i = 1; i < lines.length; i++) {
    const l = lines[i];
    if (!l.startsWith('http_req_duration,')) continue;
    // URL에 쉼표가 없고 extra_tags는 api=xxx 하나라 단순 split으로 충분하다
    const f = l.split(',');
    const api = (f[iExtra] || '').match(/api=(\w+)/)?.[1];
    if (!api) continue;
    (by[api] ||= []).push({ t: Number(f[iTs]), ms: Number(f[iVal]), status: f[iStatus] });
  }
  const out = {};
  for (const [api, reqs] of Object.entries(by)) {
    const ok = api === 'report' ? '204' : '200';
    const d = reqs.map((r) => r.ms).sort((a, b) => a - b);
    out[api] = {
      count: reqs.length,
      failed: reqs.filter((r) => r.status !== ok).length,
      statuses: Object.fromEntries(Object.entries(reqs.reduce((m, r) => ((m[r.status] = (m[r.status] || 0) + 1), m), {})).sort()),
      over1s: reqs.filter((r) => r.ms > 1000).length,
      min: d[0], p50: quantile(d, 0.5), p95: quantile(d, 0.95), p99: quantile(d, 0.99), max: d[d.length - 1],
    };
  }
  const summary = JSON.parse(fs.readFileSync(path.join(runDir, 'k6-summary.json'), 'utf8'));
  out.droppedIterations = summary.metrics.dropped_iterations?.count ?? 0;
  out.vusMax = summary.metrics.vus?.max ?? null;
  return out;
}

// ---------- Prometheus ----------
async function promStats(meta) {
  const start = Math.floor(meta.startMs / 1000);
  const end = Math.ceil(meta.endMs / 1000) + 5;
  const w = `${end - start}s`;
  const mx = (m) => promScalar(`max(max_over_time(${m}[${w}]))`, end);
  const r = {};
  r.hikariActiveMax = await mx(`hikaricp_connections_active{${JOB}}`);
  r.hikariPendingMax = await mx(`hikaricp_connections_pending{${JOB}}`);
  // 실험 앱은 실행마다 새로 뜨므로 끝 시점 누적값 = 이번 실행의 시간 초과 수
  r.hikariTimeouts = await mx(`hikaricp_connections_timeout_total{${JOB}}`);
  r.hikariAcquireMaxMs = await mx(`hikaricp_connections_acquire_max_milliseconds{${JOB}}`);
  r.hikariUsageMaxMs = await mx(`hikaricp_connections_usage_max_milliseconds{${JOB}}`);
  r.tomcatBusyMax = await mx(`tomcat_threads_busy{${JOB}}`);
  r.tomcatConnectionsMax = await mx(`tomcat_connections_current{${JOB}}`);
  r.serverMaxMs = {};
  for (const [api, uri] of [['nearby', '/api/v1/devices/nearby'], ['report', '/api/v1/devices/{deviceId}/reports'], ['return', '/experiments/rentals/{rentalId}/return']]) {
    r.serverMaxMs[api] = await mx(`http_server_requests_max_milliseconds{${JOB}, uri="${uri}"}`);
  }
  r.pgClientMaxMs = await mx(`http_client_requests_max_milliseconds{${JOB}}`);
  r.asyncQueueMax = await mx(`executor_queued_tasks{${JOB}, name="applicationTaskExecutor"}`);
  r.asyncActiveMax = await mx(`executor_active_threads{${JOB}, name="applicationTaskExecutor"}`);
  r.cbNotPermitted = await mx(`resilience4j_circuitbreaker_not_permitted_calls_total{${JOB}, name="toss-payments"}`);
  const states = await prom(`resilience4j_circuitbreaker_state{${JOB}, name="toss-payments"} == 1`, end);
  r.cbStateEnd = states.map((s) => s.metric.state).join('|') || null;
  const openSeries = await promRange(`resilience4j_circuitbreaker_state{${JOB}, name="toss-payments", state="open"}`, start, end);
  const firstOpen = openSeries[0]?.values.find(([, v]) => v === '1');
  r.cbOpenedAtSecFromReturn = firstOpen ? Math.round(firstOpen[0] - meta.returnAtMs / 1000) : null;
  return r;
}

// ---------- pg_stat_activity ----------
function pgActivity(runDir, meta) {
  const rows = parseCsv(fs.readFileSync(path.join(runDir, 'pg_stat_activity.csv'), 'utf8'));
  const samples = {};
  for (const r of rows) (samples[r.sampled_at] ||= []).push(r);
  let idleInTxMax = 0, idleInTxSeconds = 0, activeMax = 0, sessionsMax = 0, longestTxS = 0, longestTxQuery = null, idleInTxQueries = {};
  for (const [, ss] of Object.entries(samples)) {
    const app = ss.filter((s) => s.application_name === 'whik-api-exp');
    const iit = app.filter((s) => s.state.startsWith('idle in transaction'));
    idleInTxMax = Math.max(idleInTxMax, iit.length);
    if (iit.length) idleInTxSeconds++;
    for (const s of iit) idleInTxQueries[s.query.slice(0, 40)] = (idleInTxQueries[s.query.slice(0, 40)] || 0) + 1;
    activeMax = Math.max(activeMax, app.filter((s) => s.state === 'active').length);
    sessionsMax = Math.max(sessionsMax, app.length);
    for (const s of app) {
      const age = Number(s.xact_age_s);
      if (s.xact_age_s && age > longestTxS) { longestTxS = age; longestTxQuery = `${s.state}: ${s.query.slice(0, 60)}`; }
    }
  }
  return { samples: Object.keys(samples).length, idleInTxMax, idleInTxSeconds, activeMax, sessionsMax, longestTxS, longestTxQuery, idleInTxLastQueries: idleInTxQueries };
}

// ---------- 스레드 덤프 ----------
function classifyThreads(file) {
  if (!fs.existsSync(file)) return null;
  const text = fs.readFileSync(file, 'utf8');
  const blocks = text.split(/\n(?=")/).filter((b) => b.startsWith('"'));
  const c = { total: 0, hikariWait: 0, hikariWaitHoldingSuspended: 0, pgSocketRead: 0, dbRunning: 0, idle: 0, otherRunnable: 0, otherWaiting: 0, asyncPgSocketRead: 0 };
  for (const b of blocks) {
    const name = b.slice(1, b.indexOf('"', 1));
    const isPg = /feign\./.test(b) && /(NioSocketImpl\.(timedRead|implRead|read)|SocketInputStream|socketRead|SocketDispatcher\.read)/.test(b);
    if (/^task-\d+/.test(name) && isPg) c.asyncPgSocketRead++;
    if (!/^http-nio-8080-exec-/.test(name)) continue;
    c.total++;
    if (/ConcurrentBag\.borrow/.test(b)) {
      c.hikariWait++;
      if (/SuspendingAfterCommitPaymentListener/.test(b)) c.hikariWaitHoldingSuspended++;
    } else if (isPg) c.pgSocketRead++;
    else if (/TaskQueue\.(take|poll)/.test(b)) c.idle++;
    else if (/Thread\.State: RUNNABLE/.test(b) && /at org\.(postgresql|hibernate)\./.test(b)) c.dbRunning++;
    else if (/Thread\.State: RUNNABLE/.test(b)) c.otherRunnable++;
    else c.otherWaiting++;
  }
  return c;
}
function threadDumps(runDir, meta) {
  const log = fs.existsSync(path.join(runDir, 'run.log')) ? fs.readFileSync(path.join(runDir, 'run.log'), 'utf8') : '';
  const out = {};
  for (const t of [5, 20, 35]) {
    const c = classifyThreads(path.join(runDir, `threaddump-return+${t}s.txt`));
    if (!c) continue;
    const at = log.match(new RegExp(`(\\S+) threaddump return\\+${t}s 완료`))?.[1] || log.match(new RegExp(`(\\S+) threaddump return\\+${t}s$`, 'm'))?.[1];
    c.actualOffsetSec = at ? Math.round((Date.parse(at) - meta.returnAtMs) / 100) / 10 : null;
    out[`+${t}s`] = c;
  }
  return out;
}

// ---------- 끝난 뒤 DB ----------
function dbAfter(runDir) {
  const text = fs.readFileSync(path.join(runDir, 'db-after.txt'), 'utf8');
  const sections = text.split(/^# /m).filter(Boolean);
  const parse = (s) =>
    Object.fromEntries(
      s.split('\n').filter((l) => /\|/.test(l) && !/count\s*$/.test(l)).map((l) => {
        const cells = l.split('|').map((x) => x.trim());
        return [cells.slice(0, -1).join('/'), Number(cells[cells.length - 1])];
      }),
    );
  const [payments, rentals, pgTx] = sections.map(parse);
  return { payments, rentals, pgTx };
}

// ---------- 실행 ----------
const results = [];
for (const dir of runDirs) {
  const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'));
  const r = { runId: meta.runId, condition: meta.condition, commit: meta.commit, params: meta.params, circuitBreaker: meta.circuitBreaker, returnAtMs: meta.returnAtMs };
  r.k6 = k6Stats(dir);
  r.prom = await promStats(meta);
  r.pg = pgActivity(dir, meta);
  r.threads = threadDumps(dir, meta);
  r.db = dbAfter(dir);
  results.push(r);
  fs.writeFileSync(path.join(dir, 'analysis.json'), JSON.stringify(r, null, 2));
  console.error(`분석: ${meta.runId}`);
}

// 실행별 평평한 행 (CSV)
const flat = (r) => ({
  run: r.runId, condition: r.condition, commit: r.commit, pgDelayMs: r.params.pgDelayMs, cb: r.circuitBreaker,
  return_min_ms: r.k6.return?.min, return_p50_ms: r.k6.return?.p50, return_p95_ms: r.k6.return?.p95, return_max_ms: r.k6.return?.max, return_failed: r.k6.return?.failed,
  nearby_p50_ms: r.k6.nearby?.p50, nearby_p95_ms: r.k6.nearby?.p95, nearby_p99_ms: r.k6.nearby?.p99, nearby_max_ms: r.k6.nearby?.max, nearby_failed: r.k6.nearby?.failed, nearby_over1s: r.k6.nearby?.over1s, nearby_count: r.k6.nearby?.count,
  report_p50_ms: r.k6.report?.p50, report_p95_ms: r.k6.report?.p95, report_p99_ms: r.k6.report?.p99, report_max_ms: r.k6.report?.max, report_failed: r.k6.report?.failed, report_over1s: r.k6.report?.over1s, report_count: r.k6.report?.count,
  dropped_iterations: r.k6.droppedIterations, k6_vus_max: r.k6.vusMax,
  hikari_active_max: r.prom.hikariActiveMax, hikari_pending_max: r.prom.hikariPendingMax, hikari_timeouts: r.prom.hikariTimeouts,
  hikari_acquire_max_ms: r.prom.hikariAcquireMaxMs, hikari_usage_max_ms: r.prom.hikariUsageMaxMs,
  tomcat_busy_max: r.prom.tomcatBusyMax, tomcat_connections_max: r.prom.tomcatConnectionsMax,
  server_nearby_max_ms: r.prom.serverMaxMs.nearby, server_report_max_ms: r.prom.serverMaxMs.report, server_return_max_ms: r.prom.serverMaxMs.return,
  pg_client_max_ms: r.prom.pgClientMaxMs, async_queue_max: r.prom.asyncQueueMax, async_active_max: r.prom.asyncActiveMax,
  cb_state_end: r.prom.cbStateEnd, cb_opened_at_s: r.prom.cbOpenedAtSecFromReturn, cb_not_permitted: r.prom.cbNotPermitted,
  idle_in_tx_max: r.pg.idleInTxMax, idle_in_tx_seconds: r.pg.idleInTxSeconds, longest_tx_s: r.pg.longestTxS, pg_sessions_max: r.pg.sessionsMax,
  ...Object.fromEntries(['+5s', '+20s', '+35s'].flatMap((t) => {
    const c = r.threads[t] || {};
    const k = t.replace('+', 'td').replace('s', '');
    return [[`${k}_offset_s`, c.actualOffsetSec], [`${k}_hikari_wait`, c.hikariWait], [`${k}_hikari_wait_holding`, c.hikariWaitHoldingSuspended], [`${k}_pg_read`, c.pgSocketRead], [`${k}_db_running`, c.dbRunning], [`${k}_idle`, c.idle], [`${k}_other`, c === undefined ? undefined : (c.otherRunnable ?? 0) + (c.otherWaiting ?? 0)], [`${k}_async_pg_read`, c.asyncPgSocketRead]];
  })),
  payments: Object.entries(r.db.payments || {}).map(([k, v]) => `${k}=${v}`).join(' '),
  rentals: Object.entries(r.db.rentals || {}).map(([k, v]) => `${k}=${v}`).join(' '),
  pg_tx: Object.entries(r.db.pgTx || {}).map(([k, v]) => `${k}=${v}`).join(' '),
});
const rows = results.map(flat);
fs.mkdirSync(OUT, { recursive: true });
if (rows.length) {
  const cols = Object.keys(rows[0]);
  const esc = (v) => (v === null || v === undefined ? '' : /[",\n]/.test(String(v)) ? `"${String(v).replace(/"/g, '""')}"` : String(v));
  const csvPath = path.join(OUT, 'runs.csv');
  const existing = fs.existsSync(csvPath) ? parseCsv(fs.readFileSync(csvPath, 'utf8')) : [];
  const merged = [...existing.filter((e) => !rows.some((r) => r.run === e.run)), ...rows].sort((a, b) => a.run.localeCompare(b.run));
  fs.writeFileSync(csvPath, [cols.join(','), ...merged.map((r) => cols.map((c) => esc(r[c])).join(','))].join('\n') + '\n');
  console.error(`실행별 결과: ${csvPath} (${merged.length}행)`);
}

// ---------- 조건별 요약 (results/summary.md) ----------
// --commit <해시>를 주면 그 커밋으로 돈 실행만 묶는다 (공식 측정). 조건 이름에 PG 지연·서킷 설정이 기본값과 다르면 붙인다
const csvPath = path.join(OUT, 'runs.csv');
if (fs.existsSync(csvPath)) {
  const commit = opt('--commit', null);
  const all = parseCsv(fs.readFileSync(csvPath, 'utf8')).filter((r) => !commit || r.commit === commit);
  const label = (r) => r.condition + (Number(r.pgDelayMs) !== 25000 ? ` (PG ${Number(r.pgDelayMs) / 1000}초)` : '') + (r.cb === 'off' ? ' (서킷 끔)' : '');
  const order = ['A', 'B', 'C', 'C-NS', 'D', 'B-OSIV'];
  const groups = {};
  for (const r of all) (groups[label(r)] ||= []).push(r);
  const rank = (k) => (order.includes(k) ? order.indexOf(k) : 99);
  const keys = Object.keys(groups).sort((a, b) => rank(a) - rank(b) || a.localeCompare(b));
  const num = (v) => (v === '' || v === undefined ? null : Number(v));
  const fmtMs = (v) => (v === null ? '-' : v >= 1000 ? `${(v / 1000).toFixed(1)}s` : `${v < 10 ? v.toFixed(1) : Math.round(v)}ms`);
  const fmtN = (v) => (v === null ? '-' : Number.isInteger(v) ? String(v) : v.toFixed(1));
  const fmtS = (v) => (v === null ? '-' : `${v.toFixed(1)}s`);
  const cell = (rows, col, f = fmtN) => {
    const xs = rows.map((r) => num(r[col])).filter((x) => x !== null);
    if (!xs.length) return '-';
    const m = median(xs), lo = Math.min(...xs), hi = Math.max(...xs);
    return lo === hi ? f(m) : `${f(m)} (${f(lo)}~${f(hi)})`;
  };
  const table = (title, cols) => {
    const head = `| 조건 | n | ${cols.map((c) => c[0]).join(' | ')} |\n|---|---|${cols.map(() => '---').join('|')}|`;
    const body = keys.map((k) => `| ${k} | ${groups[k].length} | ${cols.map(([, col, f]) => cell(groups[k], col, f)).join(' | ')} |`).join('\n');
    return `### ${title}\n\n${head}\n${body}\n`;
  };
  const md = [
    '# EXP-02 조건별 요약',
    '',
    `\`analyze.mjs\`가 \`runs.csv\`에서 만든다${commit ? ` (커밋 ${commit}으로 돈 실행만)` : ''}. 칸은 **중앙값 (최소~최대)**, n은 실행 수. 지연은 k6가 잰 값(요청 전체, 본 부하 150초)이고, "서버 max"는 서버 지표(\`http.server.requests\` max)다.`,
    '',
    table('이용자가 겪는 것 (k6)', [
      ['반납 p50', 'return_p50_ms', fmtMs], ['반납 max', 'return_max_ms', fmtMs], ['반납 실패', 'return_failed'],
      ['주변 조회 p50', 'nearby_p50_ms', fmtMs], ['주변 조회 p99', 'nearby_p99_ms', fmtMs], ['주변 조회 max', 'nearby_max_ms', fmtMs], ['주변 조회 1초 초과', 'nearby_over1s'], ['주변 조회 실패', 'nearby_failed'],
      ['위치 보고 p99', 'report_p99_ms', fmtMs], ['위치 보고 max', 'report_max_ms', fmtMs], ['위치 보고 1초 초과', 'report_over1s'], ['위치 보고 실패', 'report_failed'],
      ['dropped', 'dropped_iterations'],
    ]),
    table('원인 지표 (서버·DB)', [
      ['Hikari active max', 'hikari_active_max'], ['pending max', 'hikari_pending_max'], ['획득 시간 초과', 'hikari_timeouts'], ['획득 max', 'hikari_acquire_max_ms', fmtMs], ['사용 max', 'hikari_usage_max_ms', fmtMs],
      ['Tomcat busy max', 'tomcat_busy_max'], ['Tomcat 연결 max', 'tomcat_connections_max'], ['주변 조회 서버 max', 'server_nearby_max_ms', fmtMs], ['반납 서버 max', 'server_return_max_ms', fmtMs],
      ['idle in tx max', 'idle_in_tx_max'], ['idle in tx 초', 'idle_in_tx_seconds'], ['최장 트랜잭션', 'longest_tx_s', fmtS],
      ['@Async 대기열 max', 'async_queue_max'],
    ]),
    table('요청 스레드(http-nio-8080-exec-*) 분류 (스레드 덤프, 반납 후 +5초 / +20초 / +35초. 스레드 수는 Tomcat이 필요할 때 늘려 최대 200)', ['5', '20', '35'].flatMap((t) => [
      [`+${t}s 커넥션 대기`, `td${t}_hikari_wait`], [`+${t}s 그중 보류 커넥션 쥠`, `td${t}_hikari_wait_holding`], [`+${t}s PG 응답 대기`, `td${t}_pg_read`], [`+${t}s DB 실행`, `td${t}_db_running`], [`+${t}s 유휴`, `td${t}_idle`],
    ])),
    '### 결제·서킷 (실행마다)',
    '',
    '| 실행 | 조건 | 결제 상태 | 대여 상태 | PG 요청 기록 | 서킷 끝 상태 | 서킷 열린 시각(반납 후 초) | 거부 호출 |',
    '|---|---|---|---|---|---|---|---|',
    ...keys.flatMap((k) => groups[k].map((r) => `| ${r.run} | ${k} | ${r.payments} | ${r.rentals} | ${r.pg_tx} | ${r.cb_state_end} | ${r.cb_opened_at_s || '-'} | ${r.cb_not_permitted || 0} |`)),
    '',
  ].join('\n');
  fs.writeFileSync(path.join(OUT, 'summary.md'), md);
  console.error(`조건별 요약: ${path.join(OUT, 'summary.md')}`);
}
if (args.includes('--print')) console.log(JSON.stringify(results.map(flat), null, 1));
