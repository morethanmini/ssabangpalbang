-- S15P31F104-249(MENTOR-06): 스터디 모집·홍보 게시판. 새 테이블 대신 커뮤니티 글에 study_id를 더한다.
-- 신고·숨김·차단·검열·탈퇴 파기가 post 기준으로 이미 붙어 있어 그대로 따라온다.
-- 모집글은 board_type = 'FREE' + study_id로 저장하고 API에서 게시판 RECRUIT로 보인다.
-- ck_post_board_type을 넓히려면 DROP CONSTRAINT가 필요한데 CD 마이그레이션 가드가 추가형 DDL만 받으므로 값은 늘리지 않는다.
-- 지역·단지·일정·모집 상태는 복사하지 않고 study_id로 조회 때 읽는다(스터디가 바뀌면 글도 바로 따라간다).
-- 기존 행은 바꾸지 않는다(study_id는 NULL로 추가되어 새 CHECK를 통과한다).
-- 되돌릴 때: 모집글을 지운 뒤 uq_post_recruit_study·ck_post_recruit_study·study_id를 뗀다.

ALTER TABLE post
    ADD COLUMN study_id BIGINT REFERENCES study(id);

ALTER TABLE post
    ADD CONSTRAINT ck_post_recruit_study
        CHECK (study_id IS NULL OR board_type = 'FREE');

-- 스터디 하나에 살아 있는 모집글은 하나. 운영 숨김(HIDDEN) 글도 자리를 차지해 다시 올려 숨김을 피하지 못한다.
CREATE UNIQUE INDEX uq_post_recruit_study
    ON post (study_id)
    WHERE deleted_at IS NULL;

COMMENT ON COLUMN post.study_id IS 'MENTOR-06 모집글이 가리키는 스터디. 있으면 API에서 게시판 RECRUIT로 보인다(저장은 FREE)';
