import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const { filterPartnerCards } = await loadModule('partnerCards');
const card = (id, category, serviceType) => ({
  id,
  category,
  serviceType,
  advertiserName: '가상 업체',
  title: id,
  description: '소개',
  actionLabel: '보기',
  status: 'APPROVED',
  businessActive: true,
  startsAt: '2026-01-01',
  endsAt: '2027-01-01',
  placements: ['detail'],
  regionCodes: ['11680'],
});
const candidates = [
  card('listing', 'LISTING'),
  card('moving', 'SERVICE', 'MOVING_PARTNER'),
  card('interior', 'SERVICE', 'INTERIOR_PARTNER'),
  card('untyped', 'SERVICE'),
  card('wrong', 'SERVICE', 'REAL_ESTATE_BROKER'),
];
test('전체 제휴 필터는 중개 매물과 미확인 업종을 섞지 않고 원래 순서를 보존한다', () => {
  assert.deepEqual(
    filterPartnerCards(candidates, 'ALL').map((c) => c.id),
    ['moving', 'interior'],
  );
  assert.equal(candidates.length, 5);
});
test('이사와 인테리어 필터는 확인된 해당 업종만 표시한다', () => {
  assert.deepEqual(
    filterPartnerCards(candidates, 'MOVING_PARTNER').map((c) => c.id),
    ['moving'],
  );
  assert.deepEqual(
    filterPartnerCards(candidates, 'INTERIOR_PARTNER').map((c) => c.id),
    ['interior'],
  );
});
test('숨김 후 현재 업종에 매칭되는 카드가 없으면 빈 결과를 반환한다', () => {
  assert.deepEqual(
    filterPartnerCards(
      candidates.filter((c) => c.id !== 'moving'),
      'MOVING_PARTNER',
    ),
    [],
  );
  assert.deepEqual(filterPartnerCards([], 'ALL'), []);
  assert.deepEqual(filterPartnerCards(candidates, 'INVALID'), []);
});
