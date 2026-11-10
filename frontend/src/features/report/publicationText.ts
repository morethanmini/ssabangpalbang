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

/** 가리기·되돌리기 오류 문구. 여기 없는 코드는 null(공개 흐름 공통 문구를 쓴다). */
export function textOverrideErrorMessage(code: string | undefined): string | null {
  switch (code) {
    case 'REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED':
      return '이미 해결됐거나 가릴 수 없는 문장이에요. 화면을 새로 고쳐 주세요.';
    case 'COMMUNICATION_RESTRICTED':
      return '소통 제한 기간에는 문장을 가릴 수 없어요.';
    case 'UGC_RULES_AGREEMENT_REQUIRED':
      return '커뮤니티 이용 규칙에 동의한 뒤 다시 시도해 주세요.';
    default:
      return null;
  }
}
