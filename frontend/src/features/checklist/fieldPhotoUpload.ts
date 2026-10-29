import * as ImageManipulator from 'expo-image-manipulator';
import type * as ImagePicker from 'expo-image-picker';

import { uploadMedia } from '@/features/media/api/mediaUpload';

/**
 * 임장 사진 한 장을 줄이고(긴 변 1600px, JPEG 0.7) FIELD_PHOTO로 올린 뒤 파일 ID를 돌려줍니다.
 * 항목별 사진 기록(RecordComposerView)과 사진 한 장 여러 항목 기록(FE-006)이 함께 씁니다.
 */
export async function uploadFieldPhoto(
  asset: ImagePicker.ImagePickerAsset,
  options: { accessToken: string; sessionVersion: number; studyId: number },
): Promise<{ fileId: number; localUri: string }> {
  const shouldResize = typeof asset.width === 'number' && asset.width > 1600;
  const processed = await ImageManipulator.manipulateAsync(
    asset.uri,
    shouldResize ? [{ resize: { width: 1600 } }] : [],
    { compress: 0.7, format: ImageManipulator.SaveFormat.JPEG },
  );
  // 발급 요청의 크기와 실제 S3 업로드 크기가 같아야 하므로 변환 결과를 기준으로
  // 계산합니다. asset.fileSize를 쓰면 변환 전 원본 크기라 완료 검증에 실패합니다.
  const sizeBytes = (await (await fetch(processed.uri)).blob()).size;

  const uploaded = await uploadMedia(
    options.accessToken,
    {
      fileUsage: 'FIELD_PHOTO',
      contentType: 'image/jpeg',
      sizeBytes,
      studyId: options.studyId,
      localUri: processed.uri,
      originalName: asset.fileName ?? undefined,
    },
    options.sessionVersion,
  );
  return { fileId: uploaded.fileId, localUri: processed.uri };
}
