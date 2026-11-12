-- S15P31F104-289 사진 공개는 스터디장이 임장(세션)마다 예/아니오 하나로 정한다.
-- 예면 리포트를 공개하는 순간 가리기가 끝난(READY) 최신 사본을 모두 넣는다. 사진별 승인 기록은 더 이상 기준으로 쓰지 않는다.
ALTER TABLE field_session ADD COLUMN photos_public BOOLEAN NOT NULL DEFAULT FALSE;

-- 바꾸기 전에 사진을 승인해 둔 세션은 사진 공개로 본다(기존 동작 유지).
UPDATE field_session s
SET photos_public = TRUE
WHERE EXISTS (
    SELECT 1
    FROM report_publication_photo_approval pa
    JOIN field_record fr ON fr.id = pa.field_record_id
    WHERE fr.session_id = s.id
);

COMMENT ON COLUMN field_session.photos_public IS
    'S15P31F104-289 스터디장이 정한 사진 공개 여부. TRUE면 공개 시점의 READY 최신 사본을 모두 공개본에 넣는다';
