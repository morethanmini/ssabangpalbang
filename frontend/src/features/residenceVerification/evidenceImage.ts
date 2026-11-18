import { File, Paths } from 'expo-file-system';
import * as ImageManipulator from 'expo-image-manipulator';
import * as jpeg from 'jpeg-js';

import type { ImageBox } from '@/features/report/photoRedaction';
import {
  EVIDENCE_MAX_EDGE,
  fillBoxesBlack,
  scaledSize,
} from '@/features/residenceVerification/evidenceMasking';
import { MAX_EVIDENCE_BYTES } from '@/features/residenceVerification/residenceVerification';

/** 고른 증빙 한 장. 가리기는 내기 직전에 구워 넣고, 그전에는 네모만 들고 있다(되돌리기 가능). */
export interface EvidenceDraft {
  key: string;
  /** 긴 변 2000px 이하로 줄이고 EXIF(위치 등)를 뺀 JPEG. 기기 캐시에만 있다. */
  uri: string;
  width: number;
  height: number;
  /** uri 이미지 픽셀 기준 가릴 영역. */
  masks: ImageBox[];
}

export class EvidenceImageError extends Error {
  constructor(
    public readonly code:
      'EVIDENCE_PROCESS_FAILED' | 'EVIDENCE_TOO_LARGE' | 'EVIDENCE_FILE_MISSING',
  ) {
    super(code);
    this.name = 'EvidenceImageError';
  }
}

let draftSequence = 0;

/**
 * 고른 사진을 긴 변 2000px JPEG로 다시 저장한다. 다시 저장하면서 EXIF(촬영 위치 등)가 빠진다.
 */
export async function prepareEvidence(asset: {
  uri: string;
  width?: number;
  height?: number;
}): Promise<EvidenceDraft> {
  try {
    const target = scaledSize(asset.width, asset.height, EVIDENCE_MAX_EDGE);
    const needsResize =
      target !== null && (target.width !== asset.width || target.height !== asset.height);
    const result = await ImageManipulator.manipulateAsync(
      asset.uri,
      needsResize ? [{ resize: { width: target.width, height: target.height } }] : [],
      { compress: 0.9, format: ImageManipulator.SaveFormat.JPEG },
    );
    draftSequence += 1;
    return {
      key: `evidence-${Date.now()}-${draftSequence}`,
      uri: result.uri,
      width: result.width,
      height: result.height,
      masks: [],
    };
  } catch {
    throw new EvidenceImageError('EVIDENCE_PROCESS_FAILED');
  }
}

/**
 * jpeg-js 인코더는 Node가 아닌 번들 환경에서도 `Buffer.from`으로 결과를 감싼다. RN(Hermes)에는
 * Buffer가 없으므로 인코딩하는 동안만 Uint8Array로 돌려주는 최소 대체를 둔다.
 */
function encodeJpeg(image: { width: number; height: number; data: Uint8Array }): Uint8Array {
  const holder = globalThis as unknown as { Buffer?: unknown };
  const hadBuffer = holder.Buffer !== undefined;
  if (!hadBuffer) {
    holder.Buffer = { from: (bytes: ArrayLike<number>) => Uint8Array.from(bytes) };
  }
  try {
    const encoded = jpeg.encode(image, 88);
    return new Uint8Array(encoded.data as unknown as ArrayLike<number>);
  } finally {
    if (!hadBuffer) delete holder.Buffer;
  }
}

/**
 * 낼 파일을 만든다. 가릴 영역이 있으면 픽셀을 검게 칠한 새 JPEG를 캐시에 쓴다.
 * 돌려준 파일만 올리고, 칠하기 전 사진은 올리지 않는다.
 */
export async function renderEvidenceForUpload(
  draft: EvidenceDraft,
): Promise<{ uri: string; sizeBytes: number; contentType: 'image/jpeg' }> {
  let uri = draft.uri;
  // 줄인 사진은 기기 캐시에 있어서, 저장 공간이 부족하면 안드로이드가 내기 전에 지울 수 있다.
  if (!new File(draft.uri).exists) throw new EvidenceImageError('EVIDENCE_FILE_MISSING');
  try {
    if (draft.masks.length > 0) {
      const source = await new File(draft.uri).bytes();
      const decoded = jpeg.decode(source, { useTArray: true, maxResolutionInMP: 8 });
      fillBoxesBlack(decoded, draft.masks);
      const out = new File(Paths.cache, `${draft.key}-masked-${Date.now()}.jpg`);
      out.create({ overwrite: true });
      out.write(encodeJpeg(decoded));
      uri = out.uri;
    }
  } catch {
    throw new EvidenceImageError('EVIDENCE_PROCESS_FAILED');
  }
  const sizeBytes = new File(uri).size ?? 0;
  if (sizeBytes <= 0) throw new EvidenceImageError('EVIDENCE_PROCESS_FAILED');
  if (sizeBytes > MAX_EVIDENCE_BYTES) throw new EvidenceImageError('EVIDENCE_TOO_LARGE');
  return { uri, sizeBytes, contentType: 'image/jpeg' };
}

/** 제출이 끝나거나 화면을 떠날 때 캐시에 남은 증빙 사본을 지운다. 실패해도 넘어간다. */
export function discardEvidenceFile(uri: string): void {
  try {
    const file = new File(uri);
    if (file.exists) file.delete();
  } catch {
    // 캐시 정리는 최선 노력.
  }
}
