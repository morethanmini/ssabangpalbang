import assert from 'node:assert/strict';
import test from 'node:test';
import {mount,control,words} from './testUtils/inquiryComponent.mjs';
import {loadModule} from './testUtils/loadModule.mjs';
const pure=await loadModule('partnerInquiry');
test('partner fields show only allowed districts and optional inputs; errors remain next to fields',async()=>{
  const changed=[];
  const view=await mount('PartnerInquiryFields',{value:{desiredDistrict:'11680',desiredDate:'',housingAreaSqm:'',requestNote:''},errors:{housingAreaSqm:'면적 확인'},allowedDistrictCodes:['11680'],editable:true,onChange:p=>changed.push(p)},pure);
  assert.match(words(view),/강남구/);assert.equal(control(view,'송파구 선택'),undefined);
  control(view,'전용면적 제곱미터').props.onChangeText('84.5');control(view,'상담 요청 사항').props.onChangeText('합성 요청');
  assert.deepEqual(changed,[{housingAreaSqm:'84.5'},{requestNote:'합성 요청'}]);assert.match(words(view),/면적 확인/);
});
test('partner sheet creates the right kind and opens own history only after receipt',async()=>{
  let history=0;const sent=[];
  const data={kind:'INTERIOR',resourceId:41,version:'v1',notice:'합성 안내',recipientBusinessId:7,recipientName:'가상 인테리어',purpose:'상담 연결',fields:['연락처'],allowedDistrictCodes:['11680'],unprocessedMaxDays:30,evidenceRetentionDays:30};
  const view=await mount('PresaleInquirySheet',{campaignId:41,kind:'INTERIOR',initialDistrict:'11680',sessionVersion:9,siteName:'인테리어 상담',isCurrent:()=>true,onClose(){},onViewRequests:()=>history++,transport:async(_p,i)=>{sent.push(i);return new Response(JSON.stringify({success:true,code:'INQUIRY_SUCCESS',data:i.method==='GET'?data:{id:'00000000-0000-4000-8000-000000000001',kind:'INTERIOR',resourceId:41,businessId:7,lifecycle:'ACTIVE',deliveryStatus:'NOT_DELIVERED',receivedAt:'2026-11-06T00:00:00Z'}}));}},{PartnerInquiryFields:'PartnerFields'});
  await view.settle();assert.match(words(view),/인테리어 상담 신청/);
  control(view,'상담에 사용할 이름').props.onChangeText('가상 고객');control(view,'휴대전화 번호').props.onChangeText('01012345678');await view.settle();
  control(view,'연락처 확인').props.onPress();control(view,'개인정보 제3자 제공 동의').props.onPress();await view.settle();
  control(view,'상담 신청 접수').props.onPress();await view.settle();assert.match(words(view),/아직 업체에 전달되지/);
  control(view,'내 제휴 상담 요청 보기').props.onPress();assert.equal(history,1);assert.equal(control(view,'휴대전화 번호'),undefined);view.unmount();
});
test('native calendar round-trip and minimum day stay in KST across device zones',async()=>{
  const original=process.env.TZ;
  try {for(const zone of ['Asia/Seoul','America/Los_Angeles']){
    process.env.TZ=zone;let picker;const changes=[];const fixed=Date.parse('2026-11-06T23:30:00Z');
    class Clock extends Date {constructor(...args){super(...(args.length?args:[fixed]));} static now(){return fixed;}}
    const view=await mount('PartnerInquiryFields',{value:{desiredDistrict:'11680',desiredDate:'2026-11-09',housingAreaSqm:'',requestNote:''},errors:{},allowedDistrictCodes:['11680'],editable:true,onChange:p=>changes.push(p)},{...pure,Date:Clock,Platform:{OS:'android'},DateTimePickerAndroid:{open:options=>{picker=options;}}});
    control(view,'희망 일정 선택').props.onPress();assert.equal(picker.timeZoneName,'Asia/Seoul');
    assert.equal(new Date(picker.minimumDate.valueOf()+9*3600_000).toISOString().slice(0,10),'2026-11-07');
    assert.equal(picker.onChange,undefined,'do not register the deprecated Android callback');
    assert.equal(typeof picker.onValueChange,'function');
    picker.onValueChange({type:'set',nativeEvent:{timestamp:picker.value.valueOf(),utcOffset:540}},picker.value);assert.deepEqual(changes,[{desiredDate:'2026-11-09'}],zone);view.unmount();
  }}finally {if(original===undefined)delete process.env.TZ;else process.env.TZ=original;}
});
