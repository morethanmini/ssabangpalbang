import assert from 'node:assert/strict';
import { test } from 'node:test';

import { clampBox, fillBoxesBlack, rescaleBox, scaledSize } from './evidenceMasking.ts';
import {
  availableActions,
  EVIDENCE_GUIDES,
  formatRemaining,
  identityStepFromStatus,
  isIdentityUsable,
  isOpenStatus,
  presentStatus,
  residenceErrorMessage,
  REVIEW_SCOPE_NOTES,
} from './residenceVerification.ts';

const application = (patch = {}) => ({
  applicationId: 'a1',
  apartmentId: 9,
  apartmentName: '역삼경남',
  documentType: 'MAIL',
  status: 'SUBMITTED',
  round: 1,
  reasonCode: null,
  reasonMessage: null,
  supplementDueAt: null,
  submittedAt: '2026-11-10T01:00:00Z',
  decidedAt: null,
  approvedAt: null,
  validUntil: null,
  endedAt: null,
  endReason: null,
  ...patch,
});

test('열린 상태는 심사 대기·심사 중·보완 요청뿐이다', () => {
  assert.equal(isOpenStatus('SUBMITTED'), true);
  assert.equal(isOpenStatus('IN_REVIEW'), true);
  assert.equal(isOpenStatus('SUPPLEMENT_REQUESTED'), true);
  for (const status of ['APPROVED', 'REJECTED', 'EXPIRED', 'REVOKED', 'CANCELED', null]) {
    assert.equal(isOpenStatus(status), false);
  }
});

test('신청이 없으면 새 신청만 할 수 있다', () => {
  assert.deepEqual(availableActions({ badge: null, latest: null }), {
    canApply: true,
    canResubmit: false,
    resubmitNeedsIdentity: false,
    canCancel: false,
    canMoveOut: false,
  });
});

test('열린 신청이 있으면 새 신청 대신 취소, 보완 요청이면 재제출', () => {
  const inReview = availableActions({ badge: null, latest: application({ status: 'IN_REVIEW' }) });
  assert.equal(inReview.canApply, false);
  assert.equal(inReview.canCancel, true);
  assert.equal(inReview.canResubmit, false);

  const supplement = availableActions({
    badge: null,
    latest: application({ status: 'SUPPLEMENT_REQUESTED', reasonCode: 'UNREADABLE' }),
  });
  assert.equal(supplement.canResubmit, true);
  assert.equal(supplement.resubmitNeedsIdentity, false);
});

test('보완 사유가 본인확인 재요청이면 재제출에 새 본인확인이 필요하다', () => {
  const actions = availableActions({
    badge: null,
    latest: application({ status: 'SUPPLEMENT_REQUESTED', reasonCode: 'IDENTITY_REVERIFY' }),
  });
  assert.equal(actions.resubmitNeedsIdentity, true);
});

test('유효한 인증이 있으면 이사했어요를 고를 수 있고 새 신청(다른 단지)도 된다', () => {
  const actions = availableActions({
    badge: {
      applicationId: 'a1',
      apartmentId: 9,
      apartmentName: '역삼경남',
      approvedAt: '2026-11-01T00:00:00Z',
      validUntil: '2027-11-01T00:00:00Z',
    },
    latest: application({ status: 'APPROVED' }),
  });
  assert.equal(actions.canMoveOut, true);
  assert.equal(actions.canApply, true);
});

test('상태 문구: 보완 요청은 사유와 기한, 반려는 사유, 회수는 리뷰 표시까지 내려감을 알린다', () => {
  const supplement = presentStatus(
    application({
      status: 'SUPPLEMENT_REQUESTED',
      reasonCode: 'UNMASKED_SENSITIVE',
      supplementDueAt: '2026-11-24T00:00:00Z',
    }),
  );
  assert.equal(supplement.tone, 'warning');
  assert.match(supplement.message, /가려야 할 정보/);
  assert.match(supplement.message, /2026\.11\.24까지/);

  const rejected = presentStatus(application({ status: 'REJECTED', reasonCode: 'FAMILY_NAME' }));
  assert.equal(rejected.tone, 'danger');
  assert.match(rejected.message, /가족 명의/);

  const revoked = presentStatus(
    application({ status: 'REVOKED', endReason: 'ADMIN_REVOKED', reasonCode: 'REUSE_SUSPECTED' }),
  );
  assert.match(revoked.message, /리뷰 표시도 내려갔어요/);

  const moved = presentStatus(application({ status: 'REVOKED', endReason: 'MOVED_OUT' }));
  assert.match(moved.message, /이미 쓴 리뷰의 표시는 남아요/);

  assert.equal(presentStatus(application({ status: 'EXPIRED' })).label, '만료');
  assert.equal(presentStatus(application({ status: 'SOMETHING_NEW' })).tone, 'neutral');
});

test('모르는 사유 코드는 일반 문구로', () => {
  const unknown = presentStatus(application({ status: 'REJECTED', reasonCode: 'NEW_CODE' }));
  assert.match(unknown.message, /심사 기준에 맞지 않았어요/);
});

