-- BE-031 탈퇴 회원 개인정보 파기가 회원 기준으로 지우는 두 테이블에 인덱스를 둔다.
-- social_account는 (provider, social_user_id) 유니크만 있고,
-- follow는 (follower_id, following_id) 유니크라 following_id 단독 조건에 쓰이지 않는다.
CREATE INDEX idx_social_account_member_id
    ON social_account (member_id);

CREATE INDEX idx_follow_following_id
    ON follow (following_id);
