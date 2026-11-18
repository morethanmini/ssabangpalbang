/** 서버 응답 모양 그대로의 합성 자료(실명·실주소 아님). */
export const APPLICATION = {
  applicationId: '0b8f8d1e-7c33-4a43-9b0b-2f6a3c0f8a11',
  apartmentId: 3,
  apartmentName: '테스트 단지',
  documentType: 'MAIL',
  status: 'SUBMITTED',
  round: 1,
  reasonCode: null,
  reasonMessage: null,
  supplementDueAt: null,
  submittedAt: '2026-11-09T01:00:00Z',
  decidedAt: null,
  approvedAt: null,
  validUntil: null,
  endedAt: null,
  endReason: null,
};

export const DETAIL = {
  application: APPLICATION,
  memberId: 12,
  nickname: '테스트회원',
  memberActive: true,
  apartmentAddress: '서울 테스트구 테스트로 1',
  identityVerificationRequestId: '6a1c0f7e-2d2b-4b36-8f0e-9d1b5f3c2a10',
  identityLinked: true,
  reviewerAdminId: null,
  nameMatched: null,
  addressMatched: null,
  recentIssued: null,
  issuerVerified: null,
  files: [{ fileId: 41, round: 1, viewable: true }],
  events: [
    { action: 'SUBMITTED', adminId: null, reasonCode: null, createdAt: '2026-11-09T01:00:00Z' },
  ],
};

export const LIST_ITEM = {
  applicationId: APPLICATION.applicationId,
  memberId: 12,
  nickname: '테스트회원',
  apartmentId: 3,
  apartmentName: '테스트 단지',
  documentType: 'MAIL',
  status: 'SUBMITTED',
  round: 1,
  submittedAt: '2026-11-09T01:00:00Z',
  reviewerAdminId: null,
};

export const VISIT = {
  memberId: 12,
  apartmentId: 3,
  certified: true,
  source: 'ADMIN_GRANT',
  participated: false,
  participations: [],
  overrides: [
    {
      overrideId: 5,
      action: 'GRANT',
      reason: 'GPS 오차, 스터디장 확인',
      adminLoginId: 'reviewer',
      createdAt: '2026-11-09T02:00:00Z',
    },
  ],
  changed: true,
};
