/**
 * 내 제재 안내(FE-011). docs/requirements/PM-009.md "통지 · 앱 안내"·"이의제기".
 * 서버 GET /api/v1/members/me/sanctions 응답을 화면 문구로 바꾸는 계산만 둔다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

export type SanctionType = 'WARNING' | 'COMMUNICATION_RESTRICTION';

export type SanctionReasonCode =
  | 'ABUSE'
  | 'SPAM'
  | 'SEXUAL_ILLEGAL'
  | 'IMPERSONATION'
  | 'PRIVACY'
  | 'MISINFORMATION'
  | 'OTHER';

export interface MySanction {
  sanctionId: number;
  type: SanctionType | string;
  reasonCode: SanctionReasonCode | string;
  /** 운영자가 적은 회원용 사유 설명(200자 이하). 내부 메모는 오지 않는다. */
  publicReason: string | null;
  startsAt: string;
  /** 경고는 null */
  endsAt: string | null;
  /** 지금 효력이 있는 소통 제한인지. 경고는 false */
  active: boolean;
  /** 조기 해제 시각(BE-026). 없으면 null */
  releasedAt: string | null;
}

export interface MySanctions {
  /** 지금 소통 제한 중이면 연장까지 포함한 마지막 종료 시각(UTC), 아니면 null */
  restrictedUntil: string | null;
  sanctions: MySanction[];
}

/** 서버가 막힌 쓰기에 주는 거절 코드(BE-025). REST 403, STOMP 는 /user/queue/errors */
export const COMMUNICATION_RESTRICTED = 'COMMUNICATION_RESTRICTED';

/** 소통 제한 중 막히는 쓰기(PM-009 "막는 쓰기"를 회원이 알아듣는 말로). */
export const RESTRICTED_FEATURES =
  '게시글·댓글, 스터디 채팅·공지, 쪽지, 스터디원 평가·아파트 리뷰, 스터디 만들기·소개 수정, 리포트 공개, 닉네임 변경';

/** 제한 중에도 되는 것(PM-009 "허용하는 것" 요약). */
export const ALLOWED_DURING_RESTRICTION =
  '조회, 신고·차단, 문의하기, 내 글 삭제, 좋아요·팔로우, 스터디 참여·임장 기록, AI 챗봇은 그대로 쓸 수 있어요.';

/** PM-009 이의제기 = PM-010 #9. 전용 API 없이 앱 문의하기로 받는다. */
export const APPEAL_GUIDE =
  '제재 안내를 받은 날부터 14일 안에 한 번 이의제기할 수 있어요. 문의하기로 보내 주시면 처음 판정한 관리자가 아닌 다른 관리자가 다시 검토해요. 검토하는 동안에도 제한은 그대로예요.';

const REASON_LABELS: Record<SanctionReasonCode, string> = {
  ABUSE: '욕설·비방·괴롭힘',
  SPAM: '광고·홍보·도배',
  SEXUAL_ILLEGAL: '음란하거나 불법·위험한 내용',
  IMPERSONATION: '다른 사람 사칭',
  PRIVACY: '다른 사람의 개인정보 노출',
  MISINFORMATION: '사실과 다른 정보',
  OTHER: '운영 정책 위반',
};

export function sanctionReasonLabel(code: string): string {
  return REASON_LABELS[code as SanctionReasonCode] ?? REASON_LABELS.OTHER;
}

export function sanctionTypeLabel(type: string): string {
  return type === 'COMMUNICATION_RESTRICTION' ? '7일 소통 제한' : '경고';
}

function toTime(iso: string | null | undefined): number | null {
  if (!iso) return null;
  const time = Date.parse(iso);
  return Number.isFinite(time) ? time : null;
}

/** 지금 소통 제한 중인지. 종료 시각이 지나면 그 순간부터 풀린다(PM-009 만료). */
export function isRestrictedNow(value: Pick<MySanctions, 'restrictedUntil'> | null | undefined, now: number): boolean {
  const until = toTime(value?.restrictedUntil);
  return until !== null && until > now;
}

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];
const KST_OFFSET_MS = 9 * 60 * 60 * 1000;

