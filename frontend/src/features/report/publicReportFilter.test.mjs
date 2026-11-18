import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  DEFAULT_PUBLIC_REPORT_FILTER as D,
  MAX_RANGE_DAYS,
  activeConditionCount,
  applyDraft,
  cancelDraft,
  createModalState,
  describeActiveConditions,
  editDraft,
  isFilterEmpty,
  resetDraft,
  selectApartment,
  selectCity,
  selectDistrict,
  setDateRange,
  validatePublicReportFilter,
} from './publicReportFilter.ts';

const TODAY = '2026-10-28';
const check = (f) => validatePublicReportFilter(f, TODAY);

test('기본값은 조건 없음이고 검증을 통과한다', () => {
  assert.equal(isFilterEmpty(D), true);
  assert.equal(activeConditionCount(D), 0);
  assert.deepEqual(check(D), []);
});

test('기간 경계: 하루짜리·오늘까지는 허용, 역전·미래는 거부', () => {
  assert.deepEqual(check(setDateRange(D, '2026-10-28', '2026-10-28')), []);
  assert.deepEqual(check(setDateRange(D, null, '2026-10-28')), []);
  assert.deepEqual(check(setDateRange(D, '2026-10-29', '2026-10-28')), ['RANGE_REVERSED', 'RANGE_IN_FUTURE']);
  assert.deepEqual(check(setDateRange(D, '2026-10-01', '2026-10-29')), ['RANGE_IN_FUTURE']);
  assert.deepEqual(check(setDateRange(D, '2026-10-29', null)), ['RANGE_IN_FUTURE']);
});

test('존재하지 않는 날짜와 형식 오류는 INVALID_DATE', () => {
  assert.deepEqual(check(setDateRange(D, '2026-02-30', null)), ['INVALID_DATE']);
  assert.deepEqual(check(setDateRange(D, '2026-1-5', null)), ['INVALID_DATE']);
  assert.deepEqual(check(setDateRange(D, null, 'abc')), ['INVALID_DATE']);
  assert.deepEqual(check(setDateRange(D, '2028-02-29', null)).includes('INVALID_DATE'), false);
});

test('기간 한도: 366일은 허용, 367일은 거부', () => {
  assert.equal(MAX_RANGE_DAYS, 366);
  assert.deepEqual(check(setDateRange(D, '2025-10-28', '2026-10-28')), []); // 366일(양 끝 포함)
  assert.deepEqual(check(setDateRange(D, '2025-10-27', '2026-10-28')), ['RANGE_TOO_LONG']);
});

test('상위 조건 없이 하위 조건만 있으면 거부', () => {
  assert.deepEqual(check({ ...D, districtCode: '11200' }), ['DISTRICT_REQUIRES_CITY']);
  assert.deepEqual(check({ ...D, cityCode: '11', apartmentId: 5 }), ['APARTMENT_REQUIRES_DISTRICT']);
  assert.deepEqual(check({ ...D, cityCode: '11', districtCode: '11200', apartmentId: 5 }), []);
});

test('시·구를 바꾸면 하위 선택이 해제되고 같은 값이면 그대로다', () => {
  const full = { ...D, cityCode: '11', districtCode: '11200', apartmentId: 5 };
  assert.deepEqual(selectCity(full, '26'), { ...D, cityCode: '26' });
  assert.equal(selectCity(full, '11'), full);
  assert.deepEqual(selectDistrict(full, '11140'), { ...full, districtCode: '11140', apartmentId: null });
  assert.equal(selectDistrict(full, '11200'), full);
  assert.equal(selectApartment(full, 7).apartmentId, 7);
  assert.deepEqual(selectCity(full, null), D);
});

test('모달: 취소는 초안을 버리고, 초기화는 초안만 바꾸며, 적용 전엔 적용값이 유지된다', () => {
  const applied = { ...D, cityCode: '11', districtCode: '11200' };
  let state = createModalState(applied);
  state = editDraft(state, selectApartment(state.draft, 9));
  assert.equal(state.applied, applied);
  assert.equal(state.draft.apartmentId, 9);

  assert.deepEqual(cancelDraft(state), { applied, draft: applied });

  const reset = resetDraft(state);
  assert.equal(reset.applied, applied);
  assert.deepEqual(reset.draft, D);

  const applyReset = applyDraft(reset, TODAY);
  assert.equal(applyReset.ok, true);
  assert.deepEqual(applyReset.state.applied, D);
});

test('적용은 검증 실패 시 적용값을 바꾸지 않고 오류를 돌려준다', () => {
  const state = editDraft(createModalState(D), setDateRange(D, '2026-10-29', '2026-10-01'));
  const result = applyDraft(state, TODAY);
  assert.equal(result.ok, false);
  assert.deepEqual(result.errors, ['RANGE_REVERSED', 'RANGE_IN_FUTURE']);
  assert.equal(state.applied, D);
});

test('활성 조건 수와 칩 라벨(날짜 기준 명시, 이름 조회 폴백, 정렬)', () => {
  const f = {
    ...D,
    dateBasis: 'CREATED',
    from: '2026-10-01',
    to: null,
    cityCode: '11',
    districtCode: '11200',
    apartmentId: 5,
    sort: 'OLDEST',
  };
  assert.equal(activeConditionCount(f), 4);
  assert.deepEqual(describeActiveConditions(f), ['작성일 2026-10-01 ~ 오늘', '11', '11200', '단지 5', '오래된 순']);
  assert.deepEqual(
    describeActiveConditions(f, {
      city: () => '서울특별시',
      district: () => '성동구',
      apartment: () => '래미안 옥수',
    }),
    ['작성일 2026-10-01 ~ 오늘', '서울특별시', '성동구', '래미안 옥수', '오래된 순'],
  );
  assert.deepEqual(describeActiveConditions(D), []);
});
