import { ApiError, request, requestBlob } from '@/api/client';
import { isUuid, MAX_BYTES, MAX_PHOTOS } from './photoDraft';
import type {
  AssetResponse,
  BmPhotoApi,
  ImageType,
  Photo,
  PhotoMetadata,
  PhotoSet,
  PrepareRequest,
  PutOptions,
  ReplaceRequest,
  TargetRef,
  UploadResponse,
} from './types';

const invalid = () => new ApiError(502, null, '사진 응답을 확인할 수 없어요. 다시 불러와 주세요.');
function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw invalid();
  return value as Record<string, unknown>;
}
function integer(value: unknown, min = 0, max = Number.MAX_SAFE_INTEGER): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < min || value > max)
    throw invalid();
  return value;
}
function uuid(value: unknown): string {
  if (!isUuid(value)) throw invalid();
  return value;
}
function path(target: TargetRef) {
  if (
    !['presale-campaigns', 'partners', 'listings'].includes(target.resource) ||
    !Number.isSafeInteger(target.id) ||
    target.id < 1
  )
    throw new Error('저장된 광고를 선택해 주세요.');
  return `/bm/${target.resource}/${target.id}/photos`;
}
function metadata(input: unknown, target: TargetRef): PhotoMetadata {
  const item = object(input),
    assetId = uuid(item.assetId);
  if (item.contentType !== 'image/jpeg' && item.contentType !== 'image/png') throw invalid();
  const width = integer(item.width, 1, 24000000),
    height = integer(item.height, 1, 24000000);
  if (width * height > 24000000) throw invalid();
  return {
    assetId,
    previewPath: `/api/v1/admin${path(target)}/${assetId}/content`,
    contentType: item.contentType,
    sizeBytes: integer(item.sizeBytes, 1, MAX_BYTES),
    width,
    height,
  };
}
function photoSet(value: unknown, target: TargetRef): PhotoSet {
  const data = object(value);
  if (!Array.isArray(data.items) || data.items.length > MAX_PHOTOS) throw invalid();
  const items: Photo[] = data.items.map((value) => {
    const item = object(value);
    if (
      item.rightsEvidence !== null &&
      (typeof item.rightsEvidence !== 'string' || item.rightsEvidence.length > 500)
    )
      throw invalid();
    return { ...metadata(item, target), rightsEvidence: item.rightsEvidence as string | null };
  });
  const representativeAssetId =
    data.representativeAssetId === null ? null : uuid(data.representativeAssetId);
  if (
    new Set(items.map((x) => x.assetId)).size !== items.length ||
    (items.length
      ? !items.some((x) => x.assetId === representativeAssetId)
      : representativeAssetId !== null)
  )
    throw invalid();
  return {
    targetVersion: integer(data.targetVersion),
    detailsRevision: integer(data.detailsRevision),
    photoRevision: integer(data.photoRevision),
    representativeAssetId,
    items,
  };
}
const allowedHeaders = new Set([
  'content-type',
  'content-md5',
  'x-amz-checksum-sha256',
  'x-amz-checksum-crc32',
  'x-amz-server-side-encryption',
]);
/** A cross-origin PUT carries no administrator cookies, CSRF token or Authorization header. */
export function validateStoragePut(upload: UploadResponse, type: ImageType): void {
  const url = new URL(upload.uploadUrl),
    expiry = Date.parse(upload.expiresAt);
  if (
    !isUuid(upload.assetId) ||
    upload.method !== 'PUT' ||
    url.protocol !== 'https:' ||
    url.username ||
    url.password ||
    url.hash ||
    (url.port && url.port !== '443') ||
    url.origin === window.location.origin ||
    !Number.isFinite(expiry)
  )
    throw invalid();
  const seen = new Set<string>();
  let matchedType = false;
  for (const [name, value] of Object.entries(upload.requiredHeaders)) {
    const key = name.toLowerCase();
    if (
      !allowedHeaders.has(key) ||
      seen.has(key) ||
      typeof value !== 'string' ||
      /[\r\n]/.test(value)
    )
      throw invalid();
    seen.add(key);
    if (key === 'content-type') {
      if (value !== type) throw invalid();
      matchedType = true;
    }
  }
  if (!matchedType) throw invalid();
  if (expiry <= Date.now())
    throw new ApiError(
      409,
      'CLIENT_PHOTO_GRANT_EXPIRED',
      '업로드 기한이 끝났어요. 새 업로드를 준비합니다.',
    );
}
export async function loadPhotos(target: TargetRef, signal?: AbortSignal): Promise<PhotoSet> {
  return photoSet(await request(path(target), { signal }), target);
}
export async function preparePhoto(
  target: TargetRef,
  body: PrepareRequest,
  signal?: AbortSignal,
): Promise<UploadResponse> {
  const data = object(await request(path(target) + '/uploads', { method: 'POST', body, signal }));
  if (
    typeof data.uploadUrl !== 'string' ||
    typeof data.method !== 'string' ||
    typeof data.expiresAt !== 'string'
  )
    throw invalid();
  const upload = {
    assetId: uuid(data.assetId),
    uploadUrl: data.uploadUrl,
    method: data.method,
    expiresAt: data.expiresAt,
    requiredHeaders: object(data.requiredHeaders) as Record<string, string>,
  };
  validateStoragePut(upload, body.contentType);
  return upload;
}
export async function completePhoto(
  target: TargetRef,
  id: string,
  clientRequestId: string,
  signal?: AbortSignal,
): Promise<AssetResponse> {
  const data = object(
    await request(`${path(target)}/uploads/${uuid(id)}/complete`, {
      method: 'POST',
      body: { clientRequestId },
      signal,
    }),
  );
  if (data.state !== 'READY')
    throw new ApiError(409, null, '사진 검증이 아직 완료되지 않았어요. 다시 시도해 주세요.');
  const result = metadata(data, target);
  if (result.assetId !== id) throw invalid();
  return { ...result, state: 'READY' };
}
export async function cancelPhoto(
  target: TargetRef,
  id: string,
  signal?: AbortSignal,
): Promise<void> {
  await request(`${path(target)}/uploads/${uuid(id)}`, { method: 'DELETE', signal });
}
export async function replacePhotos(
  target: TargetRef,
  body: ReplaceRequest,
  signal?: AbortSignal,
): Promise<PhotoSet> {
  return photoSet(await request(path(target), { method: 'PUT', body, signal }), target);
}
export function previewPhoto(target: TargetRef, id: string, signal?: AbortSignal): Promise<Blob> {
  return requestBlob(`${path(target)}/${uuid(id)}/content`, signal);
}
export function putBmPhoto(
  upload: UploadResponse,
  file: File,
  { signal, onProgress }: PutOptions,
): Promise<void> {
  validateStoragePut(upload, file.type as ImageType);
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new DOMException('Aborted', 'AbortError'));
      return;
    }
    const xhr = new XMLHttpRequest();
    const abort = () => xhr.abort();
    const finish = (error?: Error) => {
      signal?.removeEventListener('abort', abort);
      if (error) reject(error);
      else resolve();
    };
    xhr.open('PUT', upload.uploadUrl);
    xhr.withCredentials = false;
    xhr.timeout = 120000;
    for (const [name, value] of Object.entries(upload.requiredHeaders))
      xhr.setRequestHeader(name, value);
    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable)
        onProgress?.(Math.min(100, Math.round((event.loaded / event.total) * 100)));
    };
    xhr.onload = () =>
      finish(
        xhr.status >= 200 && xhr.status < 300
          ? undefined
          : new ApiError(503, null, '사진 업로드에 실패했어요. 다시 시도해 주세요.'),
      );
    xhr.onerror = xhr.ontimeout = () =>
      finish(new ApiError(503, null, '저장소에 연결할 수 없어요. 다시 시도해 주세요.'));
    xhr.onabort = () => finish(new DOMException('Aborted', 'AbortError'));
    signal?.addEventListener('abort', abort, { once: true });
    xhr.send(file);
  });
}
export const bmPhotoApi: BmPhotoApi = {
  load: loadPhotos,
  prepare: preparePhoto,
  put: putBmPhoto,
  complete: completePhoto,
  cancel: cancelPhoto,
  replace: replacePhotos,
  preview: previewPhoto,
};
