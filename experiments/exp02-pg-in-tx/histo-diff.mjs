// jcmd GC.class_histogram 출력 여러 개(시각 순)를 읽어, 기준 시점 대비 가장 많이 늘어난 클래스를 표로 뽑는다 (DIAG-02).
//
//   node experiments/exp02-pg-in-tx/histo-diff.mjs <run 폴더> [--base return-5s] [--peak return+20s] [--top 20] [--sort bytes|instances]
//
// run 폴더의 histo-<tag>.txt (run.sh EXP_HISTO)를 tag의 초 순서로 읽는다. 클래스 이름만 다루므로 개인정보는 없다 (값은 덤프하지 않는다).
// 출력: 마크다운 표 (클래스, 시점별 인스턴스 수 / 크기 MB), 그리고 시점별 합계.
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const opt = (f, d) => (args.includes(f) ? args[args.indexOf(f) + 1] : d);
const dir = args.find((a, i) => !a.startsWith('--') && !['--base', '--peak', '--top', '--sort'].includes(args[i - 1]));
if (!dir) {
  console.error('사용법: node histo-diff.mjs <run 폴더> [--base return-5s] [--peak return+20s] [--top 20] [--sort bytes|instances]');
  process.exit(2);
}
const TOP = Number(opt('--top', 20));
const SORT = opt('--sort', 'bytes');

const files = fs.readdirSync(dir).filter((f) => /^histo-return[+-]\d+s\.txt$/.test(f));
const secOf = (tag) => Number(tag.match(/return([+-]\d+)s/)[1]);
const tags = files.map((f) => f.slice('histo-'.length, -'.txt'.length)).sort((a, b) => secOf(a) - secOf(b));
const base = opt('--base', tags[0]);
const peak = opt('--peak', tags.find((t) => secOf(t) === 20) || tags[Math.floor(tags.length / 2)]);

// " num     #instances         #bytes  class name (module)" 다음 줄부터 "Total" 줄까지
function parse(file) {
  const rows = new Map();
  let total = null;
  for (const line of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = line.match(/^\s*\d+:\s+(\d+)\s+(\d+)\s+(\S+)/);
    if (m) rows.set(m[3], { n: Number(m[1]), b: Number(m[2]) });
    const t = line.match(/^Total\s+(\d+)\s+(\d+)/);
    if (t) total = { n: Number(t[1]), b: Number(t[2]) };
  }
  return { rows, total };
}
const data = Object.fromEntries(tags.map((t) => [t, parse(path.join(dir, `histo-${t}.txt`))]));
const key = SORT === 'instances' ? 'n' : 'b';
const classes = new Set(tags.flatMap((t) => [...data[t].rows.keys()]));
const get = (t, c) => data[t].rows.get(c) || { n: 0, b: 0 };
const movers = [...classes]
  .map((c) => ({ c, d: get(peak, c)[key] - get(base, c)[key] }))
  .sort((x, y) => y.d - x.d)
  .slice(0, TOP);

const mb = (b) => (b / 1024 / 1024).toFixed(2);
console.log(`기준 ${base} → 비교 ${peak}, ${SORT === 'instances' ? '인스턴스 수' : '크기'} 증가 순 상위 ${TOP}. 칸: 인스턴스 수 / MB\n`);
console.log(`| 클래스 | ${tags.join(' | ')} | 증가 (${peak} − ${base}) |`);
console.log(`|---|${tags.map(() => '---|').join('')}---|`);
for (const { c } of movers) {
  const cells = tags.map((t) => `${get(t, c).n.toLocaleString('en-US')} / ${mb(get(t, c).b)}`);
  const dn = get(peak, c).n - get(base, c).n, db = get(peak, c).b - get(base, c).b;
  console.log(`| \`${c}\` | ${cells.join(' | ')} | ${dn >= 0 ? '+' : ''}${dn.toLocaleString('en-US')} / ${db >= 0 ? '+' : ''}${mb(db)} |`);
}
console.log(`| **합계 (Total)** | ${tags.map((t) => `${data[t].total.n.toLocaleString('en-US')} / ${mb(data[t].total.b)}`).join(' | ')} | ${(data[peak].total.n - data[base].total.n).toLocaleString('en-US')} / ${mb(data[peak].total.b - data[base].total.b)} |`);
