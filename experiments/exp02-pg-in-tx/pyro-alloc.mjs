// Pyroscope 할당(alloc)·live 프로파일을 반납 시각 기준 구간별로 텍스트로 요약한다 (DIAG-02).
//
//   node experiments/exp02-pg-in-tx/pyro-alloc.mjs <run 폴더> [--type alloc|live|objects] [--top 15] [--share 정규식 ...]
//
// - 실행은 run.sh EXP_ALLOC=1로 돈 것이어야 한다 (프로파일 라벨 run=<runId>)
// - 구간: 반납 전 [-30, 0), 고갈 앞 [0, 30), 고갈 뒤 [30, 60), 회복 뒤 [60, 120) 초. 에이전트가 10초마다 올리므로 구간 경계는 10초 단위로 어긋난다
// - 출력: 구간마다 총량, 경로 분류(HTTP 요청, OTel 내보내기 등) 비율, self 상위 프레임(= 할당한 메서드. 할당된 클래스 이름은 프레임에 없다)
// - --share: 전체 구간에서 스택 경로(';'로 이은 프레임)가 정규식에 맞는 비율
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const opt = (f, d) => (args.includes(f) ? args[args.indexOf(f) + 1] : d);
const dir = args[0];
if (!dir || dir.startsWith('--')) {
  console.error('사용법: node pyro-alloc.mjs <run 폴더> [--type alloc|live|objects] [--top 15] [--share 정규식 ...]');
  process.exit(2);
}
const PYRO = opt('--pyroscope', 'http://localhost:4040');
const TYPES = {
  alloc: 'memory:alloc_in_new_tlab_bytes:bytes:space:bytes',
  objects: 'memory:alloc_in_new_tlab_objects:count:space:bytes',
  live: 'memory:live:count:objects:count',
};
const type = TYPES[opt('--type', 'alloc')];
const TOP = Number(opt('--top', 15));
const shares = args.flatMap((a, i) => (args[i - 1] === '--share' ? [a] : []));
const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'));
const R = meta.returnAtMs;
const WINDOWS = [['반납 전 [-30,0)', -30, 0], ['고갈 앞 [0,30)', 0, 30], ['고갈 뒤 [30,60)', 30, 60], ['회복 뒤 [60,120)', 60, 120]];
const CATS = [
  ['Pyroscope 에이전트', /io\/pyroscope/],
  ['OTel 내보내기 (스팬·로그·지표)', /opentelemetry\/(exporter|sdk)/],
  ['Micrometer 지표 수집', /micrometer\/core\/instrument\/binder|PeriodicMetricReader|OtlpMeterRegistry|micrometer\/registry/],
  ['Hikari 커넥션 대기', /ConcurrentBag\.borrow|HikariPool\.getConnection/],
  ['HTTP 요청 처리', /DispatcherServlet|FrameworkServlet|StandardWrapperValve/],
  ['스케줄러·@Async', /ScheduledMethodRunnable|AsyncExecutionInterceptor|TaskUtils/],
  ['Tomcat 소켓·커넥터', /tomcat\/util\/net|coyote/],
];

/** 플레임 그래프(flamebearer)를 받아 self 값이 있는 스택 경로 목록으로 편다 */
async function paths(fromMs, toMs) {
  const q = `${type}{service_name="whik-api-exp",run="${meta.runId}"}`;
  const u = `${PYRO}/pyroscope/render?query=${encodeURIComponent(q)}&from=${fromMs}&until=${toMs}&format=json&max-nodes=65536`;
  const { flamebearer: fb } = await (await fetch(u)).json();
  const levels = fb.levels.map((lv) => {
    const out = [];
    for (let i = 0, x = 0; i < lv.length; i += 4) { x += lv[i]; out.push({ x, total: lv[i + 1], self: lv[i + 2], name: fb.names[lv[i + 3]] }); x += lv[i + 1]; }
    return out;
  });
  const res = [];
  const walk = (d, node, st) => {
    const s = [...st, node.name];
    if (node.self > 0) res.push({ v: node.self, leaf: node.name, s: s.join(';') });
    for (const c of levels[d + 1] || []) if (c.x >= node.x && c.x < node.x + node.total) walk(d + 1, c, s);
  };
  for (const root of levels[0] || []) walk(0, root, []);
  return res;
}
const fmt = (v) => (type.includes('bytes') ? `${(v / 1024 / 1024).toFixed(1)}MB` : String(v));

console.log(`# ${meta.runId} (조건 ${meta.condition}), 프로파일 ${type}, 반납 시각 ${new Date(R).toISOString()}`);
for (const [name, a, b] of WINDOWS) {
  const ps = await paths(R + a * 1000, R + b * 1000);
  const total = ps.reduce((s, p) => s + p.v, 0);
  console.log(`\n## ${name}: 합계 ${fmt(total)}`);
  const cat = new Map();
  for (const p of ps) { const c = (CATS.find(([, re]) => re.test(p.s)) || ['기타'])[0]; cat.set(c, (cat.get(c) || 0) + p.v); }
  console.log('경로 분류: ' + [...cat].sort((x, y) => y[1] - x[1]).map(([c, v]) => `${c} ${((100 * v) / total).toFixed(1)}%`).join(', '));
  const leaf = new Map();
  for (const p of ps) leaf.set(p.leaf, (leaf.get(p.leaf) || 0) + p.v);
  console.log('self 상위 프레임:');
  for (const [n, v] of [...leaf].sort((x, y) => y[1] - x[1]).slice(0, TOP)) console.log(`  ${((100 * v) / total).toFixed(1).padStart(5)}%  ${fmt(v).padStart(9)}  ${n}`);
}
if (shares.length) {
  const ps = await paths(R - 30000, R + 120000);
  const total = ps.reduce((s, p) => s + p.v, 0);
  console.log(`\n## 경로 비율 (반납 -30 ~ +120초, 합계 ${fmt(total)})`);
  for (const re of shares) { const v = ps.filter((p) => new RegExp(re).test(p.s)).reduce((s, p) => s + p.v, 0); console.log(`  ${((100 * v) / total).toFixed(1).padStart(5)}%  ${re}`); }
}
