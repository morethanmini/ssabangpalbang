-- S15P31F104-55(BE-016) 탈퇴 파기가 탈퇴자가 보낸 알림(팔로우·스터디 신청·쪽지)을 actor_id로 지운다.
-- 회원 1명당 트랜잭션 안에서 notification 전체를 훑지 않도록 actor_id 부분 인덱스를 둔다.
-- 시스템 알림은 actor_id가 NULL이라 인덱스에서 뺀다.
CREATE INDEX idx_notification_actor_id
    ON notification (actor_id)
    WHERE actor_id IS NOT NULL;
