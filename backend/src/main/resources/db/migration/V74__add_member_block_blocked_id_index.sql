-- BE-023 차단 테이블은 (blocker_id, blocked_id) 유니크만 있어 blocked_id 단독 조건에 쓰이지 않는다.
-- 탈퇴 파기의 "blocker_id = ? OR blocked_id = ?" 삭제가 전체 스캔이 되지 않게 V42 follow와 같이 둔다.
CREATE INDEX idx_member_block_blocked_id
    ON member_block (blocked_id);
