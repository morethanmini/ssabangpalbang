import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const feed = await loadModule('presaleFeed');
const bounds = { ne: [127.03, 37.55], sw: [127, 37.53] };
const request = (placement = 'map') => feed.buildPresaleFeedRequest({ placement, bounds }, 9);
const ad = (id = 12, changes = {}) => ({
  campaignId: id,
  revision: 2,
  id: `presale-${id}`,
  category: 'PRESALE',
  campaignType: 'PRESALE',
  advertiserName: '검수 광고주',
  title: '서울 분양 안내',
  description: '공식 자료 확인',
  actionLabel: '분양 정보 보기',
  status: 'APPROVED',
  businessActive: true,
  startsAt: '2026-10-28T01:00:00Z',
  endsAt: '2026-10-30T01:00:00Z',
  placements: ['map', 'list'],
  regionCodes: ['11680'],
  location: { longitude: 127.015, latitude: 37.54 },
  ...changes,
});
const body = (changes = {}) => ({
  success: true,
  code: 'CAMPAIGN_FEED_SUCCESS',
  data: {
    mode: 'LIVE',
    displayEnabled: true,
    asOf: '2026-10-29T01:00:00Z',
    items: [ad()],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: 3, minRepeatMs: 600000, listGap: 6 },
    ...changes,
  },
});
const response = (value = body(), status = 200) => new Response(JSON.stringify(value), { status });

test('LIVE 공개 필드만 정규화하고 계약·원본·관리자 필드는 캐시에 남기지 않는다', async () => {
  const value = body({
    items: [
      ad(12, {
        contract: 'private',
        imageUri: 'https://private.example.com/a',
        createdByAdminId: 44,
      }),
    ],
    internalContact: 'private',
  });
  const result = await feed.fetchPresaleFeed(request(), async () => response(value));
  assert.equal(result.mode, 'LIVE');
  assert.equal(result.displayEnabled, true);
  assert.deepEqual(result.policy, { maxCount: 3, minRepeatMs: 600000, listGap: 6 });
  assert.deepEqual(result.items, [{...ad(),measurementSource:'LIVE'}]);
  assert.equal(JSON.stringify(result).includes('private'), false);
  assert.equal(JSON.stringify(result).includes('createdByAdminId'), false);
  assert.equal(Number.isFinite(result.requestStartedAt), true);
});

test('LIST 응답은 목록 정책2개를 보존하고 미분양 유형을 구분한다', async () => {
  const result = await feed.fetchPresaleFeed(request('list'), async () =>
    response(
      body({
        items: [ad(12, { campaignType: 'UNSOLD' })],
        policy: { maxCount: 2, minRepeatMs: 600000, listGap: 6 },
      }),
    ),
  );
  assert.equal(result.policy.maxCount, 2);
  assert.equal(result.items[0].campaignType, 'UNSOLD');
});

test('LIVE라도 미검수·범위 밖·기간 밖·타입/지역/필수 필드 오염 응답은 거부한다', async () => {
  for (const change of [
    { category: 'LISTING' },
    { campaignType: 'SERVICE' },
    { status: 'DRAFT' },
    { businessActive: false },
    { id: 'presale-999' },
    { campaignId: Number.MAX_SAFE_INTEGER + 1 },
    { revision: 0 },
    { advertiserName: ' ' },
    { title: '\u0000' },
    { startsAt: '2026-10-30T01:00:00Z' },
    { endsAt: '2026-10-29T01:00:00Z' },
    { regionCodes: ['11999'] },
    { regionCodes: ['26'] },
    { placements: ['detail'] },
    { location: { longitude: 128, latitude: 37.54 } },
    { location: { longitude: 127.015, latitude: NaN } },
  ])
    await assert.rejects(
      feed.fetchPresaleFeed(request(), async () => response(body({ items: [ad(12, change)] }))),
    );
  for (const change of [
    { mode: 'ADMIN_PREVIEW' },
    { displayEnabled: false },
    { asOf: 'broken' },
    { policy: { maxCount: null, minRepeatMs: 600000, listGap: 6 } },
    { policy: { maxCount: 3, minRepeatMs: null, listGap: 6 } },
    { policy: { maxCount: 3, minRepeatMs: -1, listGap: 6 } },
    { policy: { maxCount: 3, minRepeatMs: 600000, listGap: 0 } },
    { items: Array.from({ length: 21 }, (_, i) => ad(30 - i)) },
  ])
    await assert.rejects(feed.fetchPresaleFeed(request(), async () => response(body(change))));
});

