// EXP-02 실행의 JVM 메모리·GC 지표를 반납 시각 기준 구간별로 뽑는다 (DIAG-02, 메모리 분석 가이드 1장 "누수 vs 과다 사용").
//
//   node experiments/exp02-pg-in-tx/memory-metrics.mjs <run 폴더>... [--prom http://localhost:9090] [--json]
//
// 구간 (반납 시각 기준 초): 반납 전 [-30, 0), 고갈 [0, 56), 회복 뒤 [60, 120). 고갈 구간은 EXP-02 A의 Hikari pending > 0 구간(반납 후 1~56초)이다.
// Prometheus(1초 수집)에서 query_range(step 1s)로 받아 구간마다 최대·평균·증가량을 계산한다. 지표 카운터는 앱 기동부터 누적이다.
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const opt = (f, d) => (args.includes(f) ? args[args.indexOf(f) + 1] : d);
const PROM = opt('--prom', 'http://localhost:9090');
const runs = args.filter((a, i) => !a.startsWith('--') && args[i - 1] !== '--prom');
if (runs.length === 0) {
  console.error('사용법: node memory-metrics.mjs <run 폴더>... [--prom URL] [--json]');
  process.exit(2);
}
const WINDOWS = { before: [-30, 0], stall: [0, 56], after: [60, 120] };
const MB = 1024 * 1024;

async function range(query, startS, endS) {
  const u = new URL('/api/v1/query_range', PROM);
  u.search = new URLSearchParams({ query, start: String(startS), end: String(endS), step: '1' });
  const j = await (await fetch(u)).json();
  if (j.status !== 'success') throw new Error(`${query}: ${j.error}`);
  // 시계열이 여러 개면 시각별로 더한다 (질의에서 sum으로 묶는 것이 원칙)
  const byT = new Map();
  for (const r of j.data.result) for (const [t, v] of r.values) byT.set(Number(t), (byT.get(Number(t)) || 0) + Number(v));
  return [...byT.entries()].sort((a, b) => a[0] - b[0]);
}
const within = (pts, t0, t1) => pts.filter(([t]) => t >= t0 && t < t1).map(([, v]) => v);
const max = (xs) => (xs.length ? Math.max(...xs) : null);
const mean = (xs) => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null);
const last = (xs) => (xs.length ? xs[xs.length - 1] : null);
const first = (xs) => (xs.length ? xs[0] : null);
const delta = (xs) => (xs.length ? last(xs) - first(xs) : null);
const r1 = (x, d = 1) => (x == null ? null : Math.round(x * 10 ** d) / 10 ** d);

const SEL = 'job="whik-api-exp"';
const Q = {
  heapUsed: `sum(jvm_memory_used_bytes{${SEL}, area="heap"})`,
  oldUsed: `sum(jvm_memory_used_bytes{${SEL}, id="G1 Old Gen"})`,
  oldAfterGc: `sum(jvm_memory_used_after_last_gc_bytes{${SEL}, id="G1 Old Gen"})`,
  liveData: `sum(jvm_gc_live_data_size_bytes{${SEL}})`,
  heapCommitted: `sum(jvm_memory_committed_bytes{${SEL}, area="heap"})`,
  allocated: `sum(jvm_gc_memory_allocated_bytes_total{${SEL}})`,
  promoted: `sum(jvm_gc_memory_promoted_bytes_total{${SEL}})`,
  gcCount: `sum(jvm_gc_pause_milliseconds_count{${SEL}})`,
  gcSum: `sum(jvm_gc_pause_milliseconds_sum{${SEL}})`,
  gcMax: `max(jvm_gc_pause_max_milliseconds{${SEL}})`,
  threadsLive: `sum(jvm_threads_live{${SEL}})`,
};

const out = [];
for (const dir of runs) {
  const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'));
  const ret = meta.returnAtMs / 1000;
  const series = {};
  for (const [k, q] of Object.entries(Q)) series[k] = await range(q, ret - 35, ret + 125);
  const row = { run: meta.runId, condition: meta.condition, memory: meta.memory || null };
  for (const [w, [a, b]] of Object.entries(WINDOWS)) {
    const t0 = ret + a, t1 = ret + b, secs = b - a;
    const s = (k) => within(series[k], t0, t1);
    row[w] = {
      heapUsedMaxMB: r1(max(s('heapUsed')) / MB),
      heapUsedMeanMB: r1(mean(s('heapUsed')) / MB),
      oldUsedMaxMB: r1(max(s('oldUsed')) / MB),
      oldAfterGcLastMB: r1(last(s('oldAfterGc')) / MB),
      liveDataLastMB: r1(last(s('liveData')) / MB),
      heapCommittedMaxMB: r1(max(s('heapCommitted')) / MB),
      allocRateMBps: r1(delta(s('allocated')) / MB / secs),
      promotedMB: r1(delta(s('promoted')) / MB),
      gcPauses: delta(s('gcCount')),
      gcPauseTotalMs: r1(delta(s('gcSum'))),
      gcPauseMaxMs: r1(max(s('gcMax'))),
      threadsLiveMax: max(s('threadsLive')),
    };
  }
  out.push(row);
}

if (args.includes('--json')) {
  console.log(JSON.stringify(out, null, 2));
} else {
  const cols = Object.keys(out[0].before);
  console.log(`| 실행 | 구간 | ${cols.join(' | ')} |`);
  console.log(`|${'---|'.repeat(cols.length + 2)}`);
  for (const r of out) for (const w of Object.keys(WINDOWS)) console.log(`| ${r.run} | ${w} ${JSON.stringify(WINDOWS[w])} | ${cols.map((c) => r[w][c] ?? '-').join(' | ')} |`);
}
