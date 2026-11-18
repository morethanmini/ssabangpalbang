import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  APPEAL_GUIDE,
  formatKst,
  isRestrictedNow,
  remainingText,
  restrictionBannerText,
  restrictionNoticeMessage,
  sanctionPeriodText,
  sanctionReasonLabel,
  sanctionStatus,
  sanctionStatusLabel,
  sanctionTypeLabel,
} from './sanction.ts';

const NOW = Date.parse('2026-11-10T06:00:00Z'); // 한국 시간 11월 10일(화) 오후 3:00

const restriction = (extra = {}) => ({
  sanctionId: 1,
  type: 'COMMUNICATION_RESTRICTION',
  reasonCode: 'ABUSE',
  publicReason: '댓글에서 다른 회원을 반복해서 비방했어요.',
  startsAt: '2026-11-09T06:00:00Z',
  endsAt: '2026-11-16T06:00:00Z',
  active: true,
  releasedAt: null,
  ...extra,
});

test('한국 시간으로 표시하고 기기 시간대와 상관없다', () => {
  assert.equal(formatKst('2026-11-16T06:05:00Z'), '11월 16일(월) 오후 3:05');
  assert.equal(formatKst('2026-11-15T15:00:00Z'), '11월 16일(월) 오전 12:00');
  assert.equal(formatKst(null), null);
  assert.equal(formatKst('nope'), null);
});

test('종료 시각이 지나면 그 순간부터 제한이 아니다', () => {
  assert.equal(isRestrictedNow({ restrictedUntil: '2026-11-10T06:00:01Z' }, NOW), true);
  assert.equal(isRestrictedNow({ restrictedUntil: '2026-11-10T06:00:00Z' }, NOW), false);
  assert.equal(isRestrictedNow({ restrictedUntil: null }, NOW), false);
  assert.equal(isRestrictedNow(null, NOW), false);
});

test('남은 시간은 일·시간·분으로 줄여 쓴다', () => {
  assert.equal(remainingText('2026-11-16T09:00:00Z', NOW), '6일 3시간');
  assert.equal(remainingText('2026-11-12T06:00:00Z', NOW), '2일');
  assert.equal(remainingText('2026-11-10T09:20:00Z', NOW), '3시간 20분');
  assert.equal(remainingText('2026-11-10T06:20:00Z', NOW), '20분');
  assert.equal(remainingText('2026-11-10T06:00:30Z', NOW), '1분 미만');
  assert.equal(remainingText('2026-11-10T05:00:00Z', NOW), null);
});

test('배너는 제한 중에만 나오고 만료되면 사라진다', () => {
  assert.equal(
    restrictionBannerText({ restrictedUntil: '2026-11-16T06:00:00Z' }, NOW),
    '소통 제한 중이에요 · 6일 남았어요',
  );
  assert.equal(restrictionBannerText({ restrictedUntil: '2026-11-10T05:59:59Z' }, NOW), null);
  assert.equal(restrictionBannerText({ restrictedUntil: null }, NOW), null);
});

test('막힌 기능 안내는 종료 시각과 허용되는 일을 함께 알린다', () => {
  const message = restrictionNoticeMessage('2026-11-16T06:00:00Z');
  assert.match(message, /11월 16일\(월\) 오후 3:00까지 글·댓글·채팅·쪽지·리뷰를 쓸 수 없어요/);
  assert.match(message, /문의하기/);
  assert.match(restrictionNoticeMessage(null), /^소통 제한 기간에는/);
});

test('사유·종류 문구는 모르는 값이면 일반 문구로 바꾼다', () => {
  assert.equal(sanctionReasonLabel('PRIVACY'), '다른 사람의 개인정보 노출');
  assert.equal(sanctionReasonLabel('NEW_CODE'), '운영 정책 위반');
  assert.equal(sanctionTypeLabel('WARNING'), '경고');
  assert.equal(sanctionTypeLabel('COMMUNICATION_RESTRICTION'), '7일 소통 제한');
});

test('제재 상태는 해제·경고·제한 중·예정·끝남으로 나눈다', () => {
  assert.equal(sanctionStatus(restriction(), NOW), 'ACTIVE');
  assert.equal(sanctionStatus(restriction({ active: false, releasedAt: '2026-11-10T01:00:00Z' }), NOW), 'RELEASED');
  assert.equal(
    sanctionStatus(restriction({ active: false, startsAt: '2026-11-16T06:00:00Z', endsAt: '2026-11-23T06:00:00Z' }), NOW),
    'SCHEDULED',
  );
  assert.equal(sanctionStatus(restriction({ active: false, startsAt: '2026-10-01T00:00:00Z', endsAt: '2026-10-08T00:00:00Z' }), NOW), 'ENDED');
  assert.equal(sanctionStatus(restriction({ type: 'WARNING', active: false, endsAt: null }), NOW), 'WARNING');
  assert.equal(sanctionStatusLabel('SCHEDULED'), '이어서 시작 예정');
});

test('기간 문구는 경고면 받은 날, 해제됐으면 해제 시각을 덧붙인다', () => {
  assert.equal(sanctionPeriodText(restriction()), '11월 9일(월) 오후 3:00 ~ 11월 16일(월) 오후 3:00');
  assert.equal(
    sanctionPeriodText(restriction({ releasedAt: '2026-11-10T01:00:00Z' })),
    '11월 9일(월) 오후 3:00 ~ 11월 16일(월) 오후 3:00 (11월 10일(화) 오전 10:00 해제)',
  );
  assert.equal(sanctionPeriodText(restriction({ type: 'WARNING', endsAt: null })), '11월 9일(월) 오후 3:00 받음');
});

test('이의제기 안내는 14일·문의하기·다른 관리자 재검토를 담는다(PM-010 #9)', () => {
  assert.match(APPEAL_GUIDE, /14일 안에 한 번/);
  assert.match(APPEAL_GUIDE, /문의하기/);
  assert.match(APPEAL_GUIDE, /다른 관리자/);
});
