-- BE-036(S15P31F104-149): 스터디원 익명 평가 공개 상태. HIDDEN은 목록·요약·새 신고 대상에서 빠진다(아파트 리뷰 V78과 같은 값 이름).
-- 기존 행은 기본값으로 PUBLISHED가 된다. 상태를 바꾸는 운영 조치는 BE-022·BE-027이 붙인다.
ALTER TABLE member_review ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED';
ALTER TABLE member_review ADD CONSTRAINT ck_member_review_status CHECK (status IN ('PUBLISHED', 'HIDDEN'));
