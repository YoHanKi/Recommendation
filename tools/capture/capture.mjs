// Grafana 화면 캡처 도구 (모니터링 가이드 8장 규칙).
// 시간 범위를 절대값으로 고정해 패널·Explore(트레이스, 프로파일) 화면을 찍고, 캡처 전에 빨간 상자와 짧은 설명을 덧그린다.
//
//   cd tools/capture && npm ci && npm run setup     (처음 한 번: Playwright + Chromium)
//   node capture.mjs <shots.json> [--meta <run>/meta.json] [--var 이름=값 ...] [--json 이름=파일.json ...] [--only 이름[,이름]] [--dry-run]
//   --json: JSON 파일을 변수로 읽는다 (예: --json a=<run>/analysis.json → ${a.prom.hikariPendingMax})
//
// shots.json 형식 (예: shots.example.json)
// {
//   "grafana": "http://localhost:3000",
//   "outDir": "../../docs/assets/captures/phase03",     // shots.json 기준 상대 경로
//   "meta": "../../experiments/exp02-pg-in-tx/runs/<run>/meta.json",  // 선택. ${...} 식에서 meta.startMs 등으로 쓴다
//   "vars": { "a": 1 },                                  // 선택. ${...} 식에서 이름으로 쓴다
//   "defaults": { "width": 1200, "height": 520, "theme": "light" },
//   "shots": [
//     {
//       "name": "20261206-P2-grafana-exp02-hikari-A",     // 파일 이름 (.png는 자동)
//       "panel": { "dashboard": "exp02-pool", "id": 1 },  // 대시보드 패널 하나 (d-solo)
//       "from": "${meta.startMs - 10000}", "to": "${meta.endMs + 10000}",
//       "boxes": [
//         { "time": ["${meta.returnAtMs}", "${meta.returnAtMs + 30000}"], "label": "반납 20건" },  // 그래프의 시간 구간
//         { "time": [...], "all": true, "label": "..." },        // 화면의 모든 그래프에 같은 구간 (설명은 첫 그래프에만)
//         { "x": 0.1, "y": 0.2, "w": 0.3, "h": 0.4, "label": "비율 좌표" },                       // 캡처 영역 기준 비율(0~1) 또는 px
//         { "selector": "text=pending", "pad": 4, "label": "범례", "labelPos": "right" },          // 요소 둘레 (설명을 상자 오른쪽에)
//         { "selector": "[role=row]:has-text(\"HTTP POST\")", "union": true, "label": "..." },     // 맞는 요소 전부를 감싸는 상자 하나
//         { "span": "connection", "nth": 0, "t": [0, 25.4], "total": 50.8, "label": "대기" },      // Tempo 트레이스 보기: 스팬 행의 시간 구간(초, 트레이스 시작 기준)
//         { "selector": "text=Explore", "step": 1, "label": "여기를 누른다", "labelPos": "below" }  // 사용 안내용: 상자 모서리에 클릭 순서 번호. labelPos는 위(기본)·right·below
//       ]
//     },
//     { "name": "...", "trace": "<traceId>", "from": ..., "to": ..., "height": 900 },             // Tempo 트레이스 보기
//     { "name": "...", "profile": { "type": "wall:wall:nanoseconds:wall:nanoseconds",
//                                   "selector": "{service_name=\"whik-api-exp\"}" }, "from": ..., "to": ... }, // Pyroscope 플레임 그래프
//     { "name": "...", "logs": { "expr": "{service_name=\"whik-api\"} |= \"error\"" } },             // Loki 로그 (Explore)
//     { "name": "...", "metrics": { "expr": "hikaricp_connections_pending" } },                      // Prometheus 질의 (Explore)
//     { "name": "...", "explore": { "datasource": { "type": "tempo", "uid": "tempo" }, "queryType": "traceqlSearch" } }, // Explore 질의 객체를 그대로 (편집기 모드 등을 정할 때)
//     { "name": "...", "url": "/explore?...", "waitFor": "css 선택자", "clip": "css 선택자" }, // 그 밖의 화면
//     { "name": "...", "url": "http://localhost:4000/#/jvm/heap-histogram" },                        // Grafana 밖 화면 (http·https·file로 시작하면 그대로)
//     { "name": "...", ..., "steps": [{ "click": "선택자" }, { "fill": ["선택자", "글자"] }, { "press": "Enter" }, { "hover": "선택자", "at": [0.3, 0.5] }, { "wait": 1000 }] } // 찍기 전 조작
//   ]
// }
//
// 개인정보가 화면에 나오면 찍지 않는다 (가이드 8장). 실험 데이터는 가짜 값만 쓰지만, 다른 화면을 찍을 때는 확인한다.
import { chromium } from 'playwright';
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const valueOf = (flag) => (args.includes(flag) ? args[args.indexOf(flag) + 1] : null);
const flagValues = new Set(['--meta', '--var', '--json', '--only'].flatMap((f) => args.flatMap((a, i) => (a === f ? [i + 1] : []))));
const configPath = args.find((a, i) => !a.startsWith('--') && !flagValues.has(i));
if (!configPath) {
  console.error('사용법: node capture.mjs <shots.json> [--meta <run>/meta.json] [--var 이름=값 ...] [--json 이름=파일.json ...] [--only 이름[,이름]] [--dry-run]');
  process.exit(2);
}
const only = valueOf('--only') ? new Set(valueOf('--only').split(',')) : null;
const dryRun = args.includes('--dry-run');

