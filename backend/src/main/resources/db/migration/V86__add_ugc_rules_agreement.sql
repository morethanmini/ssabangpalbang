-- FE-012 커뮤니티 이용 규칙 동의. 회원이 동의한 규칙 버전과 서버 기준 동의 시각을 남긴다.
-- 같은 버전에 다시 동의해도 새 행을 만들지 않는다(PK). 규칙이 개정되면 새 버전 행이 추가되고 이전 행은 이력으로 남는다.
-- 탈퇴 파기 때 회원의 동의 기록을 지운다(member_block과 같음).
CREATE TABLE ugc_rules_agreement (
    member_id     BIGINT      NOT NULL REFERENCES member(id),
    rules_version INTEGER     NOT NULL,
    agreed_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (member_id, rules_version)
);
