// Grafana(otel-lgtm) 사용 안내 글의 수치를 관측 백엔드에서 다시 뽑는다 (EXP-02 부록: 사용 안내용 실행).
// 안내용 실행 하나(A)의 화면 구간에서 지표·트레이스·로그·프로파일 값을 조회해 텍스트로 출력한다. 결과 요약은 results/guide-run-<run>.md.
//
//   node experiments/exp02-pg-in-tx/guide-values.mjs --meta experiments/exp02-pg-in-tx/runs/<A 실행>/meta.json \
//        [--d-meta experiments/exp02-pg-in-tx/runs/<D 실행>/meta.json] [--trace <반납 트레이스 ID>] [--grafana http://localhost:3000]
//
// 화면 구간은 캡처(shots-lgtm-guide.json)와 같다: 시작 −10초를 10초 단위로 내림 ~ 끝 +10초를 10초 단위로 올림.
// Prometheus는 1초 간격 range query로 받아 구간 최대값을 낸다. Loki·Tempo·Pyroscope는 Grafana와 같은 컨테이너의 API를 쓴다
// (Loki는 포트를 열지 않아 Grafana 데이터 소스 프록시로 조회한다). 로그 본문·SQL 바인드 값은 출력하지 않는다.
import fs from 'node:fs';

const args = process.argv.slice(2);
const opt = (f, d) => (args.includes(f) ? args[args.indexOf(f) + 1] : d);
const PROM = opt('--prom', 'http://localhost:9090');
const TEMPO = opt('--tempo', 'http://localhost:3200');
const PYRO = opt('--pyroscope', 'http://localhost:4040');
const GRAFANA = opt('--grafana', 'http://localhost:3000');
const APP = 'whik-api-exp';

const meta = JSON.parse(fs.readFileSync(opt('--meta'), 'utf8'));
const dMeta = opt('--d-meta') ? JSON.parse(fs.readFileSync(opt('--d-meta'), 'utf8')) : null;
const F = Math.floor((meta.startMs - 10000) / 10000) * 10;
const T = Math.ceil((meta.endMs + 10000) / 10000) * 10;
const R = meta.returnAtMs / 1000;
const kst = (sec) => new Date(sec * 1000 + 9 * 3600e3).toISOString().slice(11, 19);
const get = async (url, init) => {
  const res = await fetch(url, init);
  if (!res.ok) throw new Error(`${res.status} ${url}`);
  return res.json();
};

console.log(`# ${meta.runId} (커밋 ${meta.commit}) 화면 구간 ${kst(F)} ~ ${kst(T)} KST, 반납 ${kst(R)}`);

