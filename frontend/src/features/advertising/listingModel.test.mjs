import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { listing, viewport, detailContext } from './testUtils/listingFixtures.mjs';
const { normalizeListingFilters, normalizeListingCard, filterListingModels, formatListingPrice } =
  await loadModule('listingModel');

test('원화 필터는 안전 정수보다 큰 값도 정확한 문자열이고 미입력은 0원이 아니다', () => {
  assert.deepEqual(
    normalizeListingFilters({
      tradeType: 'SALE',
      minSaleWon: '9007199254740993',
      maxSaleWon: '',
      minAreaM2: '84.00',
    }),
    { tradeType: 'SALE', minSaleWon: '9007199254740993', minAreaM2: '84' },
  );
  assert.deepEqual(normalizeListingFilters({ tradeType: null, minSaleWon: null }), {});
  assert.deepEqual(
    normalizeListingFilters({
      tradeType: 'MONTHLY_RENT',
      minDepositWon: '0',
      maxMonthlyRentWon: '1500000',
    }),
    { tradeType: 'MONTHLY_RENT', minDepositWon: '0', maxMonthlyRentWon: '1500000' },
  );
});
test('유형과 맞지 않는 가격·역전 범위·부정확한 면적·숫자 변환은 거부한다', () => {
  for (const value of [
    { minSaleWon: '1' },
    { tradeType: 'JEONSE', minSaleWon: '1' },
    { tradeType: 'SALE', minDepositWon: '1' },
    { tradeType: 'OTHER' },
    { tradeType: 'SALE', minSaleWon: '2', maxSaleWon: '1' },
    { minAreaM2: '85', maxAreaM2: '84.99' },
    { minAreaM2: '84.001' },
    { minAreaM2: '84.000' },
    { minAreaM2: '0' },
    { minAreaM2: '9999999999.99' },
    ...['-1', '01', '1e3', ' 1', '1 ', '1.5', '1000000000000000000', 100].map((minSaleWon) => ({
      tradeType: 'SALE',
      minSaleWon,
    })),
    { memberId: '1' },
  ])
    assert.equal(normalizeListingFilters(value), null, JSON.stringify(value));
});
test('표시 모델은 호가·타입별 필수 가격·실제 날짜만 받고 누락 금액을 생성하지 않는다', () => {
  assert.equal(normalizeListingCard(listing()).price.saleWon, '1450000000');
  const rent = listing({
    tradeType: 'MONTHLY_RENT',
    price: { depositWon: '0', monthlyRentWon: '1000000' },
  });
  assert.equal(normalizeListingCard(rent).price.depositWon, '0');
  for (const invalid of [
    listing({ priceType: 'TRANSACTION' }),
    listing({ price: { saleWon: '0' } }),
    listing({ listingId: 0 }),
    listing({ price: { saleWon: 1450000000 } }),
    listing({ confirmedOn: '2026-02-30' }),
    listing({ sourceEvidence: 'private' }),
    listing({ tradeType: 'MONTHLY_RENT', price: { monthlyRentWon: '1000000' } }),
  ])
    assert.equal(normalizeListingCard(invalid), null);
});
test('같은 단지의 서로 다른 매물은 남기고 동일 매물과 숨김만 제거한다', () => {
  const input = [
    listing(),
    listing({ listingId: 412 }),
    listing(),
    listing({ listingId: 413, apartmentId: 102 }),
  ];
  assert.deepEqual(
    filterListingModels(input, detailContext, {}, []).map((x) => x.listingId),
    [411, 412],
  );
  assert.deepEqual(
    filterListingModels(input, detailContext, {}, ['listing-411']).map((x) => x.listingId),
    [412],
  );
});
test('매물 데이터가 주입되어도 지도·지도 목록·찜에는 카드를 만들지 않는다', () => {
  const input = [
    listing(),
    listing({ listingId: 412, location: { longitude: 128, latitude: 37.54 } }),
    listing({ listingId: 413, location: undefined }),
  ];
  for (const context of [
    { placement: 'MAP', bounds: viewport },
    { placement: 'LIST', bounds: viewport },
    { placement: 'FAVORITES' },
  ])
    assert.deepEqual(filterListingModels(input, context, {}, [], new Set([101])), []);
});
test('유형·가격·면적 필터는 조합되어 적용되며 부분 가격은 통과하지 않는다', () => {
  const rows = [
    listing(),
    listing({ listingId: 412, tradeType: 'JEONSE', price: { depositWon: '700000000' } }),
    listing({ listingId: 413, exclusiveArea: '59.9' }),
  ];
  assert.deepEqual(
    filterListingModels(
      rows,
      detailContext,
      { tradeType: 'SALE', minSaleWon: '1400000000', minAreaM2: '80' },
      [],
    ).map((x) => x.listingId),
    [411],
  );
  assert.deepEqual(
    filterListingModels(
      rows,
      detailContext,
      { tradeType: 'JEONSE', maxDepositWon: '600000000' },
      [],
    ),
    [],
  );
});
test('가격 표시는 부동소수점 반올림 없이 원 단위까지 보존한다', () => {
  assert.equal(formatListingPrice(listing()), '매매 14억 5,000만원');
  assert.equal(
    formatListingPrice(listing({ price: { saleWon: '9007199254740993' } })),
    '매매 90,071,992억 5,474만 993원',
  );
  assert.equal(
    formatListingPrice(
      listing({ tradeType: 'MONTHLY_RENT', price: { depositWon: '0', monthlyRentWon: '1000000' } }),
    ),
    '월세 0원 / 100만원',
  );
});
