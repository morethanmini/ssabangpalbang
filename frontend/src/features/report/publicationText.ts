/**
 * BE-010 공개 문장 가리기(S15P31F104-32). 공개 전 점검의 textRisks·hiddenTextFieldKeys 를
 * 스터디장이 읽을 수 있는 문구로 바꾼다. 서버는 문장 원문을 주지 않으므로 위치와 사유만 보여 준다.
 * docs/API.md "공개 문장 가리기 (BE-010)". RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

/** 공개 전 점검의 위험 문장 한 건. 문장 원문은 없다. */
export interface PublicationTextRisk {
  fieldKey: string;
  reasons: string[];
}

const FEATURE_GROUPS: Record<string, string> = {
  topPositiveFeatures: '좋은 점',
  topCautionFeatures: '주의할 점',
  commonOpinions: '공통 의견',
  conflictingOpinions: '엇갈린 의견',
};

const PART_LABELS: Record<string, string> = {
  label: '제목',
  summary: '설명',
};

/** 서버 값으로 표를 찾는다. 'constructor' 같은 프로토타입 속성은 찾지 않는다. */
function lookup(table: Record<string, string>, key: string | undefined): string | undefined {
  return key !== undefined && Object.prototype.hasOwnProperty.call(table, key)
    ? table[key]
    : undefined;
}

/** 배열 순서 문자열(0부터)을 화면 번호(1부터)로. 숫자가 아니면 null. */
function ordinal(index: string | undefined): number | null {
  if (index === undefined || !/^\d{1,3}$/.test(index)) return null;
  return Number(index) + 1;
}

/**
 * 필드 키를 사람이 읽는 위치로 바꾼다. 서버 필드 키 규칙(docs/API.md):
 * title, summary, {group}.{i}.label|summary, categories.{i}.summary, categories.{i}.participantOpinions.{j}.summary.
 * 모르는 형식은 '기타 문장'으로 보여 준다(키를 그대로 노출하지 않는다).
 */
export function textFieldLabel(fieldKey: string): string {
  if (fieldKey === 'title') return '제목';
  if (fieldKey === 'summary') return '전체 요약';
  const parts = fieldKey.split('.');
  const [head = '', first, second, third, fourth] = parts;

  if (parts.length === 3) {
    const group = lookup(FEATURE_GROUPS, head);
    const part = lookup(PART_LABELS, second);
    const n = ordinal(first);
    if (group && part && n !== null) return `${group} ${n} ${part}`;
    if (head === 'categories' && second === 'summary' && n !== null) return `카테고리 ${n} 요약`;
  }
  if (
    parts.length === 5 &&
    head === 'categories' &&
    second === 'participantOpinions' &&
    fourth === 'summary'
  ) {
    const category = ordinal(first);
    const opinion = ordinal(third);
    if (category !== null && opinion !== null) {
      return `카테고리 ${category} 참여자 의견 ${opinion}`;
    }
  }
  return '기타 문장';
}

const REASON_LABELS: Record<string, string> = {
  HELD: '개인정보 확인이 필요해 보류된 문장',
  PHONE: '전화번호',
  EMAIL: '이메일',
  RESIDENT_NUMBER: '주민등록번호',
  UNIT_NUMBER: '동·호수',
  RESIDUAL: '개인정보로 보이는 표현',
  CHECK_FAILED: '자동 검사 실패',
  // S15P31F104-121 AC2: AI 문장의 홍보·초대 링크 등 공개 부적합 표현(서버가 주기 전에도 무해)
  HARMFUL: '공개하기 어려운 홍보·링크 표현',
};

/** 위험 사유 코드를 한 줄로. 같은 문구는 한 번만, 모르는 값은 '확인 필요'. */
export function textRiskReasonLine(reasons: readonly string[]): string {
  const labels = reasons.map((reason) => lookup(REASON_LABELS, reason) ?? '확인 필요');
  const unique = labels.filter((label, index) => labels.indexOf(label) === index);
  return unique.length > 0 ? unique.join(', ') : '확인 필요';
}