test('빈 필터 페이지의 감소하는 keyset을 이어 읽고 모든 페이지에 인증·취소 경계를 전달한다', async () => {
  const calls = [],
    controller = new AbortController();
  const result = await feed.fetchPresaleFeed(
    request(),
    async (...args) => {
      calls.push(args);
      return response(
        calls.length === 1 ? body({ items: [], hasMore: true, nextCursor: 90 }) : body(),
      );
    },
    controller.signal,
  );
  assert.equal(calls.length, 2);
  assert.equal(calls[1][0], request().path + '&beforeId=90');
  assert.deepEqual(result.items, [{...ad(),measurementSource:'LIVE'}]);
  assert.equal(result.hasMore, false);
  assert.equal(result.nextCursor, null);
  for (const call of calls) {
    assert.equal(call[1].credentials, 'omit');
    assert.equal(call[1].cache, 'no-store');
    assert.equal(call[1].signal, controller.signal);
    assert.deepEqual(call[2], { expectedSessionVersion: 9 });
  }
});

test('반복·역행·잘못된 커서와 페이지 중 정책·mode 변경은 전체 응답을 거부한다', async () => {
  for (const next of [90, 91, 0, -1, null, '80']) {
    let count = 0;
    await assert.rejects(
      feed.fetchPresaleFeed(request(), async () =>
        response(
          ++count === 1
            ? body({ items: [], hasMore: true, nextCursor: 90 })
            : body({ items: [], hasMore: true, nextCursor: next }),
        ),
      ),
    );
    assert.equal(count <= 2, true);
  }
  for (const change of [
    { policy: { maxCount: 1, minRepeatMs: 600000, listGap: 6 } },
    {
      mode: 'DISABLED',
      displayEnabled: false,
      items: [],
      policy: { maxCount: null, minRepeatMs: null, listGap: null },
    },
  ]) {
    let count = 0;
    await assert.rejects(
      feed.fetchPresaleFeed(request(), async () =>
        response(++count === 1 ? body({ items: [], hasMore: true, nextCursor: 90 }) : body(change)),
      ),
    );
  }
});

test('후속 페이지 실패·세션 변경·취소 시 앞 페이지 후보를 성공으로 반환하지 않는다', async () => {
  for (const reason of ['HTTP', 'SESSION', 'ABORT']) {
    let count = 0;
    const controller = new AbortController();
    await assert.rejects(
      feed.fetchPresaleFeed(
        request(),
        async () => {
          count++;
          if (count === 1)
            return response(body({ items: [ad(99)], hasMore: true, nextCursor: 90 }));
          if (reason === 'SESSION')
            throw Object.assign(new Error('changed'), { name: 'AuthSessionChangedError' });
          if (reason === 'ABORT') controller.abort();
          return response(body(), reason === 'HTTP' ? 503 : 200);
        },
        controller.signal,
      ),
    );
    assert.equal(count, 2);
  }
});

test('페이지 기술 한도는5번이며 무한 요청하지 않고 검증된 누적 후보만 남긴다', async () => {
  let count = 0;
  const result = await feed.fetchPresaleFeed(request(), async () => {
    count++;
    return response(body({ items: [ad(100 - count)], nextCursor: 100 - count, hasMore: true }));
  });
  assert.equal(count, 5);
  assert.equal(result.items.length, 5);
  assert.equal(result.hasMore, true);
  assert.equal(result.nextCursor, 95);
});

test('중복·커서 밖 후보를 뒤 페이지에 섞으면 거부한다', async () => {
  let count = 0;
  await assert.rejects(
    feed.fetchPresaleFeed(request(), async () =>
      response(
        ++count === 1
          ? body({ items: [ad(99)], nextCursor: 90, hasMore: true })
          : body({ items: [ad(99)] }),
      ),
    ),
  );
});
