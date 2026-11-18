import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError, ForbiddenError, setUnauthorizedHandler } from '@/api/client';

import {
  approveApplication,
  issueEvidenceViewUrl,
  listApplications,
  overrideVisitCertification,
  parseDetail,
  parseVisitCertification,
  revealVerifiedName,
} from './api';
import { DETAIL, LIST_ITEM, VISIT } from './fixtures';

const response = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

beforeEach(() => {
  vi.stubGlobal('window', { location: { origin: 'https://admin.test' } });
  vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=csrf-1' });
});

afterEach(() => {
  vi.unstubAllGlobals();
  setUnauthorizedHandler(null);
});

describe('parse', () => {
  it('상세의 대조 4항목은 미확인(null)을 그대로 두고 checks 로 묶는다', () => {
    const detail = parseDetail(DETAIL);
    expect(detail.checks).toEqual({
      nameMatched: null,
      addressMatched: null,
      recentIssued: null,
      issuerVerified: null,
    });
    expect(detail.files).toEqual([{ fileId: 41, round: 1, viewable: true }]);
  });

  it('모르는 상태·서류 종류는 화면에 넘기지 않는다', () => {
    expect(() =>
      parseDetail({ ...DETAIL, application: { ...DETAIL.application, status: 'DONE' } }),
    ).toThrow(ApiError);
    expect(() => parseVisitCertification({ ...VISIT, source: 'GPS' })).toThrow(ApiError);
  });
});

describe('calls', () => {
  it('열린 신청 목록은 status 없이 page·size 만 보낸다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      response({
        success: true,
        data: { content: [LIST_ITEM], totalElements: 1, page: 0, size: 20, totalPages: 1 },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);
    const page = await listApplications(null, 0);
    expect(fetchMock.mock.calls[0][0]).toBe(
      '/api/v1/admin/review/residence-applications?page=0&size=20',
    );
    expect(page.content[0].nickname).toBe('테스트회원');
  });

  it('승인은 대조 4항목을 본문으로, CSRF 헤더를 실어 보낸다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(response({ success: true, data: DETAIL }));
    vi.stubGlobal('fetch', fetchMock);
    const checks = {
      nameMatched: true,
      addressMatched: true,
      recentIssued: true,
      issuerVerified: true,
    };
    await approveApplication(DETAIL.application.applicationId, checks);
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(
      `/api/v1/admin/review/residence-applications/${DETAIL.application.applicationId}/approve`,
    );
    expect(init.method).toBe('POST');
    expect(init.headers['X-XSRF-TOKEN']).toBe('csrf-1');
    expect(JSON.parse(init.body)).toEqual(checks);
  });

  it('원본 열람 URL 은 https 만 받는다', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        response({
          success: true,
          data: { fileId: 41, viewUrl: 'javascript:alert(1)', expiresAt: null },
        }),
      ),
    );
    await expect(issueEvidenceViewUrl(41)).rejects.toBeInstanceOf(ApiError);

    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        response({
          success: true,
          data: {
            fileId: 41,
            viewUrl: 'https://storage.test/a?sig=1',
            expiresAt: '2026-11-09T01:05:00Z',
          },
        }),
      ),
    );
    expect((await issueEvidenceViewUrl(41)).viewUrl).toBe('https://storage.test/a?sig=1');
  });

  it('지정 심사자가 아니면 서버의 공용 403 코드를 ForbiddenError로 그대로 올린다', async () => {
    // BE-074 verified-name은 전용 코드 없이 COMMON_FORBIDDEN을 낸다(view-url의 RESIDENCE_EVIDENCE_REVIEWER_REQUIRED와 다름).
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        response(
          {
            success: false,
            code: 'COMMON_FORBIDDEN',
            message: '접근 권한이 없습니다.',
          },
          403,
        ),
      ),
    );
    const error = await revealVerifiedName('6a1c0f7e').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ForbiddenError);
    expect((error as ForbiddenError).code).toBe('COMMON_FORBIDDEN');
  });

  it('임장 인증 보정은 회원·아파트·동작·사유를 보낸다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(response({ success: true, data: VISIT }));
    vi.stubGlobal('fetch', fetchMock);
    const body = { memberId: 12, apartmentId: 3, action: 'GRANT' as const, reason: 'GPS 오차' };
    const result = await overrideVisitCertification(body);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/admin/review/visit-certifications/overrides');
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual(body);
    expect(result.overrides[0].adminLoginId).toBe('reviewer');
  });
});
