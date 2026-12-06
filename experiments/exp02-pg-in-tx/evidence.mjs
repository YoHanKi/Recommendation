// 실행 하나의 텍스트 근거를 뽑는다 (모니터링 가이드 8장: 텍스트로 얻을 수 있는 결과는 텍스트로도 남긴다).
//
//   node experiments/exp02-pg-in-tx/evidence.mjs <run 폴더> [--out experiments/exp02-pg-in-tx/results/evidence]
//
// 쓰는 것 (<조건>-<run>.txt 하나):
//   - 스레드 덤프(+5·+20·+35초)의 요청 스레드 분류 수와 분류별 대표 스택 하나 (애플리케이션·Hikari·Feign·Spring 트랜잭션 프레임만 추려서)
//   - pg_stat_activity 1초 스냅숏 중 idle in transaction이 가장 많은 순간과 반납 +10초 순간의 세션 표
//   - Loki의 Hikari 획득 시간 초과 로그 (있으면 앞 3줄과 줄 수)
//   - 끝난 뒤 DB 상태 (db-after.txt)
// 개인정보: 스레드 덤프·SQL(자리표시자)·로그 메시지에는 개인정보가 없다. 시드 값은 가짜다.
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const runDir = args.find((a) => !a.startsWith('--'));
const out = args.includes('--out') ? args[args.indexOf('--out') + 1] : path.join(path.dirname(runDir), '..', 'results', 'evidence');
const meta = JSON.parse(fs.readFileSync(path.join(runDir, 'meta.json'), 'utf8'));
const lines = [];
const w = (s = '') => lines.push(s);

w(`# EXP-02 ${meta.condition} 실행 ${meta.runId} 텍스트 근거`);
w(`커밋 ${meta.commit}, PG 지연 ${meta.params.pgDelayMs}ms, 서킷 ${meta.circuitBreaker}, 반납 시각(returnAtMs) ${new Date(meta.returnAtMs).toISOString()}`);
w();

