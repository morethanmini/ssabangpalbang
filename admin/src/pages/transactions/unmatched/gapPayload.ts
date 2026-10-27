import { pickSourceFields } from '@/pages/transactions/matches/linkReview';
import { EMPTY_LABEL } from '@/utils/format';

/**
 * 결손·원문 payload(API 원문 필드, 문자열)에서 화면에 보일 값만 읽습니다. payload 전체를 출력하지 않습니다.
 * 도로명 규칙(본번·부번 선행 0 제거, 부번 0 생략)은 227 pickSourceFields 와 같습니다.
 */
export function payloadText(payload: Record<string, unknown> | null | undefined, key: string) {
  const value = payload && typeof payload === 'object' ? payload[key] : undefined;
  return typeof value === 'string' && value.trim() !== '' ? value.trim() : null;
}

export function roadText(payload: Record<string, unknown> | null | undefined): string | null {
  const road = pickSourceFields(payload).road;
  return road === EMPTY_LABEL ? null : road;
}

/** `2026-08-15`(일이 없으면 `2026-08`). 연·월이 없으면 null */
export function dealDateText(payload: Record<string, unknown> | null | undefined): string | null {
  const year = payloadText(payload, 'dealYear');
  const month = payloadText(payload, 'dealMonth');
  const day = payloadText(payload, 'dealDay');
  if (!year || !month) return null;
  const parts = [year, month.padStart(2, '0')];
  if (day) parts.push(day.padStart(2, '0'));
  return parts.join('-');
}
