import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { saveRulesAgreement } from './agreement.ts';

const read = (path) => readFileSync(new URL(path, import.meta.url), 'utf8');

test('앱 이용 규칙과 서버 공개 페이지 본문·버전이 같다', () => {
  const app = read('./content.ts');
  const version = app.match(/COMMUNITY_RULES_VERSION = (\d+)/)?.[1];
  const body = app.match(/COMMUNITY_RULES_BODY = `([\s\S]*?)`;/)?.[1];
  assert.ok(version && body, 'content.ts에서 버전·본문을 찾지 못했어요');

  const consent = read(
    '../../../../backend/src/main/java/com/ssafy/ssabangpalbang/moderation/service/UgcRulesAgreementService.java',
  );
  assert.match(consent, new RegExp(`CURRENT_VERSION = ${version};`), '서버 동의 버전이 앱과 달라요');

  const web = read(`../../../../backend/src/main/resources/community-rules/${version}.txt`);
  assert.equal(web.trim(), body.replace('${SUPPORT_EMAIL}', '{{SUPPORT_EMAIL}}').trim());
});

const envelope = (data, status = 200, code = 'OK') => Response.json({ success: status === 200, data, code }, { status });

test('현재 버전을 조회한 뒤 숫자 버전으로 POST하여 동의한다', async () => {
  const calls = [];
  await saveRulesAgreement(async (path, init) => {
    calls.push({ path, init });
    return envelope({ currentVersion: 1, agreed: Boolean(init) });
  }, 1);
  assert.equal(calls.length, 2);
  assert.equal(calls[0].path, '/api/v1/members/me/ugc-rules-agreement');
  assert.equal(calls[0].init, undefined);
  assert.equal(calls[1].init.method, 'POST');
  assert.deepEqual(JSON.parse(calls[1].init.body), { version: 1 });
});

test('서버가 앱보다 새 버전이면 동의 POST를 보내지 않는다', async () => {
  let calls = 0;
  await assert.rejects(saveRulesAgreement(async () => {
    calls++;
    return envelope({ currentVersion: 2, agreed: false });
  }, 1), /업데이트/);
  assert.equal(calls, 1);
});

test('다른 요청에서 이미 동의했다면 중복 저장 없이 계속한다', async () => {
  let calls = 0;
  await saveRulesAgreement(async () => {
    calls++;
    return envelope({ currentVersion: 1, agreed: true });
  }, 1);
  assert.equal(calls, 1);
});

test('조회 직후 규칙이 바뀌어 POST가 거절되면 동의 완료로 처리하지 않는다', async () => {
  await assert.rejects(saveRulesAgreement(async (_path, init) => init
    ? envelope({ currentVersion: 2 }, 409, 'UGC_RULES_VERSION_MISMATCH')
    : envelope({ currentVersion: 1, agreed: false }), 1), /업데이트/);
});

test('동의 저장 실패나 agreed=false는 원래 작성 요청 재전송을 허용하지 않는다', async () => {
  for (const response of [envelope(null, 500), envelope({ currentVersion: 1, agreed: false })]) {
    await assert.rejects(saveRulesAgreement(async (_path, init) => init
      ? response
      : envelope({ currentVersion: 1, agreed: false }), 1), /동의를 저장하지 못했어요/);
  }
});
