-- BE-034(S15P31F104-147): 알림함에 저장된 1:1 쪽지(notification.type='MESSAGE')를 신고 대상에 더한다(V78과 같은 방식).
-- 허용 값을 넓히기만 하므로 기존 행은 그대로다. 되돌릴 때는 새 버전에서 CHECK를 V78 목록으로 바꾸되,
-- target_type='MESSAGE' 신고 행이 있으면 먼저 처리해야 한다.
ALTER TABLE content_report DROP CONSTRAINT ck_content_report_target_type;
ALTER TABLE content_report ADD CONSTRAINT ck_content_report_target_type CHECK (target_type IN (
    'POST', 'COMMENT', 'CHAT_MESSAGE', 'MEMBER_REVIEW', 'AI_REPORT', 'CHATBOT_ANSWER', 'APARTMENT_REVIEW', 'MESSAGE'
));
