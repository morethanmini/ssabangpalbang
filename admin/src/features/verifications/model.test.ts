import { describe, expect, it } from 'vitest';

import { EMPTY_LABEL } from '@/utils/format';

import { parseDetail } from './api';
import { DETAIL } from './fixtures';
import {
  initialChecks,
  reasonLabel,
  rejectChecks,
  residenceActions,
  residenceWarnings,
  supplementReasonsFor,
  waitingDays,
} from './model';
import type { MatchChecks } from './types';

const ALL: MatchChecks = {
  nameMatched: true,
  addressMatched: true,
  recentIssued: true,
  issuerVerified: true,
};
const NONE: MatchChecks = {
  nameMatched: false,
  addressMatched: false,
  recentIssued: false,
  issuerVerified: false,
};

const detail = (patch: Record<string, unknown> = {}, app: Record<string, unknown> = {}) =>
  parseDetail({ ...DETAIL, ...patch, application: { ...DETAIL.application, ...app } });

describe('residenceActions', () => {
  it('제출됨은 심사 시작, 대조 4항목이 다 있어야 승인', () => {
    expect(residenceActions(detail(), NONE, 1)).toMatchObject({
      startReview: 'start',
      decide: true,
      approve: false,
      revoke: false,
    });
    expect(residenceActions(detail(), { ...ALL, issuerVerified: false }, 1).approve).toBe(false);
    expect(residenceActions(detail(), ALL, 1).approve).toBe(true);
  });

  it('심사 중은 내가 맡았으면 시작 버튼이 없고, 남이 맡았으면 내가 맡기', () => {
    const inReview = detail({ reviewerAdminId: 7 }, { status: 'IN_REVIEW' });
    expect(residenceActions(inReview, ALL, 7).startReview).toBeNull();
    expect(residenceActions(inReview, ALL, 1).startReview).toBe('takeOver');
  });

  it('본인확인 연결이 없으면 4항목이 다 있어도 승인을 막고 보완은 열어 둔다', () => {
    const actions = residenceActions(detail({ identityLinked: false }), ALL, 1);
    expect(actions.approve).toBe(false);
    expect(actions.decide).toBe(true);
    expect(actions.approveBlockedReason).toContain('본인확인 다시 받기');
  });

  it('탈퇴 유예 회원·끝난 신청은 아무 결정도 못 한다', () => {
    expect(residenceActions(detail({ memberActive: false }), ALL, 1)).toMatchObject({
      startReview: null,
      decide: false,
      approve: false,
    });
    expect(residenceActions(detail({}, { status: 'REJECTED' }), ALL, 1).decide).toBe(false);
  });

  it('회수는 승인 이력이 있고 아직 심사자 회수 전이면 만료·이사 뒤에도 된다', () => {
    const approved = { approvedAt: '2026-11-01T00:00:00Z', validUntil: '2027-11-01T00:00:00Z' };
    expect(residenceActions(detail({}, { ...approved, status: 'APPROVED' }), NONE, 1).revoke).toBe(
      true,
    );
    expect(
      residenceActions(
        detail({}, { ...approved, status: 'REVOKED', endReason: 'MOVED_OUT' }),
        NONE,
        1,
      ).revoke,
    ).toBe(true);
    expect(
      residenceActions(
        detail({}, { ...approved, status: 'REVOKED', endReason: 'ADMIN_REVOKED' }),
        NONE,
        1,
      ).revoke,
    ).toBe(false);
    expect(residenceActions(detail({}, { status: 'REJECTED' }), NONE, 1).revoke).toBe(false);
  });
});

describe('residenceWarnings', () => {
  it('정상 신청은 경고가 없다', () => {
    expect(residenceWarnings(detail())).toEqual([]);
  });

  it('본인확인 없음·탈퇴 유예·원본 파기·재제출 회차를 알려 준다', () => {
    const warnings = residenceWarnings(
      detail(
        {
          identityLinked: false,
          memberActive: false,
          files: [
            { fileId: 41, round: 1, viewable: false },
            { fileId: 42, round: 2, viewable: false },
          ],
        },
        { round: 2 },
      ),
    );
    expect(warnings).toHaveLength(4);
    expect(warnings.join(' ')).toContain('파기');
  });

  it('이번 회차 파일이 없으면 알려 준다', () => {
    expect(
      residenceWarnings(
        detail({ files: [{ fileId: 41, round: 1, viewable: true }] }, { round: 2 }),
      ),
    ).toContain('이번 회차에 제출된 증빙 파일이 없어요.');
  });
});

describe('helpers', () => {
  it('저장된 대조 결과의 null(미확인)은 체크 안 함으로', () => {
    expect(initialChecks(detail({ nameMatched: true, addressMatched: false }))).toEqual({
      ...NONE,
      nameMatched: true,
    });
  });

  it('반려 때 저장값도 체크도 없는 항목은 미확인으로 남기려고 보내지 않음', () => {
    const d = detail({ nameMatched: true, addressMatched: false });
    expect(rejectChecks(d, initialChecks(d))).toEqual({ nameMatched: true, addressMatched: false });
    expect(rejectChecks(d, { ...initialChecks(d), recentIssued: true })).toEqual({
      nameMatched: true,
      addressMatched: false,
      recentIssued: true,
    });
  });

  it('본인확인이 붙어 있으면 본인확인 다시 받기 보완은 고를 수 없음', () => {
    expect(supplementReasonsFor(detail())).not.toContain('IDENTITY_REVERIFY');
    expect(supplementReasonsFor(detail({ identityLinked: false }))).toContain('IDENTITY_REVERIFY');
  });

  it('사유 코드는 보완·반려·끝난 이유 표에서 찾고 모르면 그대로', () => {
    expect(reasonLabel('IDENTITY_REVERIFY')).toBe('본인확인 다시 받기');
    expect(reasonLabel('REUSE_SUSPECTED')).toBe('재사용·위변조 의심');
    expect(reasonLabel('MOVED_OUT')).toBe('이사(본인)');
    expect(reasonLabel('NEW_CODE')).toBe('NEW_CODE');
    expect(reasonLabel(null)).toBe(EMPTY_LABEL);
  });

  it('대기 일수는 제출 뒤 지난 날(내림), 시각이 없거나 미래면 null·0', () => {
    const now = new Date('2026-11-13T02:00:00Z');
    expect(waitingDays('2026-11-09T01:00:00Z', now)).toBe(4);
    expect(waitingDays(null, now)).toBeNull();
    expect(waitingDays('2026-11-14T00:00:00Z', now)).toBe(0);
  });
});
