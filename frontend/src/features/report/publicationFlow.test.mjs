import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  blockerMessage,
  excludedPhotoTotal,
  photoPreviewKey,
  photoPreapprovalNeedsRefresh,
  photoStatusLabel,
  photoPublicationSummary,
  publicationFlowErrorMessage,
  publicationStatusLine,
  publishPhotoWarning,
  shouldAskPhotoPreapproval,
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
  assert.equal(
    publicationStatusLine({ ...basePreview, publicationId: 4 }),
    '다른 회원에게 공개 중이에요.',
  );
  assert.equal(
    publicationStatusLine({ ...basePreview, publishable: true, blockers: [] }),
    '공개할 준비가 됐어요. 스터디장이 공개할 수 있어요.',
  );
  assert.equal(publicationStatusLine(basePreview), '아직 공개할 수 없어요.');
});

test('서명 URL 갱신은 확인한 사본을 유지하고 사본 재처리는 다시 확인하게 한다', () => {
  assert.equal(
    photoPreviewKey(photo({ previewUrl: 'https://media.test/copy.jpg?sig=old' })),
    photoPreviewKey(photo({ previewUrl: 'https://media.test/copy.jpg?sig=new' })),
  );
  assert.notEqual(photoPreviewKey(photo({})), photoPreviewKey(photo({ derivativeId: 99 })));
});

test('가리는 중이거나 주소 발급 실패인 사진은 상태를 갱신한다', () => {
  assert.equal(photoPreapprovalNeedsRefresh([photo({ derivativeStatus: 'PENDING' })]), true);
  assert.equal(photoPreapprovalNeedsRefresh([photo({ derivativeStatus: null })]), true);
  assert.equal(photoPreapprovalNeedsRefresh([photo({ previewUrl: null })]), true);
  assert.equal(photoPreapprovalNeedsRefresh([photo({})]), false);
  assert.equal(photoPreapprovalNeedsRefresh([photo({ derivativeStatus: 'FAILED' })]), false);
  assert.equal(photoPreapprovalNeedsRefresh([]), false);
});

test('사진 상태 안내', () => {
  assert.equal(photoStatusLabel(photo({ approved: true })), '공개 예정');
  assert.equal(photoStatusLabel(photo({})), '가리기 완료');
  assert.equal(
    photoStatusLabel(photo({ derivativeStatus: 'REVIEW_REQUIRED' })),
    '가린 결과 확인 필요',
  );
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
  assert.equal(
    publicationFlowErrorMessage(undefined),
    '처리하지 못했어요. 잠시 후 다시 시도해 주세요.',
  );
});

test('리포트 생성 전 사진 공개는 내가 찍은 사진이 있을 때만 묻는다', () => {
  assert.equal(shouldAskPhotoPreapproval(null), false);
  assert.equal(shouldAskPhotoPreapproval({ sessionId: 7, photos: [] }), false);
  assert.equal(shouldAskPhotoPreapproval({ sessionId: 7, photos: [photo({})] }), true);
});

test('사진 공개 요약은 켜져 있으면 함께 공개될 사진 수를, 꺼져 있으면 사진이 안 보인다고 알린다', () => {
  const photos = [
    photo({}),
    photo({ fieldRecordId: 302 }),
    photo({ fieldRecordId: 303, derivativeStatus: 'PENDING', previewUrl: null }),
  ];
  assert.match(photoPublicationSummary(false, photos), /사진은 보이지 않아요/);
  assert.equal(
    photoPublicationSummary(true, photos),
    '지금 공개하면 가리기가 끝난 사진 2장이 함께 공개돼요. 가리는 중인 사진 1장은 끝나면 들어가요.',
  );
  assert.equal(
    photoPublicationSummary(true, photos.slice(0, 2)),
    '지금 공개하면 가리기가 끝난 사진 2장이 함께 공개돼요.',
  );
});

test('임장이 끝난 뒤 미리 정하기를 하면 리포트 공개 화면으로 안내한다', () => {
  for (const code of [
    'FIELD_VISIT_REPORT_LOCKED',
    'FIELD_VISIT_ALREADY_ENDED',
    'FIELD_PARTICIPANT_ALREADY_ENDED',
  ]) {
    assert.equal(
      publicationFlowErrorMessage(code),
      '임장이 이미 끝났어요. 리포트가 만들어진 뒤 공개 화면에서 사진 공개를 정해 주세요.',
    );
  }
});

test('자동 갱신은 10초 간격이며 12회 또는 오류 뒤 중단한다', async () => {
  const { photoRefreshInterval } = await import('./publicationFlow.ts');
  const pending = [photo({ derivativeStatus: 'PENDING' })];
  assert.equal(photoRefreshInterval(pending, 1), 10000);
  assert.equal(photoRefreshInterval(pending, 11), 10000);
  assert.equal(photoRefreshInterval(pending, 12), false);
  assert.equal(photoRefreshInterval(pending, 1, true), false);
  assert.equal(photoRefreshInterval([], 1), false);
});

test('공개 전에 빠질 사진이 있으면 스터디장에게 개수를 알린다', () => {
  assert.equal(publishPhotoWarning(basePreview), null);
  const preview = {
    ...basePreview,
    excludedPhotos: [
      { reason: 'NOT_APPROVED', count: 2 },
      { reason: 'MASKING_PENDING', count: 1 },
    ],
  };
  assert.equal(excludedPhotoTotal(preview), 3);
  assert.match(publishPhotoWarning(preview), /사진 3장은/);
});

test('사진 공개 승인 화면 개인정보 안내는 지라 FE-048 문구 그대로이고 두 화면이 같이 쓴다', async () => {
  const { PHOTO_PRIVACY_NOTICE } = await import('./publicationFlow.ts');
  assert.equal(
    PHOTO_PRIVACY_NOTICE,
    '동·호수 표지, 택배 송장, 전화번호처럼 개인정보가 보이는 사진은 공개하지 마세요. 얼굴·번호판 외의 글자는 자동으로 가려지지 않아요.',
  );
  const { readFileSync } = await import('node:fs');
  const read = (path) => readFileSync(new URL(path, import.meta.url), 'utf8');
  assert.match(read('../../../app/(app)/report/[reportId]/publication.tsx'), /<PhotoPrivacyNotice/);
  assert.match(read('../checklist/PhotoPublicationPreapprovalModal.tsx'), /<PhotoPrivacyNotice/);
});
