import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { test } from 'node:test';
import { readFile } from 'node:fs/promises';
import ts from 'typescript';
const source = await readFile(new URL('./telemetry.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.ESNext },
});
const { createTelemetrySession, adTarget, visiblePercent } = await import(
  `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`
);
const approved = {
  available: true,
  consented: true,
  hasStoredConsent: true,
  version: 'fixture-v1',
  notice: 'synthetic approved notice',
  retentionDays: 7,
  advertisingEnabled: true,
};
function fixture(state = approved) {
  const calls = [];
  let current = true;
  let response = state;
  const runtime = createTelemetrySession({
    request: async (path, init) => {
      calls.push({ path, ...init });
      return new Response(JSON.stringify({ success: true, data: response }), { status: 200 });
    },
    id: () => '00000000-0000-4000-8000-000000000001',
    isCurrent: () => current,
    now: () => 1234,
  });
  return {
    runtime,
    calls,
    changeSession: () => {
      current = false;
    },
    response: (v) => {
      response = v;
    },
  };
}
test('does not transmit without current consent or foreground', async () => {
  const f = fixture({ ...approved, consented: false });
  await f.runtime.refresh();
  await f.runtime.general('APP_RETURN');
  assert.equal(f.calls.length, 1);
  f.response(approved);
  await f.runtime.refresh();
  f.runtime.setForeground(false);
  await f.runtime.general('REPORT_VIEW');
  assert.equal(f.calls.length, 2);
});
test('records allowlisted event only and drops stale sessions', async () => {
  const f = fixture();
  await f.runtime.refresh();
  await f.runtime.general('REPORT_VIEW');
  assert.deepEqual(JSON.parse(f.calls[1].body), {
    eventId: '00000000-0000-4000-8000-000000000001',
    type: 'REPORT_VIEW',
    resourceKind: 'GENERAL',
    placement: 'REPORT',
  });
  f.changeSession();
  await f.runtime.general('APP_RETURN');
  assert.equal(f.calls.length, 2);
});
test('late refresh never grants a replaced session', async () => {
  let resolve;
  let current = true;
  const runtime = createTelemetrySession({
    request: () =>
      new Promise((r) => {
        resolve = r;
      }),
    id: () => '',
    isCurrent: () => current,
    now: () => 0,
  });
  const refresh = runtime.refresh();
  current = false;
  resolve(new Response(JSON.stringify({ success: true, data: approved })));
  await refresh;
  assert.equal(runtime.getSnapshot().consented, false);
});
test('stops immediately on revocation even when server fails', async () => {
  let deleting;
  let writes = 0;
  const runtime = createTelemetrySession({
    request: async (path, init) => {
      if (init.method === 'DELETE') {
        await new Promise((r) => {
          deleting = r;
        });
        return new Response('{}', { status: 500 });
      }
      if (init.method === 'POST') writes++;
      return new Response(JSON.stringify({ success: true, data: approved }));
    },
    id: () => '',
    isCurrent: () => true,
    now: () => 0,
  });
  await runtime.refresh();
  const revoke = runtime.setConsent(false);
  await runtime.general('APP_RETURN');
  assert.equal(writes, 0);
  deleting();
  await assert.rejects(revoke);
  await runtime.general('APP_RETURN');
  assert.equal(writes, 0);
});
test('retries transient event failure with the same UUID and body', async () => {
  const calls = [];
  const runtime = createTelemetrySession({
    request: async (path, init) => {
      if (init.method === 'GET')
        return new Response(JSON.stringify({ success: true, data: approved }));
      calls.push(init.body);
      return new Response('{"success":true}', { status: calls.length === 1 ? 500 : 200 });
    },
    id: () => '00000000-0000-4000-8000-000000000002',
    isCurrent: () => true,
    now: () => 1234,
  });
  await runtime.refresh();
  await runtime.general('APP_RETURN');
  assert.equal(calls.length, 2);
  assert.equal(calls[0], calls[1]);
});
test('requires live source and uses only typed numeric target IDs', () => {
  assert.equal(adTarget({ id: 'presale-41', category: 'PRESALE' }), null);
  assert.deepEqual(adTarget({ id: 'presale-41', category: 'PRESALE', measurementSource: 'LIVE' }), {
    kind: 'PRESALE',
    resourceId: 41,
  });
  assert.equal(adTarget({ id: 'presale-0', category: 'PRESALE', measurementSource: 'LIVE' }), null);
  assert.equal(visiblePercent({ x: 0, y: 90, width: 100, height: 20 }, 100, 100), 50);
  assert.equal(visiblePercent({ x: 0, y: 110, width: 100, height: 20 }, 100, 100), 0);
});
test('publishes inactive collection state across background and revalidation', async () => {
  const f = fixture();
  await f.runtime.refresh();
  assert.equal(f.runtime.getSnapshot().collecting, true);
  f.runtime.setForeground(false);
  assert.equal(f.runtime.getSnapshot().collecting, false);
  f.runtime.setForeground(true);
  assert.equal(f.runtime.getSnapshot().collecting, false);
  await f.runtime.refresh();
  assert.equal(f.runtime.getSnapshot().collecting, true);
});
test('ad event cannot forward extra advertiser fields or free text',async()=>{
 const f=fixture();await f.runtime.refresh();
 await f.runtime.ad({kind:'PRESALE',resourceId:41,title:'private note',businessId:999},'AD_CLICK','MAP');
 const sent=JSON.parse(f.calls[1].body);
 assert.deepEqual(Object.keys(sent).sort(),['eventId','kind','occurredAt','placement','resourceId','type','visibleMillis','visiblePercent'].sort());
 assert.equal(sent.kind,'PRESALE');assert.equal(sent.resourceId,41);
});
