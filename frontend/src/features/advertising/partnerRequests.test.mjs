import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const {createPartnerRequestsSession,partnerRequestStatus}=await loadModule('partnerRequests');
const ID='00000000-0000-4000-8000-000000000001';
const item=(n=1)=>({id:`${String(n).padStart(8,'0')}-0000-4000-8000-000000000001`,businessId:7,kind:'MOVING',resourceId:41,lifecycle:'ACTIVE',deliveryStatus:'NOT_DELIVERED',acceptanceStatus:'PENDING',receivedAt:'2026-11-06T00:00:00Z',version:0,recipientName:'가상 이사 업체',deletionFollowUp:'NONE'});
const response=(data,status=200)=>new Response(JSON.stringify({success:status===200,code:status===200?'INQUIRY_SUCCESS':'INQUIRY_CONFLICT',data}),{status});
function setup(handler){const calls=[];let live=true;const s=createPartnerRequestsSession({sessionVersion:9,id:()=>ID,isCurrent:()=>live,transport:async(path,init,auth)=>{calls.push({path,init,auth});return handler(path,init,calls);}});return{s,calls,leave:()=>{live=false;}};}
test('own partner list is filtered, deduped, paginated and never retains contact fields',async()=>{
  const {s,calls}=setup((p)=>response(p.includes('page=1')?[item(20),item(21)]:Array.from({length:20},(_,i)=>({...item(i+1),phone:'01012345678',requestNote:'secret'}))));
  await s.load();assert.equal(s.getSnapshot().items.length,20);assert.equal(s.getSnapshot().hasMore,true);
  assert.ok(calls[0].path.includes('partnerOnly=true'));assert.equal('phone' in s.getSnapshot().items[0],false);
  await s.more();assert.equal(s.getSnapshot().items.length,21);assert.equal(s.getSnapshot().hasMore,false);
  assert.equal(calls[0].init.credentials,'omit');assert.deepEqual(calls[0].auth,{expectedSessionVersion:9});
});
test('withdrawal needs explicit confirmation and binds current version/recipient; delivered means follow-up, not recalled',async()=>{
  const {s,calls}=setup((_p,i)=>response(i.method==='GET'?[{...item(),deliveryStatus:'DELIVERED',version:3}]:{...item(),lifecycle:'WITHDRAWN',version:4,deliveryStatus:'DELIVERED',deletionFollowUp:'REQUIRED'}));
  await s.load();await s.withdraw(item().id,false);assert.equal(calls.length,1);
  await s.withdraw(item().id,true);assert.deepEqual(JSON.parse(calls.at(-1).init.body),{requestId:ID,version:3,action:'WITHDRAW',recipientBusinessId:7,confirmed:true});
  assert.equal(s.getSnapshot().items[0].lifecycle,'WITHDRAWN');assert.equal(s.getSnapshot().items[0].deletionFollowUp,'REQUIRED');
});
test('lost withdrawal result locks other writes; explicit retry preserves payload',async()=>{
  let posts=0;const {s,calls}=setup((_p,i)=>{if(i.method==='GET')return response([item(),item(2)]);if(++posts===1)throw Error('lost');return response({...item(),lifecycle:'WITHDRAWN',version:1});});
  await s.load();await s.withdraw(item().id,true);assert.equal(s.getSnapshot().phase,'UNCERTAIN');
  await s.withdraw(item(2).id,true);await s.load();assert.equal(calls.length,2);await s.retry();
  const sent=calls.filter(c=>c.init.method==='POST');assert.equal(sent[0].init.body,sent[1].init.body);assert.equal(s.getSnapshot().phase,'READY');
});
test('two immediate withdrawal taps cannot replace the first target',async()=>{
  const {s,calls}=setup((_p,i)=>response(i.method==='GET'?[item(),item(2)]:{...item(),lifecycle:'WITHDRAWN',version:1}));
  await s.load();await Promise.all([s.withdraw(item().id,true),s.withdraw(item(2).id,true)]);
  const sent=calls.filter(c=>c.init.method==='POST');assert.equal(sent.length,1);assert.ok(sent[0].path.includes(item().id));
});
test('version rejection requires refresh; malformed foreign-kind list is not accepted',async()=>{
  const {s}=setup((_p,i)=>i.method==='POST'?response(null,409):response([item()]));await s.load();await s.withdraw(item().id,true);assert.equal(s.getSnapshot().phase,'ERROR');assert.match(s.getSnapshot().message,/새로/);
  const bad=setup(()=>response([{...item(),kind:'PRESALE'}]));await bad.s.load();assert.equal(bad.s.getSnapshot().phase,'ERROR');assert.equal(bad.s.getSnapshot().items.length,0);
});
test('account exit clears rows and ignores late own-history response',async()=>{
  let done;const {s,leave}=setup(()=>new Promise(r=>{done=r;}));const pending=s.load();await new Promise(r=>setTimeout(r,0));leave();done(response([item()]));await pending;assert.equal(s.getSnapshot().phase,'CLOSED');assert.deepEqual(s.getSnapshot().items,[]);
});
test('existing recipient acceptance/refusal is preserved and distinct; ended lifecycle takes precedence',async()=>{
  const expected={PENDING:'업체 전달',ACCEPTED:'업체 수락',REJECTED:'업체 상담 불가'};
  for(const [acceptanceStatus,label] of Object.entries(expected)){
    const {s}=setup(()=>response([{...item(),deliveryStatus:'DELIVERED',acceptanceStatus}]));await s.load();
    const row=s.getSnapshot().items[0];assert.equal(row.acceptanceStatus,acceptanceStatus);assert.equal(partnerRequestStatus(row),label);
    assert.equal(partnerRequestStatus({...row,lifecycle:'WITHDRAWN'}),'동의 철회');assert.equal(partnerRequestStatus({...row,lifecycle:'COMPLETED'}),'상담 종료');
  }
  const invalid=setup(()=>response([{...item(),acceptanceStatus:'UNKNOWN'}]));await invalid.s.load();assert.equal(invalid.s.getSnapshot().phase,'ERROR');
});
