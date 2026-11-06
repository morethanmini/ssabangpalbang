import assert from 'node:assert/strict';
import test from 'node:test';
import {mount,control,words} from './testUtils/inquiryComponent.mjs';
import {loadModule} from './testUtils/loadModule.mjs';
const pure=await loadModule('partnerRequests');
test('actual history screen confirms withdrawal and never labels delivered as consultation complete',async()=>{
  const item={id:'00000000-0000-4000-8000-000000000001',businessId:7,kind:'MOVING',resourceId:41,lifecycle:'ACTIVE',deliveryStatus:'DELIVERED',acceptanceStatus:'PENDING',receivedAt:'2026-11-06T00:00:00Z',version:0,recipientName:'가상 이사 업체',deletionFollowUp:'NONE'};
  let alert,posts=0;const view=await mount('PartnerRequestsScene',{sessionVersion:9,isCurrent:()=>true,onBack(){},transport:async(_p,i)=>{if(i.method==='POST')posts++;return new Response(JSON.stringify({success:true,code:'INQUIRY_SUCCESS',data:i.method==='GET'?[item]:{...item,lifecycle:'WITHDRAWN',version:1,deletionFollowUp:'REQUIRED'}}));}},{...pure,Alert:{alert:(...args)=>{alert=args;}}});
  await view.settle();assert.match(words(view),/업체 전달/);assert.equal(posts,0);
  control(view,'가상 이사 업체 정보 제공 동의 철회').props.onPress();assert.equal(posts,0);assert.match(alert[1],/이미 전달/);
  alert[2].find(b=>b.text==='동의 철회').onPress();await view.settle();assert.equal(posts,1);assert.match(words(view),/삭제 확인 중/);view.unmount();
});
test('refusal is visible in actual history without implying a completed consultation',async()=>{
  const item={id:'00000000-0000-4000-8000-000000000001',businessId:7,kind:'INTERIOR',resourceId:41,lifecycle:'ACTIVE',deliveryStatus:'DELIVERED',acceptanceStatus:'REJECTED',receivedAt:'2026-11-06T00:00:00Z',version:1,recipientName:'가상 업체',deletionFollowUp:'NONE'};
  const view=await mount('PartnerRequestsScene',{sessionVersion:9,isCurrent:()=>true,onBack(){},transport:async()=>new Response(JSON.stringify({success:true,code:'INQUIRY_SUCCESS',data:[item]}))},pure);
  await view.settle();assert.match(words(view),/업체 상담 불가/);assert.match(words(view),/상담을 받기 어렵/);view.unmount();
});
