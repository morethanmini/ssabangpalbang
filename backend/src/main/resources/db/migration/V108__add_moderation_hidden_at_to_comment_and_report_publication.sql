-- BE-027(S15P31F104-113): 운영자 숨김. 값이 있으면 앱 조회에서 빠지고, 복구하면 NULL로 돌아간다.
-- 누가 왜 숨겼는지는 moderation_decision이 남기므로 시각만 둔다.
-- 공개본은 status CHECK(PUBLISHED·WITHDRAWN)를 바꾸지 않으려고 따로 둔다. 숨겨도 status는 그대로다.
-- 되돌리기: 두 열을 지운다(숨긴 콘텐츠가 다시 보인다).
ALTER TABLE post_comment ADD COLUMN hidden_at TIMESTAMPTZ;
ALTER TABLE report_publication ADD COLUMN hidden_at TIMESTAMPTZ;

COMMENT ON COLUMN post_comment.hidden_at IS '운영자 숨김 시각(BE-027). 값이 있으면 댓글 목록·댓글 수에서 빠진다';
COMMENT ON COLUMN report_publication.hidden_at IS '운영자 공개본 숨김 시각(BE-027, PM-001 D7). 값이 있으면 공개 경로에서 빠지고 다시 공개할 수 없다';
