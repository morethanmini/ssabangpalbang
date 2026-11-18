-- S15P31F104-19(BE-002) 챗봇 장소 질문 답변에 붙인 주변 장소 검색 결과.
-- {"status":"FOUND","locationBasis":"APARTMENT_CENTER","retrievedAt":"...","places":[{"placeId":"...", ...}]} 형태로
-- 카카오 Local 원본 값(장소 ID·이름·주소·좌표·place_url)과 검색 상태·기준점 종류만 담는다. 사용자 좌표는 저장하지 않는다.
-- 새 열 하나만 추가하므로 되돌릴 때는 열 삭제로 끝난다. 기존 행은 NULL(장소 카드 없음)이다.
ALTER TABLE chatbot_message
    ADD COLUMN places_json JSONB;

COMMENT ON COLUMN chatbot_message.places_json IS
    '장소 질문 답변의 주변 장소 검색 결과(카카오 Local 원본, 상태, 기준점 종류). 사용자 좌표 없음. 없으면 NULL';
