import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/client';
import { runPhotoUpload, type ResumableUpload } from './photoUpload';
import type { BmPhotoApi, UploadResponse } from './types';
const assetId = '11111111-1111-4111-8111-111111111111',
  newId = '22222222-2222-4222-8222-222222222222';
const target = { resource: 'listings' as const, id: 17 };
const grant = (id = assetId): UploadResponse => ({
  assetId: id,
  uploadUrl: 'https://storage.example.test/upload',
  method: 'PUT',
  requiredHeaders: { 'Content-Type': 'image/png' },
  expiresAt: new Date(Date.now() + 300000).toISOString(),
});
const ready = (id = assetId) => ({
  assetId: id,
  state: 'READY' as const,
  previewPath: '',
  contentType: 'image/png' as const,
  sizeBytes: 3,
  width: 1,
  height: 1,
});
function job(): ResumableUpload {
  return {
    file: new File(['png'], 'a.png', { type: 'image/png' }),
    prepareId: crypto.randomUUID(),
    completeId: crypto.randomUUID(),
  };
}
function fixture() {
  return {
    prepare: vi.fn().mockResolvedValue(grant()),
    put: vi.fn().mockResolvedValue(undefined),
    complete: vi.fn().mockResolvedValue(ready()),
    cancel: vi.fn().mockResolvedValue(undefined),
  } as unknown as BmPhotoApi;
}
describe('production upload queue resume', () => {
  it('recovers a lost PREPARE response whose server replay is already expired', async () => {
    const api = fixture(),
      work = job(),
      oldId = work.prepareId;
    (api.prepare as ReturnType<typeof vi.fn>)
      .mockRejectedValueOnce(new ApiError(409, 'CLIENT_PHOTO_GRANT_EXPIRED', 'expired'))
      .mockResolvedValueOnce(grant());
    expect(
      (
        await runPhotoUpload(
          api,
          target,
          work,
          new AbortController().signal,
          () => {},
          () => {},
        )
      ).state,
    ).toBe('READY');
    expect(work.prepareId).not.toBe(oldId);
    expect(api.prepare).toHaveBeenCalledTimes(2);
  });
  for (const committed of [true, false])
    it(`resumes COMPLETE without another PREPARE/PUT after ${committed ? 'READY commit with lost response' : 'temporary complete outage'}`, async () => {
      const api = fixture(),
        work = job();
      let calls = 0;
      api.complete = vi.fn(async () => {
        if (calls++ === 0) {
          if (committed)
            (api.prepare as ReturnType<typeof vi.fn>).mockRejectedValue(
              new ApiError(503, null, 'READY has no grant'),
            );
          throw new ApiError(503, null, 'lost response');
        }
        return ready();
      });
      await expect(
        runPhotoUpload(
          api,
          target,
          work,
          new AbortController().signal,
          () => {},
          () => {},
        ),
      ).rejects.toMatchObject({ status: 503 });
      const result = await runPhotoUpload(
        api,
        target,
        work,
        new AbortController().signal,
        () => {},
        () => {},
      );
      expect(result.state).toBe('READY');
      expect(result.assetId).toBe(assetId);
      expect(api.prepare).toHaveBeenCalledTimes(1);
      expect(api.put).toHaveBeenCalledTimes(1);
      expect(api.complete).toHaveBeenLastCalledWith(
        target,
        assetId,
        work.completeId,
        expect.any(AbortSignal),
      );
    });
  it('replaces an expired unconsumed grant with a new request UUID instead of replaying it forever', async () => {
    const api = fixture(),
      work = job(),
      oldPrepare = work.prepareId;
    work.prepared = { ...grant(), expiresAt: '2000-01-01T00:00:00Z' };
    work.assetId = assetId;
    (api.prepare as ReturnType<typeof vi.fn>).mockResolvedValue(grant(newId));
    (api.complete as ReturnType<typeof vi.fn>).mockResolvedValue(ready(newId));
    const result = await runPhotoUpload(
      api,
      target,
      work,
      new AbortController().signal,
      () => {},
      () => {},
    );
    expect(result.assetId).toBe(newId);
    expect(work.prepareId).not.toBe(oldPrepare);
    expect(api.cancel).toHaveBeenCalledWith(target, assetId, expect.any(AbortSignal));
    expect(api.put).toHaveBeenCalledWith(
      expect.objectContaining({ assetId: newId }),
      work.file,
      expect.anything(),
    );
  });
  it('does not discard a successful PUT just because its old grant has expired', async () => {
    const api = fixture(),
      work = job();
    work.prepared = { ...grant(), expiresAt: '2000-01-01T00:00:00Z' };
    work.assetId = assetId;
    work.uploaded = true;
    expect(
      (
        await runPhotoUpload(
          api,
          target,
          work,
          new AbortController().signal,
          () => {},
          () => {},
        )
      ).state,
    ).toBe('READY');
    expect(api.prepare).not.toHaveBeenCalled();
    expect(api.put).not.toHaveBeenCalled();
    expect(api.cancel).not.toHaveBeenCalled();
  });
  it('cannot continue PUT/COMPLETE after cancellation during PREPARE', async () => {
    const api = fixture(),
      work = job(),
      controller = new AbortController();
    api.prepare = vi.fn(async () => {
      controller.abort();
      return grant();
    });
    await expect(
      runPhotoUpload(
        api,
        target,
        work,
        controller.signal,
        () => {},
        () => {},
      ),
    ).rejects.toMatchObject({ name: 'AbortError' });
    expect(api.put).not.toHaveBeenCalled();
    expect(api.complete).not.toHaveBeenCalled();
  });
});
