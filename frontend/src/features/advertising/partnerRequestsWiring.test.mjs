import assert from 'node:assert/strict';
import test from 'node:test';
import {mount,control,words,nodes} from './testUtils/inquiryComponent.mjs';
import {loadModule} from './testUtils/loadModule.mjs';
const pure=await loadModule('partnerRequests');
test('whole history card and its more affordance open only the selected request detail',async()=>{
  const item={id:'00000000-0000-4000-8000-000000000001',businessId:7,kind:'MOVING',resourceId:41,lifecycle:'ACTIVE',deliveryStatus:'DELIVERED',acceptanceStatus:'PENDING',receivedAt:'2026-11-06T00:00:00Z',version:0,recipientName:'가상 이사 업체',deletionFollowUp:'NONE'};
  let posts=0;const opened=[];const view=await mount('PartnerRequestsScene',{sessionVersion:9,isCurrent:()=>true,onBack(){},onOpenRequest:id=>opened.push(id),transport:async(_p,i)=>{if(i.method==='POST')posts++;return new Response(JSON.stringify({success:true,code:'INQUIRY_SUCCESS',data:[item]}));}},pure);
  await view.settle();assert.match(words(view),/업체 전달/);assert.equal(posts,0);
  assert.equal(control(view,'가상 이사 업체 정보 제공 동의 철회'),undefined);
  assert.match(words(view),/더보기/);
  const card=nodes(view.tree).find(n=>n?.props?.accessibilityRole==='button'&&n.props.accessibilityLabel?.startsWith('가상 이사 업체,'));
  assert.equal(card.props.accessibilityRole,'button');card.props.onPress();
  assert.deepEqual(opened,[item.id]);assert.equal(posts,0);view.unmount();
});
test('refusal is visible in actual history without implying a completed consultation',async()=>{
  const item={id:'00000000-0000-4000-8000-000000000001',businessId:7,kind:'INTERIOR',resourceId:41,lifecycle:'ACTIVE',deliveryStatus:'DELIVERED',acceptanceStatus:'REJECTED',receivedAt:'2026-11-06T00:00:00Z',version:1,recipientName:'가상 업체',deletionFollowUp:'NONE'};
  const view=await mount('PartnerRequestsScene',{sessionVersion:9,isCurrent:()=>true,onBack(){},transport:async()=>new Response(JSON.stringify({success:true,code:'INQUIRY_SUCCESS',data:[item]}))},pure);
  await view.settle();assert.match(words(view),/업체 상담 불가/);assert.match(words(view),/상담을 받기 어렵/);view.unmount();
});
test('screen-reader card names distinguish requests to the same business by kind/date/status',async()=>{
  const base={id:'00000000-0000-4000-8000-000000000001',businessId:7,kind:'MOVING',resourceId:41,lifecycle:'ACTIVE',deliveryStatus:'NOT_DELIVERED',acceptanceStatus:'PENDING',receivedAt:'2026-11-06T00:00:00Z',version:0,recipientName:'가상 업체',deletionFollowUp:'NONE'};
  const items=[base,{...base,id:'00000002-0000-4000-8000-000000000001',kind:'INTERIOR',receivedAt:'2026-11-07T00:00:00Z',deliveryStatus:'DELIVERED'}];
  const opened=[];const view=await mount('PartnerRequestsScene',{sessionVersion:9,isCurrent:()=>true,onBack(){},onOpenRequest:id=>opened.push(id),transport:async()=>new Response(JSON.stringify({success:true,code:'INQUIRY_SUCCESS',data:items}))},pure);
  await view.settle();
  const cards=nodes(view.tree).filter(n=>n?.props?.accessibilityRole==='button'&&n.props.accessibilityLabel?.startsWith('가상 업체'));
  assert.equal(cards.length,2);assert.notEqual(cards[0].props.accessibilityLabel,cards[1].props.accessibilityLabel);
  assert.match(cards[0].props.accessibilityLabel,/이사.*2026.*접수 완료/);
  assert.match(cards[1].props.accessibilityLabel,/인테리어.*2026.*업체 전달/);
  cards[1].props.onPress();assert.deepEqual(opened,[items[1].id]);view.unmount();
});
