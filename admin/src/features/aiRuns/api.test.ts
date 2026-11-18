import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  ApiError,
  ForbiddenError,
  SessionExpiredError,
  setUnauthorizedHandler,
} from '@/api/client';

import { DETAIL, RUN, SUMMARY } from './aiRunsFixtures';
import { loadRunDetail, loadRuns, loadSummary, parseRun, parseSummary } from './api';

const response = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

beforeEach(() => {
  vi.stubGlobal('window', { location: { origin: 'https://admin.test' } });
});

afterEach(() => {
  vi.unstubAllGlobals();
  setUnauthorizedHandler(null);
});

describe('parse', () => {
  it('정상 응답을 그대로 통과시킨다', () => {
    expect(parseRun(RUN)).toEqual(RUN);
    expect(parseSummary(SUMMARY)).toEqual(SUMMARY);
  });

  it('미측정(null) 토큰·비용·지연은 0으로 바꾸지 않는다', () => {
    const summary = parseSummary(SUMMARY);
    expect(summary.usage.inputTokens).toBeNull();
    expect(summary.usage.costAmount).toBeNull();
    expect(parseRun({ ...RUN, durationMs: null }).durationMs).toBeNull();
  });

  it('시각이 뒤집혀 음수가 된 소요 시간은 목록을 깨지 않고 미측정으로 둔다', () => {
    expect(parseRun({ ...RUN, durationMs: -5 }).durationMs).toBeNull();
  });

  it('허용되지 않은 recordState·음수 건수는 거부한다', () => {
    expect(() => parseRun({ ...RUN, recordState: 'DONE' })).toThrow(ApiError);
    expect(() => parseSummary({ ...SUMMARY, totalRuns: -1 })).toThrow(ApiError);
  });

  it('응답에 회원 ID가 섞여 와도 결과 객체로 옮기지 않는다', () => {
    expect(parseRun({ ...RUN, memberId: 99 })).not.toHaveProperty('memberId');
  });
});

describe('load', () => {
  it('필터·커서·크기를 쿼리로 보내고 빈 값은 보내지 않는다', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(
        response({ success: true, data: { content: [RUN], nextCursor: 40, hasNext: true } }),
      );
    vi.stubGlobal('fetch', fetchMock);

    const page = await loadRuns(
      { featureType: 'REPORT', fallbackTier: 'CATALOG', from: '2026-10-25T00:00:00Z' },
      41,
    );

    const url = String(fetchMock.mock.calls[0][0]);
    expect(url).toContain('/api/v1/admin/ai-ops/executions?');
    expect(url).toContain('featureType=REPORT');
    expect(url).toContain('fallbackTier=CATALOG');
    expect(url).toContain('cursor=41');
    expect(url).toContain('size=20');
    expect(url).not.toContain('status=');
    expect(page.nextCursor).toBe(40);
  });

  it('요약·상세 경로', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(response({ success: true, data: SUMMARY }))
      .mockResolvedValueOnce(response({ success: true, data: DETAIL }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(loadSummary({ featureType: 'CHECKLIST' })).resolves.toEqual(SUMMARY);
    await expect(loadRunDetail(41)).resolves.toEqual(DETAIL);
    expect(String(fetchMock.mock.calls[0][0])).toContain(
      '/ai-ops/executions/summary?featureType=CHECKLIST',
    );
    expect(String(fetchMock.mock.calls[1][0])).toContain('/ai-ops/executions/41');
  });

  it('관리자 세션이 없으면 401, 권한이 없으면 403 오류로 끝낸다', async () => {
    const onUnauthorized = vi.fn();
    setUnauthorizedHandler(onUnauthorized);
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockResolvedValueOnce(response({ success: false, code: 'ADMIN_UNAUTHORIZED' }, 401))
        .mockResolvedValueOnce(response({ success: false, code: 'ADMIN_FORBIDDEN' }, 403)),
    );

    await expect(loadSummary({})).rejects.toBeInstanceOf(SessionExpiredError);
    expect(onUnauthorized).toHaveBeenCalledOnce();
    await expect(loadSummary({})).rejects.toBeInstanceOf(ForbiddenError);
  });
});
