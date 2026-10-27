import { describe, expect, it } from 'vitest';

import * as copy from './copy';

function collectStrings(value: unknown, out: string[] = []): string[] {
  if (typeof value === 'string') out.push(value);
  else if (Array.isArray(value)) value.forEach((item) => collectStrings(item, out));
  else if (value && typeof value === 'object')
    Object.values(value).forEach((item) => collectStrings(item, out));
  return out;
}

describe('아파트 화면 문구', () => {
  const { FORBIDDEN_PHRASES, ...rest } = copy;
  const generated = [
    copy.matchingWarningSummary({
      code: 'MATCHING_MAY_CHANGE',
      affectedTransactions: 12,
      fromThisApartment: 3,
      fromOtherApartments: 8,
      withoutSource: 1,
      message: '',
    }),
    ...(['UNMATCHED', 'LINK_REVIEW', 'OTHER', null] as const).flatMap((screen) => [
      copy.registerContextCopy('11680-9999', screen) ?? '',
      copy.registerContextCopy(undefined, screen) ?? '',
    ]),
    ...(['UNMATCHED', 'LINK_REVIEW', 'OTHER'] as const).flatMap((screen) => {
      const returnCopy = copy.registerReturnCopy(screen);
      return [returnCopy.back, returnCopy.ok, returnCopy.created('A10020000')];
    }),
    copy.PLACE_SEARCH_COPY.searchFailed('http://localhost:5174'),
    copy.PLACE_SEARCH_COPY.loadFailed('http://localhost:5174'),
    copy.PLACE_SEARCH_COPY.jibun('서울 강남구 개포동 189'),
  ];
  const all = [...collectStrings(rest), ...generated];

  it('문구가 비어 있지 않다', () => {
    expect(all.length).toBeGreaterThan(30);
  });

  it.each(FORBIDDEN_PHRASES)('어떤 문구에도 "%s" 가 없다', (phrase) => {
    for (const text of all) expect(text).not.toContain(phrase);
  });

  it('등록 진입 문맥: 돌아갈 화면 이름을 returnTo 종류로 고른다', () => {
    expect(copy.registerContextCopy('11680-9999', 'UNMATCHED')).toBe(
      '미매칭 화면에서 왔어요(실거래 aptSeq 11680-9999). 등록하거나 기존 단지를 고르면 미매칭 화면으로 돌아가요.',
    );
    expect(copy.registerContextCopy('11680-9001', 'LINK_REVIEW')).toBe(
      '검수·재연결 화면에서 왔어요(실거래 aptSeq 11680-9001). 등록하거나 기존 단지를 고르면 검수·재연결 화면으로 돌아가요.',
    );
    expect(copy.registerContextCopy(undefined, 'OTHER')).toBe(
      '이전 화면에서 왔어요. 등록하거나 기존 단지를 고르면 이전 화면으로 돌아가요.',
    );
    const linkReview = copy.registerReturnCopy('LINK_REVIEW');
    expect(linkReview.back).toBe('검수·재연결 화면으로');
    expect(linkReview.ok).toBe('검수·재연결 화면으로 돌아가기');
    expect(linkReview.created('A1')).not.toContain('미매칭');
  });

  it('returnTo 가 없거나 무시되면(null) "돌아가요" 안내가 없다', () => {
    expect(copy.registerContextCopy('11680-9999', null)).toBe(
      '실거래 aptSeq 11680-9999의 원문 값으로 채웠어요.',
    );
    expect(copy.registerContextCopy('11680-9999', null)).not.toContain('돌아가');
    expect(copy.registerContextCopy(undefined, null)).toBeNull();
  });

  it('판정 3종은 제목·톤이 모두 다르다', () => {
    const verdicts = Object.values(copy.VERDICT_COPY);
    expect(new Set(verdicts.map((v) => v.title)).size).toBe(3);
    expect(new Set(verdicts.map((v) => v.tone)).size).toBe(3);
  });

  it('빈 결과·후보 없음 문구는 정해진 안내를 쓴다', () => {
    expect(copy.LIST_COPY.emptyFiltered).toBe(
      "검색 결과가 없어요. 표기(띄어쓰기·'아파트'·'N단지')가 다를 수 있어요.",
    );
    expect(copy.VERDICT_COPY.NO_CANDIDATE.description).toContain('표기가 다르면 못 찾을 수 있어요');
    expect(copy.VERDICT_COPY.NO_CANDIDATE.description).toContain(
      'K-apt 등록 여부는 확정할 수 없어요',
    );
    expect(copy.VERDICT_COPY.KAPT_LOAD_FAILED.description).toContain('아파트 동기화를 다시 실행');
  });

  it('적재 실패 사유 라벨과 매칭 경고 요약', () => {
    expect(copy.KAPT_LOAD_FAILURE_REASON_LABELS.BASIC_INFO_NOT_FOUND).toBe(
      'K-apt 기본정보 수집 실패',
    );
    expect(copy.KAPT_LOAD_FAILURE_REASON_LABELS.GEOCODING_FAILED).toBe('K-apt 좌표 변환 실패');
    expect(generated[0]).toBe(
      '다음 수집에서 매칭이 바뀔 수 있는 저장 거래 12건(이 단지 3·다른 단지 8, 원문 없음 1)',
    );
  });

  it('지도 장소 검색 문구: 실패 안내는 env 이름·현재 주소만 쓴다', () => {
    const origin = 'http://localhost:5174';
    expect(copy.PLACE_SEARCH_COPY.loadFailed(origin)).toContain(`지금 주소: ${origin}`);
    expect(copy.PLACE_SEARCH_COPY.searchFailed(origin)).toContain(`지금 주소: ${origin}`);
    expect(copy.PLACE_SEARCH_COPY.noKey).toContain('VITE_KAKAO_MAP_APP_KEY');
    expect(copy.PLACE_SEARCH_COPY.jibun('서울 강남구 개포동 189')).toBe(
      '지번: 서울 강남구 개포동 189 (참고, 저장하지 않아요)',
    );
    expect(copy.DUPLICATE_CHECK_COPY.notCheckedPlace).toContain('자동으로');
  });
});
