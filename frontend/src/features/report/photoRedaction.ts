/**
 * 공개 전 마스킹 수동 보완(FE-004). 사진 작성자가 원본과 공개 사본을 비교하고, 놓친 얼굴·번호판을
 * 네모로 골라 서버에 더 가려 달라고 보낸다. 실제로 칠하는 건 서버이며, 여기서는 화면 좌표를
 * 사본 픽셀 좌표로 바꾸는 계산과 표시 문구만 둔다.
 * docs/API.md "공개 전 마스킹 수동 보완". RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

import type { DerivativeStatus } from './publicationFlow';

/** 서버가 한 번에 받는 최대 영역 수. */
export const MAX_REDACTION_BOXES = 20;
/** 화면에서 이보다 작게 그은 네모는 손가락이 스친 것으로 보고 버린다(화면 pt). */
export const MIN_DRAG_SIZE = 12;

export interface PhotoReview {
  fieldRecordId: number;
  derivativeId: number | null;
  derivativeVersion: number | null;
  derivativeStatus: DerivativeStatus | string | null;
  originalUrl: string;
  originalUrlExpiresAt: string | null;
  /** READY·REVIEW_REQUIRED 사본일 때만 있다. */
  copyUrl: string | null;
  copyUrlExpiresAt: string | null;
  redactable: boolean;
}

export interface RedactionResult {
  derivativeId: number;
  derivativeVersion: number;
  derivativeStatus: DerivativeStatus | string;
  publicationWithdrawn: boolean;
}

/** 사본 픽셀 기준 영역. */
export interface ImageBox {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface Point {
  x: number;
  y: number;
}

/** 이미지를 contain 으로 보여 주는 틀(화면 pt)과 사본 원래 크기(px). */
export interface ImageFrame {
  frameWidth: number;
  frameHeight: number;
  naturalWidth: number;
  naturalHeight: number;
}

interface FittedImage {
  scale: number;
  offsetX: number;
  offsetY: number;
  width: number;
  height: number;
}

/** contain 으로 그렸을 때 이미지가 틀 안에서 차지하는 자리. 크기를 모르면 null. */
export function fitImage(frame: ImageFrame): FittedImage | null {
  const { frameWidth, frameHeight, naturalWidth, naturalHeight } = frame;
  if (!(frameWidth > 0 && frameHeight > 0 && naturalWidth > 0 && naturalHeight > 0)) return null;
  const scale = Math.min(frameWidth / naturalWidth, frameHeight / naturalHeight);
  const width = naturalWidth * scale;
  const height = naturalHeight * scale;
  return {
    scale,
    width,
    height,
    offsetX: (frameWidth - width) / 2,
    offsetY: (frameHeight - height) / 2,
  };
}

/**
 * 화면에서 끈 두 점을 사본 픽셀 영역으로 바꾼다. 이미지 밖은 잘라 내고,
 * 너무 작거나 이미지와 겹치지 않으면 null.
 */
export function dragToImageBox(start: Point, end: Point, frame: ImageFrame): ImageBox | null {
  const fitted = fitImage(frame);
  if (!fitted) return null;
  if (Math.abs(end.x - start.x) < MIN_DRAG_SIZE || Math.abs(end.y - start.y) < MIN_DRAG_SIZE)
    return null;

  const clampX = (value: number) => Math.min(Math.max(value - fitted.offsetX, 0), fitted.width);
  const clampY = (value: number) => Math.min(Math.max(value - fitted.offsetY, 0), fitted.height);
  const left = clampX(Math.min(start.x, end.x));
  const right = clampX(Math.max(start.x, end.x));
  const top = clampY(Math.min(start.y, end.y));
  const bottom = clampY(Math.max(start.y, end.y));
  if (right - left < 1 || bottom - top < 1) return null;

  const x = Math.floor(left / fitted.scale);
  const y = Math.floor(top / fitted.scale);
  const width = Math.min(Math.ceil(right / fitted.scale), frame.naturalWidth) - x;
  const height = Math.min(Math.ceil(bottom / fitted.scale), frame.naturalHeight) - y;
  if (width < 1 || height < 1) return null;
  return { x, y, width, height };
}

/** 사본 픽셀 영역을 다시 화면 위 네모로(미리 보기 표시용). */
export function imageBoxToView(box: ImageBox, frame: ImageFrame): ImageBox | null {
  const fitted = fitImage(frame);
  if (!fitted) return null;
  return {
    x: fitted.offsetX + box.x * fitted.scale,
    y: fitted.offsetY + box.y * fitted.scale,
    width: box.width * fitted.scale,
    height: box.height * fitted.scale,
  };
}

/** 영역을 더 그릴 수 있는지(서버 최대 개수). */
export function canAddBox(boxes: readonly ImageBox[]): boolean {
  return boxes.length < MAX_REDACTION_BOXES;
}

/** 확인 필요 사본만 "가릴 곳 없음"으로 확인할 수 있다. */
export function canConfirmNoMasking(review: PhotoReview): boolean {
  return review.redactable && review.derivativeStatus === 'REVIEW_REQUIRED';
}

/** 사본 상태 안내. */
export function reviewStatusMessage(review: PhotoReview): string {
  switch (review.derivativeStatus) {
    case 'READY':
      return '공개용 사본이에요. 놓친 얼굴·번호판이 보이면 네모로 그어 더 가릴 수 있어요.';
    case 'REVIEW_REQUIRED':
      return '자동으로 가린 결과를 사람이 확인해야 해요. 더 가리거나, 가릴 곳이 없으면 확인해 주세요.';
    case 'FAILED':
      return '자동으로 가리지 못했어요. 이 사진은 공개 리포트에서 빠져요.';
    case 'PENDING':
      return '얼굴·번호판을 가리는 중이에요. 잠시 뒤 다시 확인해 주세요.';
    default:
      return '아직 공개용 사본이 없어요.';
  }
}

/** 추가 가림 결과 안내. */
export function redactionResultMessage(result: RedactionResult, confirmedOnly: boolean): string {
  if (confirmedOnly) return '확인했어요. 공개하려면 사진을 승인해 주세요.';
  return result.publicationWithdrawn
    ? '더 가린 사본을 만들었어요. 이전 사본이 공개 중이라 공개를 내렸어요. 새 사본을 승인한 뒤 스터디장이 다시 공개할 수 있어요.'
    : '더 가린 사본을 만들었어요. 공개하려면 새 사본을 다시 승인해 주세요.';
}
