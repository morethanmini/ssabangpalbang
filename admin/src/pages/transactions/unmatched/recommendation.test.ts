import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { ApiError, ForbiddenError } from '@/api/client';
import {
  getGapRecommendations,
  transactionGapKeys,
  type GapRecommendation,
} from '@/api/transactionGaps';

import {
  recommendationNotes,
  recommendationNotice,
  shouldAutoGeocode,
  type RecommendationState,
} from './recommendation';
import { makeRecommendation } from './testFixtures';
import { refreshGapRecommendations } from './useGapRecommendation';

const baseState: RecommendationState = {
  data: null,
  loading: false,
  geocoding: false,
  unsupported: false,
  loadError: null,
  geocodeError: null,
};

const withData = (patch: Partial<GapRecommendation>): RecommendationState => ({
  ...baseState,
  data: makeRecommendation(patch),
});

describe('자동 지오코딩 여부', () => {
  it('캐시 없음(NOT_GEOCODED)·낡음(stale)이면 1회 자동', () => {
    expect(shouldAutoGeocode(makeRecommendation({ status: 'NOT_GEOCODED' }), false)).toBe(true);
    expect(shouldAutoGeocode(makeRecommendation({ stale: true }), false)).toBe(true);
    expect(
      shouldAutoGeocode(makeRecommendation({ status: 'SKIPPED_NO_APARTMENT', stale: true }), false),
    ).toBe(true);
  });

  it('이미 불렀으면·FAILED 면·최신이면 부르지 않는다', () => {
    expect(shouldAutoGeocode(makeRecommendation({ status: 'NOT_GEOCODED' }), true)).toBe(false);
    expect(shouldAutoGeocode(makeRecommendation({ status: 'FAILED' }), false)).toBe(false);
    expect(shouldAutoGeocode(makeRecommendation({ status: 'FAILED', stale: true }), false)).toBe(
      false,
    );
    expect(shouldAutoGeocode(makeRecommendation(), false)).toBe(false);
    expect(shouldAutoGeocode(makeRecommendation({ status: 'NOT_FOUND' }), false)).toBe(false);
    expect(shouldAutoGeocode(null, false)).toBe(false);
  });
});

describe('상태 안내', () => {
  it('후보가 있으면 안내 없음', () => {
    expect(recommendationNotice(withData({}))).toBeNull();
  });

  it('계산 중이면 스피너 안내가 가장 먼저', () => {
    expect(recommendationNotice({ ...withData({}), geocoding: true })).toMatchObject({
      tone: 'loading',
      message: '대표 주소로 위치를 찾고 있어요',
    });
    expect(recommendationNotice({ ...baseState, loading: true })?.tone).toBe('loading');
  });

  it('FAILED 는 오류 코드·시도 수 + "다시 시도"', () => {
    const notice = recommendationNotice(
      withData({
        status: 'FAILED',
        candidates: [],
        failure: { errorCode: 'KAKAO_HTTP_503', attemptCount: 2, attemptedAt: '' },
      }),
    );
    expect(notice).toMatchObject({ tone: 'error', action: 'retry' });
    expect(notice?.message).toBe('대표 주소 위치를 찾다가 실패했어요(KAKAO_HTTP_503 · 2회 시도)');
  });

  it('NOT_FOUND·NO_ADDRESS·SKIPPED_NO_APARTMENT 는 버튼 없는 안내', () => {
    expect(recommendationNotice(withData({ status: 'NOT_FOUND', candidates: [] }))).toMatchObject({
      tone: 'warning',
      message: '대표 주소로 위치를 찾지 못했어요',
      action: null,
    });
    expect(recommendationNotice(withData({ status: 'NO_ADDRESS', candidates: [] }))?.key).toBe(
      'noAddress',
    );
    expect(
      recommendationNotice(withData({ status: 'SKIPPED_NO_APARTMENT', candidates: [] }))?.key,
    ).toBe('skipped');
  });

  it('반경 밖만 있으면 상한과 가장 가까운 거리', () => {
    const notice = recommendationNotice(
      withData({ candidates: [], emptyReason: 'NONE_WITHIN_RADIUS', nearestDistanceMeters: 1420 }),
    );
    expect(notice?.message).toBe(
      '대표 주소에서 1,000m 안에 단지가 없어요(가장 가까운 단지 1,420m)',
    );
  });

  it('모르는 status·emptyReason 은 원래 값으로 안내', () => {
    expect(recommendationNotice(withData({ status: 'NEW_STATE', candidates: [] }))?.message).toBe(
      '거리 추천 결과를 표시할 수 없어요(NEW_STATE)',
    );
    expect(
      recommendationNotice(withData({ candidates: [], emptyReason: 'NEW_REASON' }))?.message,
    ).toContain('NEW_REASON');
  });

  it('POST 503 이면 위치 조회 불가 + "다시 시도"(자동 재시도 없음)', () => {
    const error = new ApiError(503, 'APARTMENT_GEOCODING_UNAVAILABLE', '좌표 조회 불가');
    expect(
      recommendationNotice({ ...withData({ status: 'NOT_GEOCODED' }), geocodeError: error }),
    ).toMatchObject({ key: 'unavailable', tone: 'error', action: 'retry' });
  });

  it('옛 서버(404)는 지원 안 함 안내만(버튼 없음)', () => {
    const state = { ...baseState, unsupported: true };
    expect(recommendationNotice(state)).toMatchObject({ key: 'unsupported', action: null });
  });

  it('조회 실패는 "다시 불러오기", 403 은 버튼 없음', () => {
    expect(
      recommendationNotice({ ...baseState, loadError: new ApiError(500, null, '오류') })?.action,
    ).toBe('reload');
    expect(
      recommendationNotice({ ...baseState, loadError: new ForbiddenError(null, '권한') })?.action,
    ).toBeNull();
  });

  it('보조 안내: 잘린 동률 후보 수, 낡은 캐시', () => {
    expect(recommendationNotes(withData({ hiddenTiedCount: 1, stale: true }))).toEqual([
      '3번째 후보와 거리가 같은 단지 1개는 표에 없어요. 검색해서 함께 비교해 주세요.',
      '대표 주소를 계산한 뒤 원문이 바뀌었어요. 이 화면을 다시 열면 지금 원문 기준으로 다시 찾아요.',
    ]);
    expect(recommendationNotes({ ...withData({ stale: true }), geocoding: true })).toEqual([]);
  });
});

