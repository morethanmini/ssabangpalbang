-- BE-019·BE-020 콘텐츠 신고. 코드의 report는 AI 임장 리포트라 신고는 content_report로 둔다.
-- 같은 회원이 같은 대상을 다시 신고하면 새 행을 만들지 않는다(uk_content_report_reporter_target).
-- target_part는 AI 리포트의 문구 위치(SUMMARY, CATEGORY:교통 등). 위치가 다르면 따로 신고하고, 없으면 ''.
-- reporter_id는 신고자 탈퇴 파기 때 NULL로 끊고 신고 기록은 남긴다(PM-010).
CREATE TABLE content_report (
    id              BIGSERIAL PRIMARY KEY,
    reporter_id     BIGINT REFERENCES member(id),
    target_type     VARCHAR(30)  NOT NULL,
    target_id       BIGINT       NOT NULL,
    target_part     VARCHAR(100) NOT NULL DEFAULT '',
    target_owner_id BIGINT REFERENCES member(id),
    reason          VARCHAR(30)  NOT NULL,
    description     VARCHAR(500),
    snapshot        TEXT,
    status          VARCHAR(20)  NOT NULL DEFAULT 'RECEIVED',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_content_report_reporter_target UNIQUE (reporter_id, target_type, target_id, target_part),
    CONSTRAINT ck_content_report_target_type CHECK (target_type IN (
        'POST', 'COMMENT', 'CHAT_MESSAGE', 'MEMBER_REVIEW', 'AI_REPORT', 'CHATBOT_ANSWER'
    )),
    CONSTRAINT ck_content_report_reason CHECK (reason IN (
        'ABUSE', 'SPAM', 'SEXUAL_ILLEGAL', 'IMPERSONATION', 'PRIVACY', 'MISINFORMATION', 'OTHER'
    )),
    CONSTRAINT ck_content_report_status CHECK (status IN (
        'RECEIVED', 'IN_REVIEW', 'ACTIONED', 'DISMISSED'
    ))
);

CREATE INDEX idx_content_report_target ON content_report (target_type, target_id);
