import { ApiError } from '@/api/client';
import type { AssetResponse, BmPhotoApi, TargetRef, UploadResponse } from './types';
export interface ResumableUpload {
  file: File;
  prepareId: string;
  completeId: string;
  assetId?: string;
  prepared?: UploadResponse;
  uploaded?: boolean;
}
/** Upload execution used by the editor queue. */
export async function runPhotoUpload(
  api: BmPhotoApi,
  target: TargetRef,
  job: ResumableUpload,
  signal: AbortSignal,
  onPhase: (phase: 'uploading' | 'verifying') => void,
  onProgress: (percent: number) => void,
): Promise<AssetResponse> {
  const live = () => {
    if (signal.aborted) throw new DOMException('Aborted', 'AbortError');
  };
  const renew = () => {
    job.prepared = undefined;
    job.assetId = undefined;
    job.prepareId = crypto.randomUUID();
    job.completeId = crypto.randomUUID();
  };
  live();
  if (!job.uploaded) {
    onPhase('uploading');
    if (job.prepared && Date.parse(job.prepared.expiresAt) <= Date.now()) {
      // This grant was never successfully PUT. The abandoned asset remains covered by server TTL cleanup.
      await api.cancel(target, job.prepared.assetId, signal);
      live();
      renew();
    }
    const prepare = () =>
      api.prepare(
        target,
        {
          clientRequestId: job.prepareId,
          originalName: job.file.name,
          contentType: job.file.type as 'image/jpeg' | 'image/png',
          sizeBytes: job.file.size,
        },
        signal,
      );
    if (!job.prepared) {
      try {
        job.prepared = await prepare();
      } catch (error) {
        if (!(error instanceof ApiError) || error.code !== 'CLIENT_PHOTO_GRANT_EXPIRED')
          throw error;
        live();
        renew();
        job.prepared = await prepare();
      }
    }
    job.assetId = job.prepared.assetId;
    live();
    await api.put(job.prepared, job.file, { signal, onProgress });
    job.uploaded = true;
    live();
  }
  if (!job.assetId) throw new Error('사진 업로드 상태를 확인해 주세요.');
  onPhase('verifying');
  const result = await api.complete(target, job.assetId, job.completeId, signal);
  live();
  return result;
}