test('본인확인: VERIFIED이고 아직 안 쓴 결과만 다음 단계로 간다', () => {
  const base = {
    requestId: 'r1',
    mode: 'LIVE',
    expiresAt: '2026-11-10T01:10:00Z',
    verifiedAt: null,
    claimed: false,
  };
  assert.deepEqual(identityStepFromStatus({ ...base, status: 'VERIFIED' }), {
    kind: 'verified',
    requestId: 'r1',
    expiresAt: '2026-11-10T01:10:00Z',
  });
  assert.equal(
    identityStepFromStatus({ ...base, status: 'VERIFIED', claimed: true }).kind,
    'failed',
  );
  for (const status of ['PENDING', 'CANCELLED', 'EXPIRED', 'FAILED', 'CLAIMED']) {
    assert.equal(identityStepFromStatus({ ...base, status }).kind, 'failed');
  }
  assert.match(identityStepFromStatus({ ...base, status: 'CANCELLED' }).message, /취소/);
});

test('본인확인 결과는 기한 30초 전까지만 쓴다', () => {
  const now = Date.parse('2026-11-10T01:00:00Z');
  assert.equal(isIdentityUsable('2026-11-10T01:05:00Z', now), true);
  assert.equal(isIdentityUsable('2026-11-10T01:00:20Z', now), false);
  assert.equal(isIdentityUsable('not-a-date', now), false);
  assert.equal(formatRemaining('2026-11-10T01:07:12Z', now), '7분 12초');
  assert.equal(formatRemaining('2026-11-10T00:59:00Z', now), '0초');
});

test('오류 문구: 꺼짐·본인확인 만료는 일반 리뷰를 막지 않는다고 안내한다', () => {
  assert.match(residenceErrorMessage('RESIDENCE_EVIDENCE_UNAVAILABLE'), /일반 리뷰는 그대로/);
  assert.match(residenceErrorMessage('IDENTITY_VERIFICATION_STATE_CONFLICT'), /다시 해 주세요/);
  assert.match(residenceErrorMessage(undefined), /다시 시도/);
});

test('증빙 안내: 두 종류 모두 남길 정보와 가릴 정보가 있다', () => {
  assert.deepEqual(
    EVIDENCE_GUIDES.map((guide) => guide.type),
    ['MAIL', 'BILL_CAPTURE'],
  );
  for (const guide of EVIDENCE_GUIDES) {
    assert.ok(guide.keep.some((item) => item.includes('이름')));
    assert.ok(guide.keep.some((item) => item.includes('주소')));
    assert.ok(guide.hide.length >= 4);
  }
  assert.ok(REVIEW_SCOPE_NOTES.some((note) => note.includes('동호수')));
});

test('가리기: 네모 안만 불투명 검정으로 칠하고 밖은 그대로 둔다', () => {
  const width = 4;
  const height = 3;
  const data = new Uint8Array(width * height * 4).fill(200);
  const filled = fillBoxesBlack({ width, height, data }, [{ x: 1, y: 1, width: 2, height: 1 }]);
  assert.equal(filled, 1);
  const pixel = (x, y) => Array.from(data.slice((y * width + x) * 4, (y * width + x) * 4 + 4));
  assert.deepEqual(pixel(1, 1), [0, 0, 0, 255]);
  assert.deepEqual(pixel(2, 1), [0, 0, 0, 255]);
  assert.deepEqual(pixel(0, 1), [200, 200, 200, 200]);
  assert.deepEqual(pixel(3, 1), [200, 200, 200, 200]);
  assert.deepEqual(pixel(1, 0), [200, 200, 200, 200]);
  assert.deepEqual(pixel(1, 2), [200, 200, 200, 200]);
});

test('가리기: 이미지 밖으로 나간 네모는 잘라서 칠하고, 겹치지 않으면 건너뛴다', () => {
  const data = new Uint8Array(2 * 2 * 4).fill(9);
  const filled = fillBoxesBlack({ width: 2, height: 2, data }, [
    { x: -5, y: -5, width: 6, height: 6 },
    { x: 10, y: 10, width: 3, height: 3 },
  ]);
  assert.equal(filled, 1);
  assert.deepEqual(Array.from(data.slice(0, 4)), [0, 0, 0, 255]);
  assert.deepEqual(Array.from(data.slice(12, 16)), [9, 9, 9, 9]);
  assert.equal(clampBox({ x: 10, y: 10, width: 3, height: 3 }, 2, 2), null);
});

test('가리기: 버퍼 크기가 맞지 않으면 칠하지 않고 실패한다', () => {
  assert.throws(() =>
    fillBoxesBlack({ width: 2, height: 2, data: new Uint8Array(4) }, [
      { x: 0, y: 0, width: 1, height: 1 },
    ]),
  );
});

test('긴 변 2000px로 줄이고, 작거나 크기를 모르면 그대로', () => {
  assert.deepEqual(scaledSize(4000, 3000), { width: 2000, height: 1500 });
  assert.deepEqual(scaledSize(1080, 2400), { width: 900, height: 2000 });
  assert.deepEqual(scaledSize(800, 600), { width: 800, height: 600 });
  assert.equal(scaledSize(undefined, 600), null);
});

test('네모 좌표를 다른 크기로 옮길 때 영역이 줄어들지 않는다', () => {
  const box = rescaleBox(
    { x: 10, y: 10, width: 5, height: 5 },
    { width: 100, height: 100 },
    { width: 33, height: 33 },
  );
  assert.ok(box.x <= 3.3 && box.x + box.width >= 4.95);
  assert.ok(box.y <= 3.3 && box.y + box.height >= 4.95);
});
