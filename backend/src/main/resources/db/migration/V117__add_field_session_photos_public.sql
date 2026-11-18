-- S15P31F104-289 사진 공개는 스터디장이 임장(세션)마다 예/아니오 하나로 정한다.
-- 예면 리포트를 공개하는 순간 가리기가 끝난(READY) 최신 사본을 모두 넣는다. 사진별 승인 기록은 더 이상 기준으로 쓰지 않는다.
-- 마이그레이션 가드가 DML을 막아 기존 승인 기록으로 채우지 않는다. 이미 공개된 공개본은 사진 목록을 따로 저장해 영향이 없고,
-- 아직 공개하지 않은 리포트는 스터디장이 사진 공개를 켜면 된다.
ALTER TABLE field_session ADD COLUMN photos_public BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN field_session.photos_public IS
    'S15P31F104-289 스터디장이 정한 사진 공개 여부. TRUE면 공개 시점의 READY 최신 사본을 모두 공개본에 넣는다';
