// EXP-02 워밍업: 본 측정 전에 대상 API를 모두 한 번씩 불러 지표 시계열을 만들어 둔다.
// (Micrometer OTLP 지표는 누적값이라, 시계열의 첫 묶음은 rate()에 잡히지 않을 수 있다. study-log Phase 3 참고)
// run.sh가 이 스크립트 동안 가짜 PG 승인 지연을 0으로 두므로 워밍업 반납은 바로 끝난다.
import http from 'k6/http';
import { check } from 'k6';
import { BASE, CENTER, RETURN_POINT, post, reportBody, loadSeed } from './common.js';

const seed = loadSeed();

export const options = { vus: 1, iterations: 1, summaryTrendStats: ['avg', 'max'] };

export default function () {
  for (let i = 0; i < 20; i++) {
    const res = http.get(`${BASE}/api/v1/devices/nearby?lat=${CENTER.lat}&lng=${CENTER.lng}&radius=500`, { tags: { api: 'nearby' } });
    check(res, { 'nearby 200': (r) => r.status === 200 });
    const deviceId = seed.devices[i % seed.devices.length];
    const rep = post(`/api/v1/devices/${deviceId}/reports`, reportBody(i), undefined, { api: 'report' });
    check(rep, { 'report 204': (r) => r.status === 204 });
  }
  seed.warmupRentals.forEach((r) => {
    const res = post(`/experiments/rentals/${r.rentalId}/return`, { latitude: RETURN_POINT.lat, longitude: RETURN_POINT.lng }, r.memberId, { api: 'return' });
    check(res, { 'warmup return 200': (x) => x.status === 200 });
  });
}