const configDir = path.dirname(path.resolve(configPath));
const config = JSON.parse(fs.readFileSync(configPath, 'utf8'));
// --meta는 현재 디렉터리 기준, 설정 파일의 meta는 설정 파일 기준 경로
const metaPath = valueOf('--meta') ? path.resolve(valueOf('--meta')) : config.meta ? path.resolve(configDir, config.meta) : null;
const meta = metaPath ? JSON.parse(fs.readFileSync(metaPath, 'utf8')) : {};
const cliVars = Object.fromEntries([
  ...args.flatMap((a, i) => (a === '--var' ? [args[i + 1].split(/=(.*)/s).slice(0, 2)] : [])),
  ...args.flatMap((a, i) => (a === '--json' ? [args[i + 1].split(/=(.*)/s).slice(0, 2)] : [])).map(([k, f]) => [k, JSON.parse(fs.readFileSync(path.resolve(f), 'utf8'))]),
]);
const vars = { meta, ...cliVars };
// 설정 파일의 vars도 ${...} 식을 쓸 수 있다 (앞에 정의한 vars·meta 참조). 명령줄 --var가 이긴다
for (const [k, v] of Object.entries(config.vars || {})) if (!(k in cliVars)) vars[k] = resolve(v);
const grafana = (config.grafana || 'http://localhost:3000').replace(/\/$/, '');
const outDir = path.resolve(configDir, config.outDir || '.');
const defaults = { width: 1200, height: 520, theme: 'light', ...(config.defaults || {}) };

/** "${식}"을 meta·vars로 계산한다. 문자열 전체가 식 하나면 숫자로 돌려준다 (로컬 설정 파일 전용) */
function resolve(value) {
  if (typeof value !== 'string') return value;
  const evaluate = (expr) => Function(...Object.keys(vars), `return (${expr});`)(...Object.values(vars));
  const whole = value.match(/^\$\{([^}]+)\}$/);
  if (whole) return evaluate(whole[1]);
  return value.replace(/\$\{([^}]+)\}/g, (_, expr) => String(evaluate(expr)));
}
const deep = (v) => (Array.isArray(v) ? v.map(deep) : v && typeof v === 'object' ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, deep(x)])) : resolve(v));

function explorePane(query, from, to) {
  const panes = { a: { datasource: query.datasource.uid, queries: [query], range: { from: String(from), to: String(to) } } };
  return `/explore?schemaVersion=1&orgId=1&panes=${encodeURIComponent(JSON.stringify(panes))}`;
}

function shotUrl(shot, theme) {
  const { from, to } = shot;
  if (shot.panel) {
    const p = new URLSearchParams({ orgId: '1', panelId: String(shot.panel.id), from: String(from), to: String(to), theme });
    Object.entries(shot.panel.vars || {}).forEach(([k, v]) => p.set(`var-${k}`, String(v)));
    return `/d-solo/${shot.panel.dashboard}/_?${p}`;
  }
  if (shot.trace) {
    return explorePane({ refId: 'A', datasource: { type: 'tempo', uid: 'tempo' }, queryType: 'traceql', query: shot.trace }, from, to) + `&theme=${theme}`;
  }
  if (shot.logs) {
    return explorePane({ refId: 'A', datasource: { type: 'loki', uid: 'loki' }, expr: shot.logs.expr, queryType: 'range' }, from, to) + `&theme=${theme}`;
  }
  if (shot.metrics) {
    return explorePane({ refId: 'A', datasource: { type: 'prometheus', uid: 'prometheus' }, expr: shot.metrics.expr, range: true, interval: shot.metrics.interval }, from, to) + `&theme=${theme}`;
  }
  if (shot.explore) {
    return explorePane({ refId: 'A', ...shot.explore }, from, to) + `&theme=${theme}`;
  }
  if (shot.profile) {
    const q = {
      refId: 'A',
      datasource: { type: 'grafana-pyroscope-datasource', uid: 'pyroscope' },
      queryType: 'profile',
      profileTypeId: shot.profile.type,
      labelSelector: shot.profile.selector,
      groupBy: [],
    };
    return explorePane(q, from, to) + `&theme=${theme}`;
  }
  return shot.url;
}