describe('자동 지오코딩 흐름(실제 client 경계)', () => {
  afterEach(() => vi.unstubAllGlobals());

  function stubServer(responses: { get: GapRecommendation[]; post: () => Response }) {
    const calls: { method: string; url: string; headers: Record<string, string>; body?: string }[] =
      [];
    let getIndex = 0;
    vi.stubGlobal('window', { location: { origin: 'http://localhost' } });
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=xsrf-1' });
    vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
      const method = init.method ?? 'GET';
      calls.push({
        method,
        url,
        headers: init.headers as Record<string, string>,
        body: init.body as string | undefined,
      });
      if (method === 'POST') return responses.post();
      const data = responses.get[Math.min(getIndex, responses.get.length - 1)];
      getIndex += 1;
      return new Response(JSON.stringify({ success: true, data }));
    });
    return calls;
  }

  async function observe(client: QueryClient, aptSeq: string) {
    const observer = new QueryObserver(client, {
      queryKey: transactionGapKeys.recommendations(aptSeq),
      queryFn: () => getGapRecommendations(aptSeq),
    });
    const unsubscribe = observer.subscribe(() => {});
    await vi.waitFor(() => expect(observer.getCurrentResult().data).toBeDefined());
    return { observer, unsubscribe };
  }

  it('NOT_GEOCODED → POST 정확히 1회(XSRF·force=false) → 성공 뒤 GET 다시 → 더 부르지 않음', async () => {
    const geocoded = makeRecommendation({ geocodeCalled: true });
    const calls = stubServer({
      get: [
        makeRecommendation({ status: 'NOT_GEOCODED', geocode: null, candidates: [] }),
        makeRecommendation(),
      ],
      post: () => new Response(JSON.stringify({ success: true, data: geocoded })),
    });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const { observer, unsubscribe } = await observe(client, '11500-54');
    try {
      let tried = false;
      const first = observer.getCurrentResult().data!;
      expect(shouldAutoGeocode(first, tried)).toBe(true);
      tried = true;
      await refreshGapRecommendations(client, '11500-54', false);

      const posts = calls.filter((call) => call.method === 'POST');
      const gets = calls.filter((call) => call.method === 'GET');
      expect(posts).toHaveLength(1);
      expect(posts[0].url).toBe(
        '/api/v1/admin/apartment/transaction-gaps/groups/11500-54/recommendations/geocode',
      );
      expect(posts[0].headers['X-XSRF-TOKEN']).toBe('xsrf-1');
      expect(JSON.parse(posts[0].body ?? '{}')).toEqual({ force: false });
      expect(gets).toHaveLength(2);
      expect(gets[1].url).toBe(
        '/api/v1/admin/apartment/transaction-gaps/groups/11500-54/recommendations',
      );
      const after = observer.getCurrentResult().data!;
      expect(after.status).toBe('GEOCODED');
      expect(shouldAutoGeocode(after, tried)).toBe(false);
    } finally {
      unsubscribe();
      client.clear();
    }
  });

  it('POST 503 이면 오류를 던지고 GET 을 다시 부르지 않는다. FAILED 응답은 자동 POST 대상이 아니다', async () => {
    const calls = stubServer({
      get: [makeRecommendation({ status: 'FAILED', candidates: [], geocode: null })],
      post: () =>
        new Response(
          JSON.stringify({
            success: false,
            code: 'APARTMENT_GEOCODING_UNAVAILABLE',
            message: '좌표 조회 불가',
            data: null,
          }),
          { status: 503 },
        ),
    });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const { observer, unsubscribe } = await observe(client, '11500-54');
    try {
      expect(shouldAutoGeocode(observer.getCurrentResult().data, false)).toBe(false);
      const error = await refreshGapRecommendations(client, '11500-54', true).catch((e) => e);
      expect(error).toBeInstanceOf(ApiError);
      expect((error as ApiError).code).toBe('APARTMENT_GEOCODING_UNAVAILABLE');
      const post = calls.find((call) => call.method === 'POST');
      expect(JSON.parse(post?.body ?? '{}')).toEqual({ force: true });
      expect(calls.filter((call) => call.method === 'GET')).toHaveLength(1);
      expect(
        recommendationNotice({
          ...baseState,
          data: observer.getCurrentResult().data!,
          geocodeError: error,
        })?.key,
      ).toBe('unavailable');
    } finally {
      unsubscribe();
      client.clear();
    }
  });
});
