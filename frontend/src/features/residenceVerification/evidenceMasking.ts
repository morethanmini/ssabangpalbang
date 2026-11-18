/**
 * 거주 증빙 가리기(FE-038). 공개 리포트 가리기(FE-004)와 달리 서버가 칠하지 않으므로,
 * 앱이 고른 네모를 픽셀에 직접 검게 칠해 새 JPEG로 만든 뒤 올린다(원본은 올리지 않는다).
 * 여기는 픽셀 계산만 둔다. RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

import type { ImageBox } from '../report/photoRedaction';

/** 한 장에 그을 수 있는 최대 네모 수. */
export const MAX_EVIDENCE_MASKS = 20;
/** 칠하기 전에 줄이는 긴 변 길이(px). 글자는 읽히고 JS 디코딩이 몇 초 안에 끝나는 크기. */
export const EVIDENCE_MAX_EDGE = 2000;

export interface RgbaImage {
  width: number;
  height: number;
  /** RGBA 순서, width*height*4 바이트. */
  data: Uint8Array;
}

/** 네모를 이미지 안으로 잘라 정수 픽셀로. 겹치지 않으면 null. */
export function clampBox(box: ImageBox, width: number, height: number): ImageBox | null {
  const left = Math.max(0, Math.floor(box.x));
  const top = Math.max(0, Math.floor(box.y));
  const right = Math.min(width, Math.ceil(box.x + box.width));
  const bottom = Math.min(height, Math.ceil(box.y + box.height));
  if (right - left < 1 || bottom - top < 1) return null;
  return { x: left, y: top, width: right - left, height: bottom - top };
}

/** 네모 안을 불투명한 검정으로 칠한다(제자리 수정). 칠한 네모 수를 돌려준다. */
export function fillBoxesBlack(image: RgbaImage, boxes: readonly ImageBox[]): number {
  const { width, height, data } = image;
  if (data.length < width * height * 4) {
    throw new Error('RGBA 버퍼 크기가 이미지 크기와 맞지 않아요.');
  }
  let filled = 0;
  for (const raw of boxes) {
    const box = clampBox(raw, width, height);
    if (!box) continue;
    for (let y = box.y; y < box.y + box.height; y += 1) {
      let offset = (y * width + box.x) * 4;
      for (let x = 0; x < box.width; x += 1) {
        data[offset] = 0;
        data[offset + 1] = 0;
        data[offset + 2] = 0;
        data[offset + 3] = 255;
        offset += 4;
      }
    }
    filled += 1;
  }
  return filled;
}

/**
 * 원래 크기(width·height)를 긴 변 maxEdge 이하로 줄일 때의 크기. 이미 작으면 그대로.
 * 크기를 모르면 null(줄이지 않는다).
 */
export function scaledSize(
  width: number | undefined,
  height: number | undefined,
  maxEdge: number = EVIDENCE_MAX_EDGE,
): { width: number; height: number } | null {
  if (!(typeof width === 'number' && typeof height === 'number' && width > 0 && height > 0)) {
    return null;
  }
  const longest = Math.max(width, height);
  if (longest <= maxEdge) return { width, height };
  const scale = maxEdge / longest;
  return { width: Math.round(width * scale), height: Math.round(height * scale) };
}

/** 사진 좌표 네모를 다른 크기의 같은 사진 좌표로(미리 보기 크기 → 실제 처리 크기). */
export function rescaleBox(
  box: ImageBox,
  from: { width: number; height: number },
  to: { width: number; height: number },
): ImageBox {
  const sx = to.width / from.width;
  const sy = to.height / from.height;
  const x = Math.floor(box.x * sx);
  const y = Math.floor(box.y * sy);
  return {
    x,
    y,
    width: Math.ceil((box.x + box.width) * sx) - x,
    height: Math.ceil((box.y + box.height) * sy) - y,
  };
}
