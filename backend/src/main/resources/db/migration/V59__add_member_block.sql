-- BE-023 개인별 사용자 차단. 차단한 회원 기준의 보호 설정이라 운영자 7일 제재와 따로 둔다.
-- 같은 회원을 다시 차단하면 새 행을 만들지 않는다(uk_member_block_blocker_blocked).
-- 탈퇴 파기 때 차단한 쪽·당한 쪽 모두 지운다(follow와 같음).
CREATE TABLE member_block (
    id         BIGSERIAL PRIMARY KEY,
    blocker_id BIGINT      NOT NULL REFERENCES member(id),
    blocked_id BIGINT      NOT NULL REFERENCES member(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_member_block_blocker_blocked UNIQUE (blocker_id, blocked_id),
    CONSTRAINT ck_member_block_not_self CHECK (blocker_id <> blocked_id)
);
