import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const { createPartnerInquirySession } = await loadModule('presaleInquiry');
const { partnerInquiryTarget } = await loadModule('partnerInquiry');
const ID = '00000000-0000-4000-8000-000000000001';
const terms = () => ({ kind: 'MOVING', resourceId: 41, version: 'v1', notice: '합성 동의 안내',
  recipientBusinessId: 7, recipientName: '가상 이사 업체', purpose: '상담 연결',
  fields: ['표시 이름', '연락처', '희망 자치구'], allowedDistrictCodes: ['11680'],
  unprocessedMaxDays: 30, evidenceRetentionDays: 30 });
const receipt = () => ({ id: ID, kind: 'MOVING', resourceId: 41, businessId: 7,
  lifecycle: 'ACTIVE', deliveryStatus: 'NOT_DELIVERED', receivedAt: '2026-11-06T00:00:00Z' });
const response = (data) => new Response(JSON.stringify({ success: true, code: 'INQUIRY_SUCCESS', data }));
function setup(handler) {
  const calls = []; let live = true;
  const session = createPartnerInquirySession({ profileId: 41, kind: 'MOVING', initialDistrict: '11680',
    sessionVersion: 9, id: () => ID, now: () => Date.parse('2026-11-06T00:00:00Z'), isCurrent: () => live,
    transport: async (path, init, auth) => { calls.push({path, init, auth}); return handler ? handler(path, init, calls) : response(init.method === 'GET' ? terms() : receipt()); } });
  return { session, calls, leave: () => {live = false;} };
}
const fill = (s, extra={}) => s.update({ displayName: '가상 고객', phone: '010-1234-5678', agreed: true, contactConfirmed: true, ...extra });
test('partner terms bind server recipient, region and optional details; no address is added', async () => {
  const {session:s,calls} = setup(); await s.load();
  assert.equal(calls[0].path, '/api/v1/advertising/inquiries/partner/41/terms');
  assert.equal(s.getSnapshot().desiredDistrict, '11680');
  fill(s, {desiredDate:'2026-11-07',housingAreaSqm:'84.50',requestNote:'엘리베이터\n이용 문의'});
  await s.submit(); const p = JSON.parse(calls.at(-1).init.body);
  assert.deepEqual(p, {requestId:ID,kind:'MOVING',resourceId:41,recipientBusinessId:7,consentVersion:'v1',agreed:true,contactConfirmed:true,displayName:'가상 고객',phone:'01012345678',desiredDistrict:'11680',desiredDate:'2026-11-07',housingAreaSqm:84.5,requestNote:'엘리베이터\n이용 문의'});
  assert.equal(s.getSnapshot().phase,'RECEIVED'); assert.equal(s.getSnapshot().requestNote,'');
  assert.equal(calls.at(-1).init.credentials,'omit'); assert.deepEqual(calls.at(-1).auth,{expectedSessionVersion:9});
});
for (const [field,value] of [['desiredDistrict','11710'],['desiredDate','2026-11-05'],['desiredDate','2026-02-30'],['housingAreaSqm','0'],['housingAreaSqm','1000.01'],['housingAreaSqm','84.123'],['requestNote','x'.repeat(501)],['requestNote','a\u0000b']]) {
  test(`invalid ${field} is inline and never submitted: ${value.slice(0,20)}`, async () => {
    const {session:s,calls} = setup(); await s.load(); fill(s,{[field]:value}); await s.submit();
    assert.equal(s.getSnapshot().phase,'EDITING'); assert.ok(s.getSnapshot().fieldErrors[field]);
    assert.equal(calls.length,1);
  });
}
test('no consent blocks request; optional fields may stay empty', async () => {
  const {session:s,calls} = setup(); await s.load(); fill(s,{agreed:false}); await s.submit(); assert.equal(calls.length,1);
  s.update({agreed:true}); await s.submit(); const p=JSON.parse(calls.at(-1).init.body);
  assert.equal(p.desiredDistrict,'11680'); assert.equal(p.desiredDate,null); assert.equal(p.housingAreaSqm,null); assert.equal(p.requestNote,null);
});
test('changed region/recipient requires consent again and wipes old recipient details', async () => {
  let reads=0; const {session:s,calls}=setup((_p,i)=>response(i.method==='GET' ? {...terms(),...(++reads>1?{recipientBusinessId:8,allowedDistrictCodes:['11710']}: {})} : receipt()));
  await s.load(); fill(s,{requestNote:'합성 메모',housingAreaSqm:'84'}); await s.submit();
  assert.equal(s.getSnapshot().phase,'EDITING'); assert.equal(s.getSnapshot().agreed,false);
  assert.equal(s.getSnapshot().requestNote,''); assert.equal(s.getSnapshot().displayName,''); assert.equal(s.getSnapshot().desiredDistrict,''); assert.equal(calls.length,2);
});
test('ambiguous submit is frozen; explicit retry uses identical UUID and body', async () => {
  let posts=0; const {session:s,calls}=setup((_p,i)=>{if(i.method==='GET')return response(terms()); if(++posts===1)throw Error('network'); return response(receipt());});
  await s.load(); fill(s,{requestNote:'합성 메모'}); await s.submit(); assert.equal(s.getSnapshot().phase,'UNCERTAIN');
  s.update({requestNote:'바꾸기'}); await s.submit(); assert.equal(posts,1); await s.retry();
  const sent=calls.filter(c=>c.init.method==='POST'); assert.equal(sent[0].init.body,sent[1].init.body); assert.equal(s.getSnapshot().phase,'RECEIVED');
});
test('stale session and dispose erase PII and ignore delayed response', async () => {
  let done; const {session:s,leave}=setup(()=>new Promise(r=>{done=r;})); const waiting=s.load();
  await new Promise(r=>setTimeout(r,0)); leave(); done(response(terms())); await waiting;
  assert.equal(s.getSnapshot().phase,'CLOSED'); assert.equal(s.getSnapshot().phone,'');
});
test('terms for a different partner kind or unrecognized district fail closed', async () => {
  for(const change of [{kind:'INTERIOR'},{allowedDistrictCodes:['99999']}]) {const {session:s}=setup(()=>response({...terms(),...change})); await s.load(); assert.notEqual(s.getSnapshot().phase,'EDITING');}
});
test('navigation accepts only identified partner detail cards, not map/listing or unknown service', () => {
  const ad={category:'SERVICE',serviceType:'MOVING_PARTNER',partnerProfileId:41};
  assert.deepEqual(partnerInquiryTarget(ad,{placement:'detail',districtCode:'11680'}),{profileId:41,kind:'MOVING',initialDistrict:'11680'});
  for(const a of [{...ad,partnerProfileId:undefined},{...ad,category:'LISTING'},{...ad,serviceType:'OTHER'}]) assert.equal(partnerInquiryTarget(a,{placement:'detail',districtCode:'11680'}),null);
  assert.equal(partnerInquiryTarget(ad,{placement:'map'}),null);
});