// 1. Prometheus: 구간 최대값 (시계열별)
const PROMQL = {
  '커넥션 사용 중': `hikaricp_connections_active{job="${APP}", pool="whik-main"}`,
  '커넥션 남음': `hikaricp_connections_idle{job="${APP}", pool="whik-main"}`,
  '커넥션 대기 요청': `hikaricp_connections_pending{job="${APP}", pool="whik-main"}`,
  '풀 크기': `hikaricp_connections_max{job="${APP}", pool="whik-main"}`,
  '획득 시간 초과 (누적)': `hikaricp_connections_timeout_total{job="${APP}", pool="whik-main"}`,
  '획득 시간 p99 [1m] (ms)': `histogram_quantile(0.99, sum by (le) (rate(hikaricp_connections_acquire_milliseconds_bucket{job="${APP}"}[1m])))`,
  '획득 시간 p99 [5s] (ms)': `histogram_quantile(0.99, sum by (le) (rate(hikaricp_connections_acquire_milliseconds_bucket{job="${APP}"}[5s])))`,
  'Tomcat busy': `tomcat_threads_busy{job="${APP}"}`,
  'Tomcat max': `tomcat_threads_config_max{job="${APP}"}`,
  'URI별 p99 (ms)': `histogram_quantile(0.99, sum by (le, uri) (rate(http_server_requests_milliseconds_bucket{job="${APP}", uri!~"/actuator.*"}[1m])))`,
  'URI별 5xx 비율': `sum by (uri) (rate(http_server_requests_milliseconds_count{job="${APP}", outcome="SERVER_ERROR"}[1m])) / sum by (uri) (rate(http_server_requests_milliseconds_count{job="${APP}"}[1m]))`,
  'PG(Feign) p99 (ms)': `histogram_quantile(0.99, sum by (le, http_url) (rate(http_client_requests_milliseconds_bucket{job="${APP}", clientName=~".*TossPaymentsClient"}[1m])))`,
  'JVM 스레드 상태': `sum by (state) (jvm_threads_states{job="${APP}"})`,
  '힙 사용량 (B)': `sum by (id) (jvm_memory_used_bytes{job="${APP}", area="heap"})`,
  'GC 멈춤 최대 (ms)': `max by (gc) (jvm_gc_pause_max_milliseconds{job="${APP}"})`,
  'idle in transaction 세션 (sum)': `sum(pg_stat_activity_count{datname="whik_exp", state="idle in transaction"})`,
  'idle in transaction 세션 (sum 없이)': `pg_stat_activity_count{datname="whik_exp", state="idle in transaction"}`,
  '가장 오래 열린 트랜잭션 (초)': `max by (state) (pg_stat_activity_max_tx_duration{datname="whik_exp"})`,
  '락': `sum by (mode) (pg_locks_count{datname="whik_exp"})`,
};
const HIDE = new Set(['__name__', 'job', 'service_name', 'instance', 'datname', 'server', 'pool', 'service_instance_id', 'usename', 'backend_type', 'application_name']);
async function range(q, step = 1, start = F, end = T) {
  const p = new URLSearchParams({ query: q, start, end, step });
  return (await get(`${PROM}/api/v1/query_range?${p}`)).data.result;
}
console.log('\n## Prometheus (1초 간격, 구간 최대값)');
for (const [name, q] of Object.entries(PROMQL)) {
  const result = await range(q);
  console.log(`- ${name}: 시계열 ${result.length}개`);
  for (const s of result) {
    const vals = s.values.map(([t, v]) => [t, Number(v)]).filter(([, v]) => Number.isFinite(v));
    if (!vals.length || vals.every(([, v]) => v === 0)) continue;
    const [t, v] = vals.reduce((a, b) => (b[1] > a[1] ? b : a));
    const label = Object.entries(s.metric).filter(([k]) => !HIDE.has(k)).map(([k, x]) => `${k}=${x}`).join(', ') || '-';
    console.log(`    ${label}: max ${v} (${kst(t)}), 처음 ${vals[0][1]}, 끝 ${vals.at(-1)[1]}`);
  }
}
const pending = (await range(PROMQL['커넥션 대기 요청']))[0].values.map(([t, v]) => [t, Number(v)]);
const nonzero = pending.filter(([, v]) => v > 0);
console.log(`- pending 0 초과 구간: ${kst(nonzero[0][0])} ~ ${kst(nonzero.at(-1)[0])}, 190 이상: ${pending.filter(([, v]) => v >= 190).length}초`);
// Step auto: 데이터 소스 timeInterval(60s) 간격, 시각은 간격의 배수로 맞춰진다 (Grafana 화면과 같은 점)
console.log(`- pending 60초 간격 조회(Step auto)의 점: ${(await range(PROMQL['커넥션 대기 요청'], 60, Math.ceil(F / 60) * 60, Math.floor(T / 60) * 60))[0].values.map(([t, v]) => `${kst(t)}=${v}`).join(' ')}`);