/** 캡처 영역(clip) 기준으로 상자 좌표(px)를 계산한다 */
async function boxRects(page, box, area) {
  if (box.span) {
    // 트레이스 보기의 스팬 행. SpanBar--wrapper가 타임라인 전체 폭(0 ~ 트레이스 길이)을 차지한다
    // 행 = data-item-key가 --bar로 끝나는 요소, 이름 버튼 title은 "<서비스>::<스팬 이름>"
    const row = page.locator('[data-item-key$="--bar"]').filter({ has: page.locator(`button[title$="::${box.span}"]`) }).nth(box.nth ?? 0);
    if ((await row.count()) === 0) {
      console.warn(`  ! 스팬 행 없음, 상자 없이 찍는다: ${box.span}`);
      return [];
    }
    const bar = (await row.locator('[data-testid="data-testid SpanBar--wrapper"]').first().evaluate((e) => e.getBoundingClientRect().toJSON()));
    const rowRect = await row.evaluate((e) => e.getBoundingClientRect().toJSON());
    const [t0, t1] = box.t.map(Number);
    const x0 = bar.x + (t0 / box.total) * bar.width;
    const x1 = bar.x + (t1 / box.total) * bar.width;
    return [{ x: x0, y: rowRect.y, w: Math.max(4, x1 - x0), h: rowRect.height }];
  }
  if (box.selector) {
    const pad = box.pad ?? 4;
    const rects = await page.locator(box.selector).evaluateAll((els) => els.map((e) => e.getBoundingClientRect().toJSON()));
    if (rects.length === 0) {
      console.warn(`  ! 상자 선택자에 맞는 요소 없음, 상자 없이 찍는다: ${box.selector}`);
      return [];
    }
    if (box.union) {
      // 맞는 요소 전부를 감싸는 상자 하나 (예: 표에서 같은 이름의 행 여러 개)
      const x0 = Math.min(...rects.map((r) => r.x)), y0 = Math.min(...rects.map((r) => r.y));
      const x1 = Math.max(...rects.map((r) => r.x + r.width)), y1 = Math.max(...rects.map((r) => r.y + r.height));
      return [{ x: x0 - pad, y: y0 - pad, w: x1 - x0 + pad * 2, h: y1 - y0 + pad * 2 }];
    }
    return rects.slice(0, box.max ?? 1).map((r) => ({ x: r.x - pad, y: r.y - pad, w: r.width + pad * 2, h: r.height + pad * 2 }));
  }
  if (box.time) {
    // 시계열 그래프(uPlot)의 그리기 영역(.u-over)에서 시간 → x 좌표
    const plots = await page.locator(box.plot || '.u-over').evaluateAll((els) => els.map((e) => e.getBoundingClientRect().toJSON()));
    if (plots.length === 0) {
      console.warn('  ! 그래프 영역이 없다 (데이터 없음?). 상자 없이 찍는다');
      return [];
    }
    const [t0, t1] = box.time.map(Number);
    const span = Number(box.rangeTo) - Number(box.rangeFrom);
    return (box.all ? plots : plots.slice(0, 1)).map((plot, i) => {
      const x0 = plot.x + ((t0 - box.rangeFrom) / span) * plot.width;
      const x1 = plot.x + ((t1 - box.rangeFrom) / span) * plot.width;
      return { x: x0, y: plot.y, w: Math.max(4, x1 - x0), h: plot.height, noLabel: i > 0 };
    });
  }
  const scale = (v, size) => (v <= 1 ? v * size : v);
  return [{ x: area.x + scale(box.x, area.width), y: area.y + scale(box.y, area.height), w: scale(box.w, area.width), h: scale(box.h, area.height) }];
}