/** 서버가 준 목록을 그대로 쓰되, 구버전 서버(필드 없음)·잘못된 값은 빈 목록으로 본다. */
export function textRisksOf(preview: { textRisks?: unknown }): PublicationTextRisk[] {
  if (!Array.isArray(preview.textRisks)) return [];
  return preview.textRisks.filter(
    (risk): risk is PublicationTextRisk =>
      typeof risk === 'object' &&
      risk !== null &&
      typeof (risk as PublicationTextRisk).fieldKey === 'string' &&
      Array.isArray((risk as PublicationTextRisk).reasons),
  );
}

export function hiddenTextFieldKeysOf(preview: { hiddenTextFieldKeys?: unknown }): string[] {
  if (!Array.isArray(preview.hiddenTextFieldKeys)) return [];
  return preview.hiddenTextFieldKeys.filter((key): key is string => typeof key === 'string');
}

/** 가리기 카드를 보여 줄지. 스터디장이고, 가릴 문장이나 되돌릴 가림이 있을 때만. */
export function shouldShowTextRiskCard(
  isLeader: boolean,
  risks: readonly PublicationTextRisk[],
  hiddenKeys: readonly string[],
): boolean {
  return isLeader && (risks.length > 0 || hiddenKeys.length > 0);
}

/**
 * 카드 제목·안내. 가릴 문장이 남아 있으면 공개를 막는다는 안내를, 가린 문장만 남았으면
 * 공개를 막지 않는다는 안내를 보여 준다(공개 가능 상태와 모순되지 않게).
 */
export function textRiskCardCopy(riskCount: number): { title: string; description: string } {
  if (riskCount > 0) {
    return {
      title: '개인정보 확인이 필요한 문장',
      description:
        '전화번호·동호수처럼 보이는 문장은 그대로 공개할 수 없어요. 문장 내용은 리포트 상세에서 확인하고, 공개본에서 가려 주세요.',
    };
  }
  return {
    title: '공개본에서 가린 문장',
    description:
      '가린 문장은 공개본에서 ‘[비공개 처리됨]’으로 보여요. 되돌리면 다시 공개를 막는 문장이 될 수 있어요.',
  };
}

/** 가리기·되돌리기 오류 문구. 여기 없는 코드는 null(공개 흐름 공통 문구를 쓴다). */
export function textOverrideErrorMessage(code: string | undefined): string | null {
  switch (code) {
    case 'REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED':
      return '이미 해결됐거나 가릴 수 없는 문장이에요. 화면을 새로 고쳐 주세요.';
    // 공개본에 없는 필드 키 등. 공통 문구('가릴 영역을 다시 골라 주세요')는 사진용이라 쓰지 않는다.
    case 'COMMON_INVALID_REQUEST':
    case 'INVALID_INPUT_VALUE':
      return '리포트 내용이 바뀌었어요. 화면을 새로 고친 뒤 다시 시도해 주세요.';
    case 'COMMUNICATION_RESTRICTED':
      return '소통 제한 기간에는 문장을 가릴 수 없어요.';
    case 'UGC_RULES_AGREEMENT_REQUIRED':
      return '커뮤니티 이용 규칙에 동의한 뒤 다시 시도해 주세요.';
    default:
      return null;
  }
}

/** 가리기(PUT)·되돌리기(DELETE) 요청. 문장 고치기(REPLACE)는 정책 미정이라 만들지 않는다. */
export function textOverrideRequest(
  reportId: number,
  kind: 'hide' | 'unhide',
  fieldKey: string,
): { path: string; init: { method: 'PUT' | 'DELETE'; body?: string } } {
  const path = `/api/v1/reports/${reportId}/publication/text-overrides`;
  if (kind === 'hide') {
    return {
      path,
      init: { method: 'PUT', body: JSON.stringify({ fieldKey, action: 'HIDE' }) },
    };
  }
  return { path: `${path}?fieldKey=${encodeURIComponent(fieldKey)}`, init: { method: 'DELETE' } };
}

