-- BE-043(S15P31F104-175): 앱에 노출된 분양 광고 캠페인·이사/인테리어 제휴 업체·중개 매물을 신고 대상에 더한다(V92와 같은 방식).
-- target_id는 각각 presale_campaign.id·partner_profile.id·property_listing.id다. 피신고자(target_owner_id)는 회원이 아니라 NULL로 둔다.
-- 허용 값을 넓히기만 하므로 기존 행은 그대로다. 되돌릴 때는 새 버전에서 CHECK를 V92 목록으로 바꾸되,
-- 세 유형의 신고 행이 있으면 먼저 처리해야 한다.
ALTER TABLE content_report DROP CONSTRAINT ck_content_report_target_type;
ALTER TABLE content_report ADD CONSTRAINT ck_content_report_target_type CHECK (target_type IN (
    'POST', 'COMMENT', 'CHAT_MESSAGE', 'MEMBER_REVIEW', 'AI_REPORT', 'CHATBOT_ANSWER', 'APARTMENT_REVIEW', 'MESSAGE',
    'PRESALE_CAMPAIGN', 'PARTNER_PROFILE', 'PROPERTY_LISTING'
));
