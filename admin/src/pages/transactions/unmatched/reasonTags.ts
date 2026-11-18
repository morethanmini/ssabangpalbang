import type { TransactionGapGroup } from '@/api/transactionGaps';

import { reasonCounts, type StateTag } from './groupSummary';

/**
 * 사유 태그: 매처(ApartmentMatcher, match-v2)가 어느 단계에서 왜 멈췄는지를 [도로명 결과] [단지명 결과]로 보여 줍니다(건수 없음).
 * 매처 순서는 수동 규칙 → 도로명 → 법정동+단지명 → 같은 법정동 단지명 부분일치입니다.
 * - REVIEW_REQUIRED: 도로명 후보 0(또는 원문 도로명 없음) → 단지명 정확일치 0 → 부분일치 있음
 * - AMBIGUOUS_MATCH: 도로명 후보 ≥2(도로명 단계) 또는 도로명 0 → 단지명 정확일치 ≥2(단지명 단계)
 * - APARTMENT_NOT_FOUND: 모든 단계 0(태그 하나 "일치 단지 없음"), 또는 찾은 단지가 지운 수동 규칙의 아파트라 막힘
 * 단계 구분은 matchKeyCompare(대표 원문을 지금 스냅샷으로 다시 판정)가 저장 사유와 같을 때만 씁니다.
 * 그 사이 아파트가 바뀌어 판정이 달라졌으면 저장 사유만으로 확실한 태그를 씁니다.
 * 여러 사유가 섞이면 많은 사유 순으로 합치고 같은 태그는 한 번만 둡니다.
 */
export const REASON_TAG_LABELS = {
  roadMismatch: '도로명 불일치',
  roadMissing: '도로명 없음',
  roadMultiple: '도로명 복수 일치',
  noMatch: '일치 단지 없음',
  namePartial: '단지명 부분일치',
  nameMultiple: '단지명 복수 일치',
  candidateMultiple: '후보 복수 일치',
  ruleDeleted: '연결 해제한 단지',
  invalidField: '원문 형식 오류',
  parseError: '원문 숫자 오류',
} as const;

type ReasonTagKey = keyof typeof REASON_TAG_LABELS;

const REASON_TAG_TONES: Record<ReasonTagKey, StateTag['tone']> = {
  roadMismatch: 'neutral',
  roadMissing: 'neutral',
  roadMultiple: 'warning',
  noMatch: 'neutral',
  namePartial: 'warning',
  nameMultiple: 'warning',
  candidateMultiple: 'warning',
  ruleDeleted: 'info',
  invalidField: 'error',
  parseError: 'error',
};

type ReasonGroup = Pick<TransactionGapGroup, 'countsByReason' | 'matchKeyCompare'>;

/**
 * 대표 원문에 도로명 키가 없으면 도로명 단계를 건너뛴 것. 읽을 수 있는 원문이 없으면(matchKeyCompare null) 묶음 도로명
 * 목록도 같은 원문에서 오므로 알 수 없고, 대부분의 원문에 도로명이 있어 "불일치"로 둡니다.
 */
function roadMissing(group: ReasonGroup): boolean {
  return group.matchKeyCompare?.source.roadAddress.key === null;
}

/** 지금 판정이 저장 사유와 같을 때만 같은 값 아파트 목록을 씁니다 */
function sameKeys(group: ReasonGroup, code: string) {
  const compare = group.matchKeyCompare;
  if (!compare || compare.verdict.matched || compare.verdict.reasonCode !== code) return null;
  return { road: compare.sameRoadApartmentIds, name: compare.sameNameApartmentIds };
}

function keysFor(group: ReasonGroup, code: string): ReasonTagKey[] {
  const road: ReasonTagKey = roadMissing(group) ? 'roadMissing' : 'roadMismatch';
  switch (code) {
    case 'REVIEW_REQUIRED':
      return [road, 'namePartial'];
    case 'AMBIGUOUS_MATCH': {
      const same = sameKeys(group, code);
      if (same && same.road.length >= 2) return ['roadMultiple'];
      // 원문 도로명이 없으면 도로명 단계를 건너뛰었으니 단지명 단계에서 갈린 것
      if (same || road === 'roadMissing') return [road, 'nameMultiple'];
      return ['candidateMultiple'];
    }
    case 'APARTMENT_NOT_FOUND': {
      const same = sameKeys(group, code);
      if (same && (same.road.length > 0 || same.name.length > 0)) return ['ruleDeleted'];
      return ['noMatch'];
    }
    case 'INVALID_FIELD':
      return ['invalidField'];
    case 'PARSE_ERROR':
      return ['parseError'];
    default:
      return [];
  }
}

export function reasonTags(group: ReasonGroup): StateTag[] {
  const keys = new Set<ReasonTagKey>();
  for (const { code } of reasonCounts(group.countsByReason)) {
    for (const key of keysFor(group, code)) keys.add(key);
  }
  return [...keys].map((key) => ({
    key,
    label: REASON_TAG_LABELS[key],
    tone: REASON_TAG_TONES[key],
  }));
}
