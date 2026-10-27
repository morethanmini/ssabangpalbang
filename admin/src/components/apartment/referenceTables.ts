/**
 * 병합·이관 결과의 moves·deletions 테이블 이름 → 한국어 라벨(이 순서로 표시).
 * 모르는 키는 원래 이름 그대로 뒤에 붙여 서버가 키를 늘려도 깨지지 않게 합니다.
 */
export const REFERENCE_TABLE_ORDER = [
  'apartment_transaction',
  'study',
  'report',
  'post',
  'chatbot_conversation',
  'apartment_rag_document',
  'apartment_match_rule',
  'apartment_kapt_link_decision',
  'property_listing',
  'apartment_review_pending',
  'apartment_favorite',
  'apartment_image',
  'apartment_kapt_alias',
] as const;

export const REFERENCE_TABLE_LABELS: Record<string, string> = {
  apartment_transaction: '실거래',
  study: '스터디',
  report: '리포트',
  post: '게시글',
  chatbot_conversation: '챗봇 대화',
  apartment_rag_document: 'RAG 문서',
  apartment_match_rule: '수동 매칭 규칙',
  apartment_kapt_link_decision: 'K-apt 연결 결정',
  property_listing: '호가 매물',
  apartment_review_pending: '리뷰 작성 대기',
  apartment_favorite: '찜',
  apartment_image: '단지 이미지',
  apartment_kapt_alias: 'K-apt 단지코드 별칭',
};

export const MERGE_WARNING_LABELS: Record<string, string> = {
  REPORT_IN_PROGRESS: '진행 중인 리포트',
  DELETED_MATCH_RULE_MOVED: '삭제된 매칭 규칙 이전',
  UNFINISHED_RELINK: '끝나지 않은 재연결',
  INGEST_RUNNING: '적재 실행 중',
};

export const TRANSFER_WARNING_LABELS: Record<string, string> = {
  OTHER_APARTMENT_TRANSACTIONS_MOVED: '다른 아파트 거래도 옮겨짐',
  TRANSACTIONS_NOT_TO_TARGET: '대상으로 가지 않는 거래',
  TRANSACTIONS_WITHOUT_APT_SEQ: 'aptSeq 없는 거래',
  DELETED_MATCH_RULES_DISCARDED: '삭제된 매칭 규칙 버림',
  REPORT_IN_PROGRESS: '진행 중인 리포트',
  UNFINISHED_RELINK: '끝나지 않은 재연결',
  INGEST_RUNNING: '적재 실행 중',
};

export interface ReferenceCountRow {
  key: string;
  label: string;
  moved: number | null;
  deleted: number | null;
}

export function referenceLabel(key: string): string {
  return REFERENCE_TABLE_LABELS[key] ?? key;
}

/** moves·deletions 를 한 표로: 알려진 키는 고정 순서, 모르는 키는 나온 순서대로 뒤에. 없는 쪽은 null */
export function buildReferenceCountRows(
  moves: Record<string, number> | null | undefined,
  deletions: Record<string, number> | null | undefined,
): ReferenceCountRow[] {
  const movesMap = moves ?? {};
  const deletionsMap = deletions ?? {};
  const known = REFERENCE_TABLE_ORDER as readonly string[];
  const present = new Set([...Object.keys(movesMap), ...Object.keys(deletionsMap)]);
  const ordered = [
    ...known.filter((key) => present.has(key)),
    ...[...present].filter((key) => !known.includes(key)),
  ];
  return ordered.map((key) => ({
    key,
    label: referenceLabel(key),
    moved: key in movesMap ? movesMap[key] : null,
    deleted: key in deletionsMap ? deletionsMap[key] : null,
  }));
}