/** UTC 시각을 기기 시간대와 상관없이 한국 시간으로 "11월 17일(월) 오후 3:05" 처럼. 읽을 수 없으면 null */
export function formatKst(iso: string | null | undefined): string | null {
  const time = toTime(iso);
  if (time === null) return null;
  const kst = new Date(time + KST_OFFSET_MS);
  const hour = kst.getUTCHours();
  const minute = String(kst.getUTCMinutes()).padStart(2, '0');
  const meridiem = hour < 12 ? '오전' : '오후';
  const hour12 = hour % 12 === 0 ? 12 : hour % 12;
  return `${kst.getUTCMonth() + 1}월 ${kst.getUTCDate()}일(${WEEKDAYS[kst.getUTCDay()]}) ${meridiem} ${hour12}:${minute}`;
}

/** 종료까지 남은 시간 "6일 3시간", "3시간 20분", "20분", "1분 미만". 이미 지났으면 null */
export function remainingText(untilIso: string | null | undefined, now: number): string | null {
  const until = toTime(untilIso);
  if (until === null || until <= now) return null;
  const totalMinutes = Math.floor((until - now) / 60000);
  if (totalMinutes < 1) return '1분 미만';
  const days = Math.floor(totalMinutes / (60 * 24));
  const hours = Math.floor((totalMinutes % (60 * 24)) / 60);
  const minutes = totalMinutes % 60;
  if (days > 0) return hours > 0 ? `${days}일 ${hours}시간` : `${days}일`;
  if (hours > 0) return minutes > 0 ? `${hours}시간 ${minutes}분` : `${hours}시간`;
  return `${minutes}분`;
}

/** 제한 중 배너 한 줄. 제한 중이 아니면 null(만료되면 배너가 사라진다). */
export function restrictionBannerText(value: Pick<MySanctions, 'restrictedUntil'> | null | undefined, now: number): string | null {
  if (!isRestrictedNow(value, now)) return null;
  const remaining = remainingText(value?.restrictedUntil, now);
  return `소통 제한 중이에요 · ${remaining} 남았어요`;
}

/** 막힌 기능을 눌렀을 때 안내(서버 거절과 같은 내용). 종료 시각을 모르면 시각 없이. */
export function restrictionNoticeMessage(restrictedUntil: string | null | undefined): string {
  const until = formatKst(restrictedUntil);
  const head = until
    ? `${until}까지 글·댓글·채팅·쪽지·리뷰를 쓸 수 없어요.`
    : '소통 제한 기간에는 글·댓글·채팅·쪽지·리뷰를 쓸 수 없어요.';
  return `${head} ${ALLOWED_DURING_RESTRICTION}`;
}

export type SanctionStatus = 'WARNING' | 'ACTIVE' | 'SCHEDULED' | 'ENDED' | 'RELEASED';

/** 제재 한 건의 지금 상태. 연장으로 이어 붙은 제한은 시작 전이면 SCHEDULED. */
export function sanctionStatus(item: MySanction, now: number): SanctionStatus {
  if (item.releasedAt) return 'RELEASED';
  if (item.type !== 'COMMUNICATION_RESTRICTION') return 'WARNING';
  if (item.active) return 'ACTIVE';
  const starts = toTime(item.startsAt);
  if (starts !== null && starts > now) return 'SCHEDULED';
  return 'ENDED';
}

export function sanctionStatusLabel(status: SanctionStatus): string {
  switch (status) {
    case 'ACTIVE':
      return '제한 중';
    case 'SCHEDULED':
      return '이어서 시작 예정';
    case 'ENDED':
      return '끝남';
    case 'RELEASED':
      return '일찍 해제됨';
    default:
      return '기록만 남아요';
  }
}

/** 기간 한 줄. 경고는 받은 날짜만. */
export function sanctionPeriodText(item: MySanction): string {
  const start = formatKst(item.startsAt) ?? '';
  if (item.type !== 'COMMUNICATION_RESTRICTION') return `${start} 받음`;
  const end = formatKst(item.endsAt) ?? '';
  const released = formatKst(item.releasedAt);
  return released ? `${start} ~ ${end} (${released} 해제)` : `${start} ~ ${end}`;
}
