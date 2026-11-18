export const detailContext = { placement: 'DETAIL', apartmentId: 101 };
export const viewport = { ne: [127.03, 37.55], sw: [127, 37.53] };
export const listing = (changes = {}) => ({
  listingId: 411,
  apartmentId: 101,
  apartmentName: '옥수 예시 아파트',
  title: '남향 거실 예시 매물',
  officeName: '예시 공인중개사무소',
  priceType: 'ASKING',
  tradeType: 'SALE',
  price: { saleWon: '1450000000' },
  exclusiveArea: '84.95',
  floorDescription: '중층 / 20층',
  moveInDescription: '입주일 협의',
  confirmedOn: '2026-10-20',
  location: { longitude: 127.015, latitude: 37.54 },
  ...changes,
});
export const feedBody = (apartmentId = 101, asOf = '2026-10-26T01:00:00Z') => ({
  success: true,
  code: 'LISTING_FEED_SUCCESS',
  message: '조회 상태',
  data: {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf,
    context: {
      placement: 'DETAIL',
      apartmentId,
      bounds: null,
      filters: {
        tradeType: null,
        minSaleWon: null,
        maxSaleWon: null,
        minDepositWon: null,
        maxDepositWon: null,
        minMonthlyRentWon: null,
        maxMonthlyRentWon: null,
        minAreaM2: null,
        maxAreaM2: null,
      },
    },
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null },
  },
});