/** 응답이 실패면 오류 코드, 성공이면 null. 본문이 없거나 깨졌으면 'UNKNOWN'. */
export function textOverrideFailureCode(ok: boolean, body: unknown): string | null {
  const envelope =
    typeof body === 'object' && body !== null
      ? (body as { success?: unknown; code?: unknown })
      : null;
  if (ok && envelope?.success === true) return null;
  return typeof envelope?.code === 'string' && envelope.code ? envelope.code : 'UNKNOWN';
}

/** 공개 리포트 요약 아래 작은 회색 글자(리포트 상세와 같은 문구, 2026-11-10 사용자 결정). */
export const PUBLICATION_AI_CAPTION = '스터디원의 임장 기록을 AI가 요약했어요.';

/**
 * 스터디장이 가린 문장이 공개본에서 바뀌는 고정 문구.
 * backend ReportPublicationTextFields.HIDDEN_TEXT 와 같아야 한다.
 */
const HIDDEN_PUBLICATION_TEXT = '[비공개 처리됨]';

/**
 * 원본 리포트 요약을 쓴 주체(공개본 응답 `summarySource`, AI-014). 서버가 생성 방식 기록으로 정한다.
 * STATIC = 쓸 만한 의견이 없어 AI 없이 만든 고정 요약(원문은 기술 문구). 화면은 요약 문장을 비교하지 않는다.
 */
export type PublicationSummarySource = 'AI' | 'STATIC' | 'UNKNOWN';

/** 공개 리포트 요약에 붙일 안내. 요약이 없거나 가렸거나 서버가 고정 요약(STATIC)이라고 알려 주면 null. */
export function publicationSummaryCaption(
  summary: string | null | undefined,
  summarySource: PublicationSummarySource | null | undefined,
): string | null {
  const text = typeof summary === 'string' ? summary.trim() : '';
  if (!text || text === HIDDEN_PUBLICATION_TEXT) return null;
  return summarySource === 'STATIC' ? null : PUBLICATION_AI_CAPTION;
}

/** AI 요약 없이 만든 리포트의 요약 자리 문구(리포트 상세와 같음, 2026-11-11 사용자 확정). */
export const PUBLICATION_FALLBACK_SUMMARY = '아직 의견이 충분하지 않아 요약은 제공하지 않았어요.';

/**
 * 공개 리포트 요약 자리에 보일 문장. 서버가 고정 요약(STATIC)이라고 알려 주면 짧은 문구로 바꾼다
 * (가린 요약은 그대로 [비공개 처리됨]). 요약이 없으면 null.
 */
export function publicationSummaryText(
  summary: string | null | undefined,
  summarySource: PublicationSummarySource | null | undefined,
): string | null {
  const text = typeof summary === 'string' ? summary.trim() : '';
  if (!text) return null;
  if (text === HIDDEN_PUBLICATION_TEXT) return summary ?? null;
  return summarySource === 'STATIC' ? PUBLICATION_FALLBACK_SUMMARY : (summary ?? null);
}

/** 공개 리포트 분야별 카드 판단에 필요한 공개본 값. */
export interface PublicationCategoryState {
  dataSufficient: boolean;
  participantOpinions: readonly unknown[];
}

/** 보일 분야별 카드. 참여자 의견이 하나도 없는 분야는 숨긴다(순서 유지). */
export function visiblePublicationCategories<T extends PublicationCategoryState>(
  categories: readonly T[],
): T[] {
  return categories.filter((category) => category.participantOpinions.length > 0);
}

/** 보일 분야별 카드가 하나도 없을 때 섹션에 한 번만 보이는 문구(2026-11-11 사용자 확정). */
export const PUBLICATION_CATEGORY_EMPTY_MESSAGE =
  '아직 의견이 충분하지 않아 카테고리별 요약은 준비되지 않았어요.';
