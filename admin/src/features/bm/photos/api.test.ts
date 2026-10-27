import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ForbiddenError, SessionExpiredError, setUnauthorizedHandler } from '@/api/client';
import { loadPhotos, preparePhoto, replacePhotos, previewPhoto, validateStoragePut } from './api';
const id = '11111111-1111-4111-8111-111111111111';
const target = { resource: 'listings' as const, id: 17 };
const data = {
  targetVersion: 3,
  detailsRevision: 2,
  photoRevision: 0,
  representativeAssetId: null,
  items: [],
};
const response = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
describe('BM photo API boundary', () => {
  it('distinguishes an expired prepare replay so the upload queue can start a fresh request', async () => {
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockResolvedValue(
          response({
            success: true,
            data: {
              assetId: id,
              uploadUrl: 'https://storage.example.test/a',
              method: 'PUT',
              requiredHeaders: { 'Content-Type': 'image/png' },
              expiresAt: '2000-01-01T00:00:00Z',
            },
          }),
        ),
    );
    await expect(
      preparePhoto(target, {
        clientRequestId: id,
        originalName: 'a.png',
        contentType: 'image/png',
        sizeBytes: 100,
      }),
    ).rejects.toMatchObject({ code: 'CLIENT_PHOTO_GRANT_EXPIRED' });
  });
  beforeEach(() => {
    vi.stubGlobal('window', { location: { origin: 'https://admin.example.test' } });
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=csrf-test' });
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    setUnauthorizedHandler(null);
  });
  it('uses only canonical admin routes, cookies and CSRF without an app JWT', async () => {
    const fetch = vi.fn().mockResolvedValue(response({ success: true, data }));
    vi.stubGlobal('fetch', fetch);
    expect(await loadPhotos(target)).toEqual(data);
    expect(fetch.mock.calls[0][0]).toBe('/api/v1/admin/bm/listings/17/photos');
    expect(fetch.mock.calls[0][1].credentials).toBe('include');
    expect(fetch.mock.calls[0][1].headers.Authorization).toBeUndefined();
    fetch.mockResolvedValueOnce(response({ success: true, data }));
    await replacePhotos(target, {
      clientRequestId: id,
      expectedTargetVersion: 3,
      expectedPhotoRevision: 0,
      orderedItems: [],
      representativeAssetId: null,
      reason: '확인',
    });
    expect(fetch.mock.lastCall?.[1].headers['X-XSRF-TOKEN']).toBe('csrf-test');
    expect(fetch.mock.lastCall?.[1].method).toBe('PUT');
  });
  it('shares session expiry handling for JSON and binary photo requests', async () => {
    const expired = vi.fn();
    setUnauthorizedHandler(expired);
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockImplementation(() =>
          Promise.resolve(response({ success: false, code: 'AUTH_REQUIRED' }, 401)),
        ),
    );
    await expect(loadPhotos(target)).rejects.toBeInstanceOf(SessionExpiredError);
    await expect(previewPhoto(target, id)).rejects.toBeInstanceOf(SessionExpiredError);
    expect(expired).toHaveBeenCalledTimes(2);
  });
  it('does not retry, downgrade or claim success on 403/409/503', async () => {
    const fetch = vi.fn().mockResolvedValue(response({ success: false, code: 'FORBIDDEN' }, 403));
    vi.stubGlobal('fetch', fetch);
    await expect(loadPhotos(target)).rejects.toBeInstanceOf(ForbiddenError);
    expect(fetch).toHaveBeenCalledOnce();
    fetch.mockResolvedValueOnce(response({ success: false, code: 'BM_PHOTO_CONFLICT' }, 409));
    await expect(
      replacePhotos(target, {
        clientRequestId: id,
        expectedTargetVersion: 0,
        expectedPhotoRevision: 0,
        orderedItems: [],
        representativeAssetId: null,
        reason: '확인',
      }),
    ).rejects.toMatchObject({ status: 409 });
    fetch.mockResolvedValueOnce(response({ success: false, code: 'BM_PHOTO_UNAVAILABLE' }, 503));
    await expect(
      preparePhoto(target, {
        clientRequestId: id,
        originalName: 'a.png',
        contentType: 'image/png',
        sizeBytes: 100,
      }),
    ).rejects.toMatchObject({ status: 503 });
    expect(fetch).toHaveBeenCalledTimes(3);
  });
  it('rejects wrong-purpose responses, extra private data and unsafe signed requests', async () => {
    const fetch = vi
      .fn()
      .mockResolvedValue(
        response({ success: true, data: { ...data, secret: 'private', s3Key: 'private' } }),
      );
    vi.stubGlobal('fetch', fetch);
    expect(await loadPhotos(target)).toEqual(data);
    const good = {
      assetId: id,
      uploadUrl: 'https://storage.example.test/a?signature=fixture',
      method: 'PUT',
      requiredHeaders: { 'Content-Type': 'image/png' },
      expiresAt: new Date(Date.now() + 300000).toISOString(),
    };
    expect(() => validateStoragePut(good, 'image/png')).not.toThrow();
    for (const changed of [
      { uploadUrl: 'http://storage.example.test/a' },
      { uploadUrl: 'https://admin.example.test/upload' },
      { uploadUrl: 'https://user:pw@storage.example.test/a' },
      { method: 'POST' },
      { requiredHeaders: { Authorization: 'never-send' } },
      { expiresAt: '2000-01-01T00:00:00Z' },
    ])
      expect(() => validateStoragePut({ ...good, ...changed }, 'image/png')).toThrow();
    fetch.mockResolvedValueOnce(
      response({
        success: true,
        data: {
          ...data,
          items: [
            {
              assetId: id,
              previewPath: 'https://evil.example.test',
              contentType: 'image/svg+xml',
              sizeBytes: 100,
              width: 32,
              height: 16,
              rightsEvidence: null,
            },
          ],
          representativeAssetId: id,
        },
      }),
    );
    await expect(loadPhotos(target)).rejects.toMatchObject({ status: 502 });
  });
});
