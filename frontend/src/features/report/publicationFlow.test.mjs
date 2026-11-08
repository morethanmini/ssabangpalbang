import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  blockerMessage,
  canApprovePhoto,
  photoStatusLabel,
  publicationFlowErrorMessage,
  publicationStatusLine,
} from './publicationFlow.ts';

const basePreview = {
  reportId: 12,
  publicationId: null,
  publishable: false,
  blockers: ['CONSENT_MISSING'],
  consent: { requiredCount: 3, consentedCount: 2, requiredOfMe: true, consentedByMe: false },
  textRiskCount: 0,
  includedPhotoCount: 1,
  excludedPhotos: [],
  myPhotos: [],
};

const photo = (overrides) => ({
  fieldRecordId: 301,
  category: 'NOISE',
  derivativeId: 88,
  derivativeStatus: 'READY',
  approved: false,
  previewUrl: 'https://example.invalid/p.jpg',
  previewExpiresAt: null,
  ...overrides,
});

test('동의 부족은 필요 인원과 동의 인원을 함께 안내한다', () => {
  assert.equal(
    blockerMessage('CONSENT_MISSING', basePreview),
    '기록을 남긴 참여자 3명 중 2명이 동의했어요. 모두 동의해야 공개할 수 있어요.',
  );
  assert.equal(
    blockerMessage('TEXT_RISK', { ...basePreview, textRiskCount: 2 }),
    '개인정보로 보이는 문구 2곳이 있어 공개할 수 없어요.',
  );
  assert.equal(blockerMessage('SOMETHING_NEW', basePreview), '지금은 공개할 수 없어요.');
});

test('공개 상태 한 줄은 공개 중 > 준비됨 > 불가 순으로 정한다', () => {
  assert.equal(publicationStatusLine({ ...basePreview, publicationId: 4 }), '다른 회원에게 공개 중이에요.');
  assert.equal(
    publicationStatusLine({ ...basePreview, publishable: true, blockers: [] }),
    '공개할 준비가 됐어요. 스터디장이 공개할 수 있어요.',
  );
  assert.equal(publicationStatusLine(basePreview), '아직 공개할 수 없어요.');
});

test('최신 사본이 READY 이고 사본 id 가 있을 때만 승인할 수 있다', () => {
  assert.equal(canApprovePhoto(photo({})), true);
  assert.equal(canApprovePhoto(photo({ derivativeStatus: 'PENDING', previewUrl: null })), false);
  assert.equal(canApprovePhoto(photo({ derivativeStatus: 'REVIEW_REQUIRED' })), false);
  assert.equal(canApprovePhoto(photo({ derivativeId: null, derivativeStatus: null })), false);
});

test('사진 상태 안내', () => {
  assert.equal(photoStatusLabel(photo({ approved: true })), '공개 승인함');
  assert.equal(photoStatusLabel(photo({})), '승인 전');
  assert.equal(photoStatusLabel(photo({ derivativeStatus: 'REVIEW_REQUIRED' })), '가린 결과 확인 필요');
  assert.equal(photoStatusLabel(photo({ derivativeStatus: 'FAILED' })), '가리기 실패');
  assert.equal(photoStatusLabel(photo({ derivativeStatus: null })), '얼굴·번호판 가리는 중');
});

test('서버 오류 코드를 앱 문구로 바꾼다', () => {
  assert.equal(
    publicationFlowErrorMessage('REPORT_PUBLICATION_FORBIDDEN'),
    '이 작업을 할 수 있는 권한이 없어요.',
  );
  assert.equal(
    publicationFlowErrorMessage('REPORT_PUBLICATION_UNAVAILABLE'),
    '지금은 공개할 수 없는 리포트예요. 화면을 새로 고쳐 주세요.',
  );
  assert.equal(publicationFlowErrorMessage(undefined), '처리하지 못했어요. 잠시 후 다시 시도해 주세요.');
});
