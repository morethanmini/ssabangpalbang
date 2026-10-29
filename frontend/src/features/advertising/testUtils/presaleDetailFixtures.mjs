export const DETAIL_NOW = Date.parse('2026-10-29T07:00:00Z');
export const PHOTO_ID = '7644c7de-1639-470f-b74d-f956d7842581';
export function detailBody() {
  return {
    success: true,
    code: 'CAMPAIGN_DETAIL_SUCCESS',
    data: {
      asOf: '2026-10-29T07:00:00Z',
      advertisement: {
        campaignId: 12,
        revision: 2,
        id: 'presale-12',
        category: 'PRESALE',
        campaignType: 'UNSOLD',
        advertiserName: '예시 광고주',
        title: '서울 분양 안내',
        description: '공식 공고 확인',
        actionLabel: '분양 정보 보기',
        status: 'APPROVED',
        businessActive: true,
        startsAt: '2026-10-01T00:00:00Z',
        endsAt: '2026-11-01T00:00:00Z',
        placements: ['map', 'list'],
        regionCodes: ['11680'],
        location: { longitude: 127.0, latitude: 37.5 },
        secret: 'private',
      },
      presale: {
        campaignId: 12,
        siteName: '서울 예시 단지',
        address: '서울 강남구 예시로',
        supply: { totalUnits: 100, availableUnits: 10, asOf: '2026-10-28', source: '모집 공고' },
        price: {
          minWon: '9007199254740993',
          maxWon: '9007199254740993',
          basis: '84㎡',
          asOf: '2026-10-28',
          source: '모집 공고',
        },
        officialUrl: 'https://presale.example.test/notice',
        officialLinkReviewed: true,
        contract: 'private',
      },
      photoRevision: 3,
      representativePhotoId: PHOTO_ID,
      photos: [
        {
          id: PHOTO_ID,
          contentPath: `/api/v1/advertising/presale-campaigns/12/photos/${PHOTO_ID}/content`,
          contentType: 'image/jpeg',
          width: 1200,
          height: 800,
          storageKey: 'private',
        },
      ],
      budget: 'private',
    },
  };
}
