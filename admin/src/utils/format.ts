/**
 * 화면 표시용 포맷. 시각은 서버가 Asia/Seoul 오프셋 ISO 문자열로 주며, 브라우저 시간대와 무관하게 서울 시각으로 보여 줍니다.
 * 선택값이 null 이면 0 으로 바꾸지 않고 "모름"으로 보여 줍니다.
 */
export const UNKNOWN_LABEL = '모름';
export const EMPTY_LABEL = '—';

const dateTimeFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

const numberFormatter = new Intl.NumberFormat('ko-KR');

/** `YYYY-MM-DD HH:mm`(Asia/Seoul). 비었거나 해석할 수 없으면 "—" */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) return EMPTY_LABEL;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return EMPTY_LABEL;
  const parts = Object.fromEntries(
    dateTimeFormatter.formatToParts(date).map((part) => [part.type, part.value]),
  );
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}

/** 천 단위 구분. null·undefined 는 "모름"(0 아님) */
export function formatNumber(value: number | null | undefined, fallback = UNKNOWN_LABEL): string {
  if (value === null || value === undefined || Number.isNaN(value)) return fallback;
  return numberFormatter.format(value);
}

/** 문자열 선택값. null·빈 문자열은 fallback(기본 "모름") */
export function formatOptional(value: string | null | undefined, fallback = UNKNOWN_LABEL): string {
  return value === null || value === undefined || value.trim() === '' ? fallback : value;
}

/** 관리자 id 표시(이름 조회 API 없음). null 은 "—"(동기화 등 시스템 변경) */
export function formatAdminId(id: number | null | undefined): string {
  return id === null || id === undefined ? EMPTY_LABEL : `관리자 #${id}`;
}

/** 좌표 6자리 표시 */
export function formatCoordinate(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return EMPTY_LABEL;
  return value.toFixed(6);
}