// ---------- 스레드 덤프 ----------
const keep = /com\.whik|com\.zaxxer\.hikari|feign\.|NioSocketImpl|SocketInputStream|org\.springframework\.transaction|TransactionalApplicationListener|OpenEntityManagerInView|org\.apache\.tomcat\.util\.threads\.TaskQueue|Thread\.State/;
for (const t of [5, 20, 35]) {
  const f = path.join(runDir, `threaddump-return+${t}s.txt`);
  if (!fs.existsSync(f)) continue;
  const blocks = fs.readFileSync(f, 'utf8').split(/\n(?=")/).filter((b) => b.startsWith('"http-nio-8080-exec-'));
  const cls = (b) =>
    /ConcurrentBag\.borrow/.test(b) ? (/SuspendingAfterCommitPaymentListener/.test(b) ? '커넥션 대기 (보류된 커넥션을 쥔 채)' : '커넥션 대기')
      : /feign\./.test(b) && /NioSocketImpl|SocketInputStream/.test(b) ? 'PG 응답 대기 (Feign 소켓 읽기)'
        : /TaskQueue\.(take|poll)/.test(b) ? '유휴' : /Thread\.State: RUNNABLE/.test(b) && /org\.(postgresql|hibernate)/.test(b) ? 'DB 실행' : '기타';
  const groups = {};
  for (const b of blocks) (groups[cls(b)] ||= []).push(b);
  w(`## 스레드 덤프 반납 +${t}초 (jcmd Thread.print, 요청 스레드 ${blocks.length}개)`);
  w();
  for (const [k, bs] of Object.entries(groups)) w(`- ${k}: ${bs.length}`);
  w();
  for (const [k, bs] of Object.entries(groups)) {
    if (k === '유휴' || t !== 20) continue; // 대표 스택은 +20초 덤프에서만
    w(`### ${k} 대표 스택 (관련 프레임만)`);
    w('```');
    const b = bs[0].split('\n');
    w(b[0].replace(/ cpu=.*$/, ''));
    b.slice(1).filter((l) => keep.test(l) && !l.includes('$$Lambda')).slice(0, 40).forEach((l) => w(l.replace(/\(java\.base@[^/]+\//, '(')));
    w('```');
    w();
  }
}

// ---------- pg_stat_activity ----------
function parseCsv(text) {
  const rows = [];
  let row = [], field = '', q = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) { if (c === '"' && text[i + 1] === '"') { field += '"'; i++; } else if (c === '"') q = false; else field += c; }
    else if (c === '"') q = true; else if (c === ',') { row.push(field); field = ''; } else if (c === '\n') { row.push(field); rows.push(row); row = []; field = ''; } else field += c;
  }
  const [h, ...b] = rows;
  return b.filter((r) => r.length === h.length).map((r) => Object.fromEntries(h.map((k, i) => [k, r[i]])));
}
const act = parseCsv(fs.readFileSync(path.join(runDir, 'pg_stat_activity.csv'), 'utf8')).filter((r) => r.application_name === 'whik-api-exp');
const bySample = {};
for (const r of act) (bySample[r.sampled_at] ||= []).push(r);
const samples = Object.entries(bySample).sort(([a], [b]) => a.localeCompare(b));
const table = (title, [at, rs]) => {
  w(`## pg_stat_activity: ${title} (${at}, 반납 +${Math.round((Date.parse(at) - meta.returnAtMs) / 1000)}초)`);
  w();
  w('| pid | state | 트랜잭션 나이(초) | wait_event | query(앞 70자) |');
  w('|---|---|---|---|---|');
  for (const r of rs) w(`| ${r.pid} | ${r.state} | ${r.xact_age_s || '-'} | ${r.wait_event_type}/${r.wait_event} | \`${r.query.slice(0, 70)}\` |`);
  w();
};
const maxIit = samples.reduce((best, s) => (s[1].filter((r) => r.state.startsWith('idle in transaction')).length > best[1].filter((r) => r.state.startsWith('idle in transaction')).length ? s : best), samples[0]);
table('idle in transaction이 가장 많은 순간', maxIit);
const at10 = samples.find(([at]) => Date.parse(at) >= meta.returnAtMs + 10000);
if (at10) table('반납 +10초', at10);

// ---------- Loki ----------
const loki = async (q, limit = 1000) => {
  const u = `http://localhost:3000/api/datasources/proxy/uid/loki/loki/api/v1/query_range?${new URLSearchParams({ query: q, start: `${meta.startMs}000000`, end: `${meta.endMs + 120000}000000`, limit: String(limit), direction: 'forward' })}`;
  const j = await (await fetch(u)).json();
  return (j.data?.result || []).flatMap((s) => s.values.map(([ts, m]) => ({ ts, m, s: s.stream }))).sort((a, b) => a.ts.localeCompare(b.ts));
};
const timeouts = await loki('{service_name="whik-api-exp"} |= "Connection is not available"');
w(`## Loki: Hikari 획득 시간 초과 로그 ${timeouts.length}줄`);
w();
if (timeouts.length) {
  w('```');
  timeouts.slice(0, 3).forEach((x) => w(`${new Date(Number(x.ts) / 1e6).toISOString()} ${x.s.severity_text} [${x.s.thread_name}] ${x.s.scope_name} trace_id=${x.s.trace_id}\n  ${x.m}`));
  w('```');
  w();
}
const swallowed = await loki('{service_name="whik-api-exp"} |= "afterCompletion threw exception"');
if (swallowed.length) {
  const byMsg = swallowed.reduce((m, x) => ((m[x.s.exception_message || x.s.exception_type] = (m[x.s.exception_message || x.s.exception_type] || 0) + 1), m), {});
  w(`## Loki: afterCompletion에서 삼켜진 예외 ${swallowed.length}줄 ${JSON.stringify(byMsg)}`);
  w();
}

// ---------- 끝난 뒤 DB ----------
w('## 끝난 뒤 DB (db-after.txt)');
w('```');
w(fs.readFileSync(path.join(runDir, 'db-after.txt'), 'utf8').trim());
w('```');

fs.mkdirSync(out, { recursive: true });
const file = path.join(out, `${meta.condition}-${meta.runId}.txt`);
fs.writeFileSync(file, lines.join('\n') + '\n');
console.log(file);
