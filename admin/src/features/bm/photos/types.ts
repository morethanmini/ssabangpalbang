export type PhotoResource = 'presale-campaigns' | 'partners' | 'listings';
export type TargetRef = { resource: PhotoResource; id: number };
export type ImageType = 'image/jpeg' | 'image/png';
export interface PhotoMetadata {
  assetId: string;
  previewPath: string;
  contentType: ImageType;
  sizeBytes: number;
  width: number;
  height: number;
}
export interface Photo extends PhotoMetadata {
  rightsEvidence: string | null;
}
export interface AssetResponse extends PhotoMetadata {
  state: 'READY' | 'VERIFYING' | 'PENDING' | 'FAILED' | 'EXPIRED' | 'CANCELLED';
}
export interface PhotoSet {
  targetVersion: number;
  detailsRevision: number;
  photoRevision: number;
  representativeAssetId: string | null;
  items: readonly Photo[];
}
export interface PrepareRequest {
  clientRequestId: string;
  originalName: string;
  contentType: ImageType;
  sizeBytes: number;
}
export interface UploadResponse {
  assetId: string;
  uploadUrl: string;
  method: string;
  requiredHeaders: Readonly<Record<string, string>>;
  expiresAt: string;
}
export interface ReplaceRequest {
  clientRequestId: string;
  expectedTargetVersion: number;
  expectedPhotoRevision: number;
  orderedItems: { assetId: string; rightsEvidence: string | null }[];
  representativeAssetId: string | null;
  reason: string;
}
export interface PutOptions {
  signal?: AbortSignal;
  onProgress?: (percent: number) => void;
}
export interface BmPhotoApi {
  load: (target: TargetRef, signal?: AbortSignal) => Promise<PhotoSet>;
  prepare: (
    target: TargetRef,
    body: PrepareRequest,
    signal?: AbortSignal,
  ) => Promise<UploadResponse>;
  put: (upload: UploadResponse, file: File, options: PutOptions) => Promise<void>;
  complete: (
    target: TargetRef,
    id: string,
    requestId: string,
    signal?: AbortSignal,
  ) => Promise<AssetResponse>;
  cancel: (target: TargetRef, id: string, signal?: AbortSignal) => Promise<void>;
  replace: (target: TargetRef, body: ReplaceRequest, signal?: AbortSignal) => Promise<PhotoSet>;
  preview: (target: TargetRef, id: string, signal?: AbortSignal) => Promise<Blob>;
}
