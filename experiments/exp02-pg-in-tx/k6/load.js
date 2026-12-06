// EXP-02 본 부하: 배경 트래픽(주변 조회·위치 보고, 일정 도착률) 위에서 RETURN_AT 시점에 반납 N건을 동시에 보낸다.
// 반납과 상관없는 API가 함께 느려지는지(커넥션 풀을 같이 쓰므로)를 본다.
//   NEARBY_RPS (20)  주변 조회 초당 요청 수
//   REPORT_RPS (20)  위치 보고 초당 요청 수 (대여와 상관없는 기기에 돌아가며)
//   N (20)           동시 반납 수
//   RETURN_AT (30s)  반납을 보내는 시각 (시작 기준)
//   DURATION (150s)  배경 트래픽 전체 길이
//   PRE_VUS (1000)   시나리오마다 미리 만들어 둘 VU. 응답이 막혀도 도착률을 지키려면 VU가 더 필요하다
//                    (20rps × 40초 대기 ≈ 800). k6가 도중에 VU를 만들다 못 따라가면 dropped_iterations가 생긴다
//   MAX_VUS (1500)   시나리오마다 늘어날 수 있는 VU 상한
import http from 'k6/http';
import exec from 'k6/execution';
import { check } from 'k6';
import { BASE, N, CENTER, RETURN_POINT, post, reportBody, loadSeed } from './common.js';

const seed = loadSeed();
const NEARBY_RPS = parseInt(__ENV.NEARBY_RPS || '20', 10);
const REPORT_RPS = parseInt(__ENV.REPORT_RPS || '20', 10);
const RETURN_AT = __ENV.RETURN_AT || '30s';
const DURATION = __ENV.DURATION || '150s';
const PRE_VUS = parseInt(__ENV.PRE_VUS || '1000', 10);
const MAX_VUS = parseInt(__ENV.MAX_VUS || '1500', 10);

if (seed.rentals.length < N) throw new Error(`시드 대여 ${seed.rentals.length}건 < N=${N}`);

export const options = {
  discardResponseBodies: true,
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max', 'count'],
  scenarios: {
    nearby: {
      executor: 'constant-arrival-rate',
      exec: 'nearby',
      rate: NEARBY_RPS,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: PRE_VUS,
      maxVUs: MAX_VUS,
    },
    reports: {
      executor: 'constant-arrival-rate',
      exec: 'report',
      rate: REPORT_RPS,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: PRE_VUS,
      maxVUs: MAX_VUS,
    },
    returns: {
      executor: 'per-vu-iterations',
      exec: 'returnDevice',
      vus: N,
      iterations: 1,
      startTime: RETURN_AT,
      maxDuration: '170s',
    },
  },
  // 하위 지표(api 태그별)를 요약에 나오게 하려고 거는 형식상 임계값. 판정에는 쓰지 않는다
  thresholds: {
    'http_req_duration{api:nearby}': ['max>=0'],
    'http_req_duration{api:report}': ['max>=0'],
    'http_req_duration{api:return}': ['max>=0'],
    'http_req_failed{api:nearby}': ['rate>=0'],
    'http_req_failed{api:report}': ['rate>=0'],
    'http_req_failed{api:return}': ['rate>=0'],
    'dropped_iterations': ['count>=0'],
  },
};

export function nearby() {
  const res = http.get(`${BASE}/api/v1/devices/nearby?lat=${CENTER.lat}&lng=${CENTER.lng}&radius=500`, {
    tags: { api: 'nearby' },
    timeout: '120s',
  });
  check(res, { 'nearby 200': (r) => r.status === 200 }, { api: 'nearby' });
}

export function report() {
  const i = exec.scenario.iterationInTest;
  const deviceId = seed.devices[i % seed.devices.length];
  const res = post(`/api/v1/devices/${deviceId}/reports`, reportBody(i), undefined, { api: 'report' });
  check(res, { 'report 204': (r) => r.status === 204 }, { api: 'report' });
}

export function returnDevice() {
  const r = seed.rentals[exec.scenario.iterationInTest];
  const res = post(
    `/experiments/rentals/${r.rentalId}/return`,
    { latitude: RETURN_POINT.lat, longitude: RETURN_POINT.lng },
    r.memberId,
    { api: 'return' },
  );
  check(res, { 'return 200': (x) => x.status === 200 }, { api: 'return' });
}