async function drawBoxes(page, rects) {
  await page.evaluate((items) => {
    const layer = document.createElement('div');
    layer.id = 'whik-capture-overlay';
    Object.assign(layer.style, { position: 'fixed', inset: '0', pointerEvents: 'none', zIndex: '2147483647' });
    for (const { x, y, w, h, label, color, labelPos, step } of items) {
      const box = document.createElement('div');
      Object.assign(box.style, {
        position: 'fixed', left: `${x}px`, top: `${y}px`, width: `${w}px`, height: `${h}px`,
        border: `3px solid ${color}`, borderRadius: '4px', boxSizing: 'border-box',
      });
      layer.appendChild(box);
      // 클릭 순서 번호: 상자 왼쪽 위 모서리에 원 (설명은 번호 오른쪽에 붙인다)
      const badge = step != null ? 22 : 0;
      if (step != null) {
        const dot = document.createElement('div');
        dot.textContent = String(step);
        Object.assign(dot.style, {
          position: 'fixed', left: `${Math.max(2, x - badge / 2)}px`, top: `${Math.max(2, y - badge / 2)}px`, width: `${badge}px`, height: `${badge}px`,
          background: color, color: '#fff', font: `bold 14px/${badge}px sans-serif`, textAlign: 'center', borderRadius: '50%',
          boxShadow: '0 0 0 2px #fff',
        });
        layer.appendChild(dot);
      }
      if (label) {
        const tag = document.createElement('div');
        tag.textContent = label;
        // labelPos: 위(기본) | right | below
        const right = labelPos === 'right';
        const below = labelPos === 'below';
        Object.assign(tag.style, {
          position: 'fixed',
          top: `${right ? y + h / 2 - 10 : below ? y + h + 4 : Math.max(0, y - 22)}px`,
          background: color, color: '#fff',
          font: 'bold 13px/18px sans-serif', padding: '1px 6px', borderRadius: '3px', whiteSpace: 'nowrap',
        });
        tag.style.left = `${right ? x + w + 6 : x + (badge ? badge / 2 + 4 : 0)}px`;
        layer.appendChild(tag);
      }
    }
    document.body.appendChild(layer);
  }, rects);
}

const browser = dryRun ? null : await chromium.launch();
fs.mkdirSync(outDir, { recursive: true });
for (const raw of config.shots) {
  if (only && !only.has(raw.name) && !only.has((() => { try { return resolve(raw.name); } catch { return null; } })())) continue;
  let shot;
  try {
    shot = deep({ ...defaults, ...raw });
  } catch (e) {
    // 예: 트레이스 캡처인데 --var traceId=...를 주지 않았다
    console.log(`${raw.name}: 건너뜀 (${e.message})`);
    continue;
  }
  const target = shotUrl(shot, shot.theme);
  const url = /^(https?|file):/.test(target) ? target : grafana + target;
  const file = path.join(outDir, `${shot.name}.png`);
  console.log(`${shot.name}\n  ${url}`);
  if (dryRun) continue;

  const page = await browser.newPage({ viewport: { width: shot.width, height: shot.height }, deviceScaleFactor: shot.scale ?? 1 });
  try {
    await page.goto(url, { waitUntil: shot.waitUntil || 'networkidle', timeout: 60000 }); // 스트리밍하는 앱(Drilldown)은 "load"
    if (shot.panel) await page.locator('.u-over, [data-testid="data-testid Panel status error"], .panel-empty').first().waitFor({ timeout: 30000 }).catch(() => {});
    if (shot.waitFor) await page.locator(shot.waitFor).first().waitFor({ timeout: 30000 });
    for (const step of shot.steps || []) {
      if (step.click) await page.locator(step.click).first().click();
      if (step.fill) await page.locator(step.fill[0]).first().fill(step.fill[1]);
      if (step.press) await page.keyboard.press(step.press);
      if (step.hover && step.at) {
        // 요소 안의 비율 위치(0~1)에 마우스를 올린다 (예: 그래프의 특정 시각에 툴팁 띄우기)
        const r = await page.locator(step.hover).first().boundingBox();
        await page.mouse.move(r.x + r.width * step.at[0], r.y + r.height * step.at[1]);
      } else if (step.hover) await page.locator(step.hover).first().hover();
      if (step.wait) await page.waitForTimeout(step.wait);
    }
    await page.waitForTimeout(shot.settleMs ?? 1500);

    const area = shot.clip
      ? await page.locator(shot.clip).first().evaluate((e) => e.getBoundingClientRect().toJSON())
      : { x: 0, y: 0, width: shot.width, height: shot.height };
    const rects = [];
    for (const box of shot.boxes || []) {
      const withRange = { ...box, rangeFrom: Number(shot.from), rangeTo: Number(shot.to) };
      for (const r of await boxRects(page, withRange, area)) rects.push({ ...r, label: r.noLabel ? null : box.label, color: box.color || '#e5282b', labelPos: box.labelPos, step: r.noLabel ? null : box.step });
    }
    if (rects.length) await drawBoxes(page, rects);
    await page.screenshot({ path: file, clip: { x: area.x, y: area.y, width: area.width, height: area.height } });
    console.log(`  → ${path.relative(process.cwd(), file)}`);
  } catch (e) {
    // 예: 로그가 없는 실행에서 로그 캡처(waitFor 시간 초과). 그 캡처만 건너뛰고 계속한다
    console.warn(`  ! 실패, 건너뜀: ${e.message.split(String.fromCharCode(10))[0]}`);
  } finally {
    await page.close();
  }
}
await browser?.close();