// 2. Tempo: 가장 긴 반납 트레이스와 그 스팬
console.log('\n## Tempo');
const search = await get(`${TEMPO}/api/search?${new URLSearchParams({ q: `{resource.service.name="${APP}" && name=~"http post /experiments.*"}`, start: F, end: T, limit: 100 })}`);
const longest = search.traces.sort((a, b) => b.durationMs - a.durationMs)[0];
const traceId = opt('--trace', longest.traceID);
console.log(`- 반납 트레이스 ${search.traces.length}개, 가장 긴 것 ${longest.traceID} ${longest.durationMs}ms`);
const trace = await get(`${TEMPO}/api/traces/${traceId}`, { headers: { Accept: 'application/json' } });
const spans = trace.batches.flatMap((b) => b.scopeSpans.flatMap((s) => s.spans));
const t0 = Math.min(...spans.map((s) => Number(s.startTimeUnixNano)));
const ms = (s) => (Number(s.endTimeUnixNano) - Number(s.startTimeUnixNano)) / 1e6;
for (const s of spans.filter((x) => ms(x) > 1000)) {
  const ev = (s.events || []).map((e) => `${e.name} +${((Number(e.timeUnixNano) - t0) / 1e9).toFixed(3)}s`).join(', ');
  console.log(`- ${s.name}: ${(ms(s) / 1000).toFixed(3)}s, 시작 +${((Number(s.startTimeUnixNano) - t0) / 1e9).toFixed(3)}s${ev ? `, 이벤트 ${ev}` : ''}`);
}
const queries = spans.filter((s) => s.name === 'query').map(ms);
console.log(`- 스팬 ${spans.length}개, query 스팬 ${queries.length}개 최대 ${Math.max(...queries).toFixed(3)}ms, 그 밖의 SQL 스팬 최대 ${Math.max(...spans.filter((s) => ['result-set', 'generated-keys'].includes(s.name)).map(ms)).toFixed(3)}ms`);

// 3. Loki: 획득 시간 초과 로그 줄 수와 시각 (본문은 출력하지 않는다)
console.log('\n## Loki');
const logQ = `{service_name="${APP}"} |= "Connection is not available"`;
const logs = await get(`${GRAFANA}/api/datasources/proxy/uid/loki/loki/api/v1/query_range?${new URLSearchParams({ query: logQ, start: `${F}000000000`, end: `${T}000000000`, limit: 1000 })}`);
const lines = logs.data.result.flatMap((s) => s.values.map(([t]) => Number(BigInt(t) / 1000000000n))).sort();
console.log(`- ${logQ}: ${lines.length}줄, ${kst(lines[0])} ~ ${kst(lines.at(-1))}`);

// 4. Pyroscope: wall 합계와 ConcurrentBag.borrow (반납 ~ +60초)
async function wall(selector, from, until) {
  const q = `wall:wall:nanoseconds:wall:nanoseconds${selector}`;
  const fb = (await get(`${PYRO}/pyroscope/render?${new URLSearchParams({ query: q, from, until, format: 'json', 'max-nodes': 0 })}`)).flamebearer;
  let borrow = 0;
  for (const level of fb.levels) for (let i = 0; i < level.length; i += 4) if (fb.names[level[i + 3]].includes('ConcurrentBag.borrow')) borrow += level[i + 1];
  const h = (ns) => (ns / 1e9 / 3600).toFixed(2);
  return `합계 ${h(fb.numTicks)}시간, ConcurrentBag.borrow Total ${h(borrow)}시간 (${((100 * borrow) / fb.numTicks).toFixed(1)}%)`;
}
console.log('\n## Pyroscope (wall, 반납 ~ +60초)');
console.log(`- 플레임 그래프 {service_name, run=${meta.runId}}: ${await wall(`{service_name="${APP}", run="${meta.runId}"}`, R, R + 60)}`);
console.log(`- Diff Comparison (A, service_name만): ${await wall(`{service_name="${APP}"}`, R, R + 60)}`);
if (dMeta) console.log(`- Diff Baseline (${dMeta.runId}, service_name만): ${await wall(`{service_name="${APP}"}`, dMeta.returnAtMs / 1000, dMeta.returnAtMs / 1000 + 60)}`);

// 5. Grafana: 버전, 대시보드 패널 수, Prometheus 데이터 소스 수집 간격
console.log('\n## Grafana');
const health = await get(`${GRAFANA}/api/health`);
const dash = (await get(`${GRAFANA}/api/dashboards/uid/exp02-pool`)).dashboard;
const panels = [];
const walk = (ps) => ps.forEach((p) => { if (p.type !== 'row') panels.push(p); if (p.panels) walk(p.panels); });
walk(dash.panels);
const prom = await get(`${GRAFANA}/api/datasources/uid/prometheus`);
console.log(`- Grafana ${health.version}, 대시보드 exp02-pool 패널 ${panels.length}개, Prometheus timeInterval ${prom.jsonData?.timeInterval}`);
