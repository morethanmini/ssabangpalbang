import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  buildPlaceSearchDisplay,
  formatStraightDistance,
  kakaoMapUrlOrNull,
  MAX_VISIBLE_PLACES,
  shortCategory,
} from './chatbotPlaces.ts';

const place = (id, extra = {}) => ({
  placeId: String(id),
  name: `편의점 ${id}`,
  category: '가정,생활 > 편의점 > GS25',
  address: '서울 성동구 독서당로 1',
  latitude: 37.54,
  longitude: 127.01,
  distanceMeters: 120,
  placeUrl: `https://place.map.kakao.com/${id}`,
  ...extra,
});

const found = (places, extra = {}) => ({
  status: 'FOUND',
  facilityLabel: '편의점',
  locationBasis: 'APARTMENT_CENTER',
  radiusMeters: 2000,
  provider: 'KAKAO_LOCAL',
  retrievedAt: '2026-11-09T16:00:00+09:00',
  notice: null,
  places,
  ...extra,
});

test('장소 질문 답변이 아니면 카드가 없다', () => {
  assert.equal(buildPlaceSearchDisplay(undefined), null);
  assert.equal(buildPlaceSearchDisplay(null), null);
});

test('기준점과 출처를 머리말에 표시한다', () => {
  assert.equal(buildPlaceSearchDisplay(found([place(1)])).title, '단지 중심 기준 편의점 · 카카오맵 검색');
  assert.equal(
    buildPlaceSearchDisplay(found([place(1)], { locationBasis: 'CURRENT_LOCATION' })).title,
    '내 위치 기준 편의점 · 카카오맵 검색',
  );
});

test('결과 없음과 외부 실패는 다른 문구다', () => {
  const none = buildPlaceSearchDisplay(found([], { status: 'NO_RESULT' }));
  const down = buildPlaceSearchDisplay(found([], { status: 'UNAVAILABLE', reason: 'QUOTA_EXCEEDED', retryable: true }));
  assert.equal(none.message, '2km 안 편의점 검색 결과가 없어요.');
  assert.equal(down.message, '지금은 주변 장소를 확인하지 못했어요. 잠시 후 다시 질문해 주세요.');
  assert.notEqual(none.message, down.message);
  assert.deepEqual(none.places, []);
  assert.deepEqual(down.places, []);
});

test('장소 값은 서버 응답 그대로 쓰고 지도는 카카오맵 장소 페이지만 연다', () => {
  const display = buildPlaceSearchDisplay(
    found([place(26338954), place(2, { placeUrl: 'https://evil.example.com/2' }), place(3, { placeUrl: null })]),
  );
  assert.equal(display.message, null);
  assert.equal(display.places[0].placeId, '26338954');
  assert.equal(display.places[0].name, '편의점 26338954');
  assert.equal(display.places[0].mapUrl, 'https://place.map.kakao.com/26338954');
  assert.equal(display.places[1].mapUrl, null);
  assert.equal(display.places[2].mapUrl, null);
});

test('ID·이름이 없거나 중복인 장소는 빼고 남은 게 없으면 결과 없음으로 안내한다', () => {
  const display = buildPlaceSearchDisplay(found([place(1), place(1), { name: '아이디 없음' }, place(2, { name: ' ' })]));
  assert.deepEqual(
    display.places.map((p) => p.placeId),
    ['1'],
  );
  assert.equal(buildPlaceSearchDisplay(found([{ name: 'x' }])).message, '2km 안 편의점 검색 결과가 없어요.');
});

test('5곳을 넘으면 나머지 개수를 알려 준다', () => {
  const display = buildPlaceSearchDisplay(found(Array.from({ length: 8 }, (_, i) => place(i + 1))));
  assert.equal(display.places.length, 8);
  assert.equal(display.hiddenCount, 8 - MAX_VISIBLE_PLACES);
});

test('학교 안내를 그대로 보여 준다', () => {
  const notice = '가까운 학교가 배정학교는 아닙니다. 배정 여부는 관할 교육청에서 확인해 주세요.';
  assert.equal(buildPlaceSearchDisplay(found([place(1)], { notice })).notice, notice);
});

test('거리는 직선거리로 표기한다(도보 거리가 아니다)', () => {
  assert.equal(formatStraightDistance(120), '직선 120m');
  assert.equal(formatStraightDistance(1530), '직선 1.5km');
  assert.equal(formatStraightDistance(-1), '');
  assert.equal(formatStraightDistance('120'), '');
});

test('내 위치 기준(100m 반올림) 거리는 "약"으로 표기한다', () => {
  assert.equal(formatStraightDistance(300, true), '직선 약 300m');
  assert.equal(formatStraightDistance(0, true), '직선 100m 이내');
  assert.equal(formatStraightDistance(1500, true), '직선 약 1.5km');
  const display = buildPlaceSearchDisplay(
    found([place(1, { distanceMeters: 300 })], { locationBasis: 'CURRENT_LOCATION', distanceRoundingMeters: 100 }),
  );
  assert.equal(display.places[0].distanceLabel, '직선 약 300m');
  assert.equal(buildPlaceSearchDisplay(found([place(1)])).places[0].distanceLabel, '직선 120m');
});

test('지도 주소 허용 목록과 분류 표기', () => {
  assert.equal(kakaoMapUrlOrNull('https://place.map.kakao.com/123'), 'https://place.map.kakao.com/123');
  assert.equal(kakaoMapUrlOrNull('http://place.map.kakao.com/123'), null);
  assert.equal(kakaoMapUrlOrNull('https://place.map.kakao.com.evil.com/1'), null);
  assert.equal(kakaoMapUrlOrNull('javascript:alert(1)'), null);
  assert.equal(shortCategory('가정,생활 > 편의점 > GS25'), 'GS25');
  assert.equal(shortCategory(null), null);
});
