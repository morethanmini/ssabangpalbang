import { feedBody, listing } from './listingFixtures.mjs';
export const stamp = '2026-10-30T01:00:00Z';
export const publicItem = (changes = {}) => {
  const { location, ...item } = listing();
  return {
    ...item,
    revision: 1,
    status: 'APPROVED',
    businessActive: true,
    validUntil: null,
    ...changes,
  };
};
export const liveFeed = (items = [publicItem()], changes = {}) => {
  const body = feedBody(101, stamp);
  return { ...body, data: { ...body.data, mode: 'LIVE', displayEnabled: true, items, ...changes } };
};
export const photoId = '123e4567-e89b-42d3-a456-426614174000';
export const detailBody = (changes = {}) => ({
  success: true,
  code: 'LISTING_DETAIL_SUCCESS',
  data: {
    asOf: stamp,
    item: publicItem(),
    photoRevision: 2,
    representativePhotoId: photoId,
    photos: [
      {
        id: photoId,
        contentPath: `/api/v1/advertising/listings/411/photos/${photoId}/content`,
        contentType: 'image/jpeg',
        width: 800,
        height: 600,
      },
    ],
    ...changes,
  },
});
