import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  ApiError,
  ForbiddenError,
  SessionExpiredError,
  setUnauthorizedHandler,
} from '@/api/client';

import { MOCK_OVERVIEW } from './fieldVisitFixtures';
import { loadFieldVisitOverview, parseOverview } from './api';

const response = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

afterEach(() => {
  vi.unstubAllGlobals();
  setUnauthorizedHandler(null);
});

describe('parseOverview', () => {
  it('정상 응답을 그대로 통과시킨다', () => {
    expect(parseOverview(MOCK_OVERVIEW)).toEqual(MOCK_OVERVIEW);
  });

  it('좌표 불명(null·범위 밖·NaN)인 마커는 coordinateAvailable=false 로 정리한다', () => {
    const base = MOCK_OVERVIEW.markers[0];
    const out = parseOverview({
      ...MOCK_OVERVIEW,
      markers: [
        { ...base, latitude: null },
        { ...base, apartmentId: 6, latitude: 91, longitude: 127 },
        { ...base, apartmentId: 7, coordinateAvailable: false },
      ],
    });
    expect(
      out.markers.every(
        (m) => !m.coordinateAvailable && m.latitude === null && m.longitude === null,
      ),
    ).toBe(true);
  });

  it('알 수 없는 상태·잘못된 형태는 502 ApiError 다', () => {
    const bad = { ...MOCK_OVERVIEW, items: [{ ...MOCK_OVERVIEW.items[0], state: 'RUNNING' }] };
    expect(() => parseOverview(bad)).toThrow(ApiError);
    expect(() => parseOverview(null)).toThrow(ApiError);
    expect(() => parseOverview({ ...MOCK_OVERVIEW, items: 'x' })).toThrow(ApiError);
    expect(() =>
      parseOverview({
        ...MOCK_OVERVIEW,
        counts: { scheduled: -1, inProgress: 0, ended: 0, canceled: 0 },
      }),
    ).toThrow(ApiError);
  });
});

describe('loadFieldVisitOverview', () => {
  it('관리자 API 경로와 date 쿼리로 요청한다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(response({ success: true, data: MOCK_OVERVIEW }));
    vi.stubGlobal('fetch', fetchMock);
    vi.stubGlobal('window', { location: { origin: 'https://admin.test' } });
    const data = await loadFieldVisitOverview('2026-10-28');
    expect(data.items).toHaveLength(6);
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/admin/apartment/field-visits/overview?date=2026-10-28');
    expect(init.credentials).toBe('include');
  });

  it('401·403 은 공통 오류로 던지고 401 은 만료 처리기를 한 번 부른다', async () => {
    vi.stubGlobal('window', { location: { origin: 'https://admin.test' } });
    const handler = vi.fn();
    setUnauthorizedHandler(handler);
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(response({ success: false, code: 'AUTH' }, 401)),
    );
    await expect(loadFieldVisitOverview()).rejects.toBeInstanceOf(SessionExpiredError);
    expect(handler).toHaveBeenCalledTimes(1);
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(response({ success: false, code: 'FORBIDDEN' }, 403)),
    );
    await expect(loadFieldVisitOverview()).rejects.toBeInstanceOf(ForbiddenError);
  });
});
