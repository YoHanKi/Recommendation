// EXP-02 k6 스크립트 공통값. 모두 환경변수로 바꿀 수 있다 (run.sh가 넘긴다)
import http from 'k6/http';

export const BASE = __ENV.BASE_URL || 'http://api-exp:8080';
/** 동시에 반납할 대여 수 */
export const N = parseInt(__ENV.N || '20', 10);
/** 워밍업에 쓸 반납 수 (본 측정 전에 반납·PG 호출 지표 시계열을 만들어 둔다) */
export const WARMUP_RETURNS = parseInt(__ENV.WARMUP_RETURNS || '2', 10);
/** 대여와 상관없는 기기 수 (위치 보고 대상, 주변 조회 결과) */
export const EXTRA_DEVICES = parseInt(__ENV.EXTRA_DEVICES || '50', 10);

// 고정 지점: 서울시청 부근. 기기는 이 점 주변 약 300m 안에 깔린다
export const CENTER = { lat: 37.5665, lng: 126.978 };
// 반납 위치 (운영 구역 안, 주차 금지 구역 없음)
export const RETURN_POINT = { lat: 37.567, lng: 126.979 };

export const JSON_HEADERS = { 'Content-Type': 'application/json' };

export function post(path, body, memberId, tags) {
  const headers = Object.assign({}, JSON_HEADERS);
  if (memberId !== undefined) headers['X-Member-Id'] = String(memberId);
  return http.post(`${BASE}${path}`, JSON.stringify(body || {}), { headers, tags, timeout: '120s' });
}

/** 위치 보고 본문. 기기는 고정 지점 주변에서 조금씩 움직인다 */
export function reportBody(i) {
  const jitter = ((i * 7919) % 100) / 1e5;
  return {
    latitude: CENTER.lat + jitter,
    longitude: CENTER.lng - jitter,
    batteryLevel: 80,
    reportedAt: new Date().toISOString(),
  };
}

/** run.sh가 DB에서 뽑아 둔 시드 결과 (rentals: [{rentalId, memberId}], warmupRentals, devices: [deviceId]) */
export function loadSeed() {
  return JSON.parse(open(__ENV.SEED_FILE || './seed.json'));
}
