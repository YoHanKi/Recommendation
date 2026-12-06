// Tempo 트레이스 하나를 텍스트로 펼친다 (스팬 시작·길이·이벤트를 트레이스 시작 기준 초로). 캡처의 텍스트 근거와 캡처 상자 좌표에 쓴다.
//
//   node experiments/exp02-pg-in-tx/trace-info.mjs <traceId> [--tempo http://localhost:3200] [--json] [--sql]
//   node experiments/exp02-pg-in-tx/trace-info.mjs --search '<TraceQL>' --start <초> --end <초> [--limit 50]
//
// 스팬 속성은 이름·시각·이벤트만 출력한다. --sql이면 query 스팬의 SQL 문장(jdbc.query[0], 바인드 값 없이 ? 자리표시자)을 앞 90자만 붙인다.
const args = process.argv.slice(2);
const opt = (f, d) => (args.includes(f) ? args[args.indexOf(f) + 1] : d);
const TEMPO = opt('--tempo', 'http://localhost:3200');

if (args.includes('--search')) {
  const q = new URLSearchParams({ q: opt('--search'), start: opt('--start'), end: opt('--end'), limit: opt('--limit', '50') });
  const body = await (await fetch(`${TEMPO}/api/search?${q}`)).json();
  for (const t of body.traces || []) {
    console.log([t.traceID, t.durationMs, new Date(Number(t.startTimeUnixNano) / 1e6).toISOString(), t.rootTraceName].join('\t'));
  }
  process.exit(0);
}

const traceId = args.find((a) => !a.startsWith('--') && a !== opt('--tempo'));
const body = await (await fetch(`${TEMPO}/api/traces/${traceId}`, { headers: { Accept: 'application/json' } })).json();
const spans = [];
for (const b of body.batches || body.resourceSpans || []) {
  for (const ss of b.scopeSpans || b.instrumentationLibrarySpans || []) {
    for (const s of ss.spans) spans.push(s);
  }
}
const t0 = Math.min(...spans.map((s) => Number(s.startTimeUnixNano)));
const sec = (ns) => Math.round(((Number(ns) - t0) / 1e9) * 1000) / 1000;
const byId = Object.fromEntries(spans.map((s) => [s.spanId, s]));
const depth = (s) => (s.parentSpanId && byId[s.parentSpanId] ? depth(byId[s.parentSpanId]) + 1 : 0);
const rows = spans
  .sort((a, b) => Number(a.startTimeUnixNano) - Number(b.startTimeUnixNano))
  .map((s) => ({
    name: s.name,
    depth: depth(s),
    start: sec(s.startTimeUnixNano),
    end: sec(s.endTimeUnixNano),
    duration: Math.round(((Number(s.endTimeUnixNano) - Number(s.startTimeUnixNano)) / 1e9) * 1000) / 1000,
    events: (s.events || []).map((e) => ({ name: e.name, at: sec(e.timeUnixNano) })),
    status: s.status?.code || null,
    sql: args.includes('--sql') ? (s.attributes || []).find((a) => a.key === 'jdbc.query[0]')?.value?.stringValue?.slice(0, 90) : undefined,
  }));
if (args.includes('--json')) {
  console.log(JSON.stringify({ traceId, total: Math.max(...rows.map((r) => r.end)), spans: rows }, null, 1));
} else {
  console.log(`trace ${traceId}  spans=${rows.length}  total=${Math.max(...rows.map((r) => r.end))}s`);
  for (const r of rows) {
    const ev = r.events.map((e) => `${e.name}@${e.at}s`).join(' ');
    console.log(`${'  '.repeat(r.depth)}${r.name}  start=${r.start}s  dur=${r.duration}s${ev ? '  events: ' + ev : ''}${r.status && r.status !== 'STATUS_CODE_UNSET' ? '  status=' + r.status : ''}${r.sql ? '  sql: ' + r.sql : ''}`);
  }
}
