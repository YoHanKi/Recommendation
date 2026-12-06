// 실행 하나의 캡처를 찍는다: 조건에 맞는 대표 트레이스를 Tempo에서 고르고(trace-info.mjs와 같은 API), shots.json의 해당 캡처를 tools/capture로 찍는다.
//
//   node experiments/exp02-pg-in-tx/capture-run.mjs <run 폴더> [--only 이름,이름] [--dry-run]
//
// 대표 트레이스 고르는 법 (조건별):
//   A       반납: 가장 오래 걸린 것(2차 반납, 커넥션 대기 + PG), 주변 조회: 성공한 것 중 가장 오래 걸린 것
//   C-NS    반납: 스팬이 2개보다 많고(반납 쿼리가 있고) connection 스팬이 2개인 것 중 가장 오래 걸린 것
//   B-OSIV  반납: 24~26초짜리(1차 반납, 커밋 뒤 커넥션 보유가 잘 보임)
//   D       반납: 지연 중앙값
// 필요: Prometheus·Tempo·Grafana(lgtm)가 떠 있고, analyze.mjs로 runs/<run>/analysis.json을 만들어 두었을 것.
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

const args = process.argv.slice(2);
const runDir = path.resolve(args.find((a) => !a.startsWith('--') && a !== (args.includes('--only') ? args[args.indexOf('--only') + 1] : null)));
const only = args.includes('--only') ? args[args.indexOf('--only') + 1] : null;
const here = path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1'));
const meta = JSON.parse(fs.readFileSync(path.join(runDir, 'meta.json'), 'utf8'));
const TEMPO = 'http://localhost:3200';
const pad = (id) => id.padStart(32, '0'); // Tempo 검색 API는 앞자리 0을 뺀 ID를 돌려줄 때가 있다

async function search(q, startSec, endSec, limit = 200) {
  const u = `${TEMPO}/api/search?${new URLSearchParams({ q, start: String(startSec), end: String(endSec), limit: String(limit) })}`;
  const body = await (await fetch(u)).json();
  return (body.traces || []).map((t) => ({ id: pad(t.traceID), ms: t.durationMs ?? 0 }));
}
function traceJson(id) {
  return JSON.parse(execFileSync('node', [path.join(here, 'trace-info.mjs'), id, '--json'], { encoding: 'utf8' }));
}
const R = Math.floor(meta.returnAtMs / 1000);
const returns = (await search('{resource.service.name="whik-api-exp" && name=~"http post /experiments.*"}', R - 5, R + 120)).sort((a, b) => a.ms - b.ms);

let trace = null;
const extra = {};
switch (meta.condition) {
  case 'A': {
    trace = returns.at(-1);
    const nearby = (await search('{resource.service.name="whik-api-exp" && name="http get /api/v1/devices/nearby" && duration > 20s && status != error}', R - 5, R + 120)).sort((a, b) => a.ms - b.ms);
    if (nearby.length) extra.nearby = nearby.at(-1);
    break;
  }
  case 'C-NS': {
    for (const t of [...returns].reverse()) {
      const j = traceJson(t.id);
      if (j.spans.length > 2 && j.spans.filter((s) => s.name === 'connection').length === 2) { trace = t; break; }
    }
    break;
  }
  case 'B-OSIV':
    trace = returns.find((t) => t.ms > 24000 && t.ms < 26000);
    break;
  default:
    trace = returns[Math.floor(returns.length / 2)];
}

const tmp = fs.mkdtempSync(path.join(fs.realpathSync(process.env.TEMP || process.env.TMPDIR || '/tmp'), 'exp02-cap-'));
const capture = (vars, names) => {
  const cmd = [path.join(here, '..', '..', 'tools', 'capture', 'capture.mjs'), path.join(here, 'shots.json'), '--meta', path.join(runDir, 'meta.json'), '--json', `a=${path.join(runDir, 'analysis.json')}`, ...vars];
  if (names) cmd.push('--only', names);
  if (args.includes('--dry-run')) cmd.push('--dry-run');
  console.log(`node ${cmd.map((c) => (c.includes(' ') ? `"${c}"` : c)).join(' ')}`);
  execFileSync('node', cmd, { stdio: 'inherit' });
};
const D = new Date(meta.startMs).toLocaleDateString('sv').replaceAll('-', '');
const C = meta.condition;
const panels = ['overview', 'hikari', 'timeouts', 'tomcat', 'http-p99', 'pg-activity', 'jvm-threads', 'circuit', 'async-executor'].map((n) => `${D}-P13-grafana-exp02-${n}-${C}`);
const traceShots = [];
const vars = [];
if (trace) {
  const f = path.join(tmp, 'trace.json');
  fs.writeFileSync(f, JSON.stringify(traceJson(trace.id)));
  vars.push('--json', `t=${f}`);
  traceShots.push(`${D}-P13-tempo-exp02-return-trace-${C}`);
  console.log(`대표 반납 트레이스: ${trace.id} (${trace.ms}ms)`);
}
const want = (names) => (only ? names.filter((n) => only.split(',').some((o) => n.includes(o))) : names);
const extraShots = [`${D}-P13-pyroscope-exp02-wall-${C}`, `${D}-P13-loki-exp02-hikari-timeout-${C}`, `${D}-P13-tempo-exp02-search-${C}`];
const first = want([...panels, ...traceShots, ...extraShots]);
if (first.length) capture(vars, first.join(','));
if (extra.nearby && want([`${D}-P13-tempo-exp02-nearby-trace-${C}`]).length) {
  const f = path.join(tmp, 'nearby.json');
  fs.writeFileSync(f, JSON.stringify(traceJson(extra.nearby.id)));
  console.log(`대표 주변 조회 트레이스: ${extra.nearby.id} (${extra.nearby.ms}ms)`);
  capture(['--json', `t=${f}`], `${D}-P13-tempo-exp02-nearby-trace-${C}`);
}
