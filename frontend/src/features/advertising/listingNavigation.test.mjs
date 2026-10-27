import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { listing } from './testUtils/listingFixtures.mjs';
const {
  listingNavigationTargets,
  filterListingModels,
  changeListingTradeType,
  listingModelsFromSponsored,
} = await loadModule('listingModel');
test('매물과 단지는 서로 다른 정확한 ID로 이동한다', () => {
  assert.deepEqual(listingNavigationTargets(listing()), {
    listing: { pathname: '/(app)/listing/[id]', params: { id: '411' } },
    apartment: { pathname: '/(app)/apartment/[id]', params: { id: '101' } },
  });
  assert.equal(listingNavigationTargets(listing({ listingId: Number.MAX_SAFE_INTEGER + 1 })), null);
  assert.equal(listingNavigationTargets(listing({ apartmentId: -1 })), null);
});
test('유형을 바꾸면 이전 가격 조건을 버리되 면적은 보존하고 같은 유형 선택은 유지한다', () => {
  assert.deepEqual(
    changeListingTradeType(
      { tradeType: 'JEONSE', minDepositWon: '500000000', minAreaM2: '84' },
      'SALE',
    ),
    { tradeType: 'SALE', minAreaM2: '84' },
  );
  assert.deepEqual(changeListingTradeType({ tradeType: 'SALE', minSaleWon: '100' }, undefined), {});
  assert.deepEqual(changeListingTradeType({ tradeType: 'SALE', minSaleWon: '100' }, 'SALE'), {
    tradeType: 'SALE',
    minSaleWon: '100',
  });
});
test('정렬·필터·숨김 후에도 행 인덱스가 아닌 실제 매물/단지 ID를 사용한다', () => {
  const items = [
    listing({ listingId: 412 }),
    listing(),
    listing({ listingId: 413, apartmentId: 102 }),
  ];
  const rows = filterListingModels(items, { placement: 'DETAIL', apartmentId: 101 }, {}, [
    'listing-411',
  ]);
  assert.deepEqual(
    rows.map((x) => listingNavigationTargets(x).listing.params.id),
    ['412'],
  );
  assert.deepEqual(
    rows.map((x) => listingNavigationTargets(x).apartment.params.id),
    ['101'],
  );
});
test('공용 광고에서 매물 ID와 연결 단지가 맞는 구조화 모델만 사용한다', () => {
  const ad = { category: 'LISTING', id: 'listing-411', apartmentIds: [101], listing: listing() };
  assert.deepEqual(
    listingModelsFromSponsored([ad]).map((x) => x.listingId),
    [411],
  );
  assert.deepEqual(
    listingModelsFromSponsored([
      { ...ad, id: 'listing-412' },
      { ...ad, apartmentIds: [102] },
      { ...ad, category: 'SERVICE' },
      { ...ad, listing: { ...listing(), sourceEvidence: 'private' } },
    ]),
    [],
  );
});
