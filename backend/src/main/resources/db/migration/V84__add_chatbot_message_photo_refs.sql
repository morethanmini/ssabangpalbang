-- S15P31F104-51(AI-012) 챗봇 답변에 붙인 임장 공개 사진 참조.
-- [{"derivativeId": 1, "category": "주차"}] 형태로 승인된 비식별 사본 ID만 담는다. 파일 URL·원본 ID는 저장하지 않고,
-- 조회할 때마다 살아 있는 공개본·내보낼 수 있는 사본인지 다시 확인해 철회된 사진이 다시 보이지 않게 한다.
-- 새 열 하나만 추가하므로 되돌릴 때는 열 삭제로 끝난다. 기존 행은 NULL(사진 없음)이다.
ALTER TABLE chatbot_message
    ADD COLUMN photo_refs_json JSONB;

COMMENT ON COLUMN chatbot_message.photo_refs_json IS
    '답변에 붙인 공개 사진 참조(derivativeId·category). 노출 시 공개본·사본 상태를 다시 확인한다. 없으면 NULL';
