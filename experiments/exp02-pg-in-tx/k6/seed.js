// EXP-02 시드: 운영 API만으로 데이터를 만든다 (가입 → 면허 → 카드(가짜 PG 빌링키) → 기기 등록 → 대여 → 잠금 해제 응답).
// 개인정보는 누가 봐도 가짜인 값만 쓴다 (이름 "실험회원NN", 휴대폰 0100000NNNN, 면허 11NNNNNNNN10).
// 회원·대여 = N + WARMUP_RETURNS, 기기 = 대여용 + EXTRA_DEVICES. 결과 ID는 run.sh가 DB에서 뽑는다.
import http from 'k6/http';
import { check, fail } from 'k6';
import { BASE, N, WARMUP_RETURNS, EXTRA_DEVICES, CENTER, post } from './common.js';

export const options = {
  vus: 1,
  iterations: 1,
  // 시드 요청은 측정 대상이 아니다
  summaryTrendStats: ['avg', 'max'],
};

function must(res, status, what) {
  if (!check(res, { [`${what} ${status}`]: (r) => r.status === status })) {
    fail(`${what} 실패: ${res.status} ${res.body}`);
  }
  return res.status === 204 ? null : res.json();
}

function pad(n, width) {
  return String(n).padStart(width, '0');
}

/** 기기를 고정 지점 주변 격자(약 30m 간격)에 놓는다 */
function devicePosition(i) {
  const row = Math.floor(i / 10);
  const col = i % 10;
  return { lat: CENTER.lat + (row - 5) * 0.0003, lng: CENTER.lng + (col - 5) * 0.0003 };
}

export default function () {
  const renters = N + WARMUP_RETURNS;

  // 반납은 운영 구역 안에서만 된다: 서울을 덮는 사각형
  must(
    post('/api/v1/zones', {
      name: '실험 운영 구역',
      type: 'OPERATION_AREA',
      vertices: [
        { latitude: 37.4, longitude: 126.8 },
        { latitude: 37.4, longitude: 127.2 },
        { latitude: 37.7, longitude: 127.2 },
        { latitude: 37.7, longitude: 126.8 },
      ],
      speedLimitKmh: null,
    }),
    201,
    '운영 구역',
  );

  const deviceIds = [];
  for (let i = 0; i < renters + EXTRA_DEVICES; i++) {
    const p = devicePosition(i);
    const body = must(
      post('/api/v1/devices', { serialNumber: `EXP-${pad(i + 1, 4)}`, latitude: p.lat, longitude: p.lng, batteryLevel: 90 }),
      201,
      '기기 등록',
    );
    deviceIds.push(body.deviceId);
  }

  for (let i = 0; i < renters; i++) {
    const no = i + 1;
    const member = must(
      post('/api/v1/members', {
        identityToken: `fake:실험회원${pad(no, 2)}:20000101:0100000${pad(no, 4)}`,
        agreedTerms: ['SERVICE', 'PRIVACY_COLLECTION', 'LOCATION_BASED_SERVICE'],
      }),
      201,
      '가입',
    );
    const memberId = member.memberId;
    must(post('/api/v1/members/me/license', { licenseNumber: `11${pad(no, 8)}10`, uniqueIdConsent: true }, memberId), 200, '면허');
    const reg = must(post('/api/v1/members/me/payment-methods/registrations', {}, memberId), 201, '카드 등록 시작');
    must(post('/api/v1/members/me/payment-methods', { registrationId: reg.registrationId, authToken: `auth-exp-${no}` }, memberId), 201, '카드 등록 완료');

    const deviceId = deviceIds[i];
    must(post('/api/v1/rentals', { deviceId }, memberId), 201, '대여');
    // 기기가 잠금 해제 명령을 가져가 성공 응답 → 대여 ACTIVE
    const commands = http.get(`${BASE}/api/v1/devices/${deviceId}/commands`).json();
    commands
      .filter((c) => c.type === 'UNLOCK')
      .forEach((c) => must(post(`/api/v1/devices/${deviceId}/commands/${c.commandId}/ack`, { success: true }), 204, '잠금 해제 응답'));
  }
}
