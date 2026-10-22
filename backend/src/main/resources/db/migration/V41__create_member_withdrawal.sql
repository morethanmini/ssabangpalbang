-- BE-031 회원 탈퇴 원장: 탈퇴 요청 후 14일 유예, 기간이 지나면 개인정보를 파기한다.
-- 유예 중 로그인으로 복구하면 CANCELLED, 파기 스케줄러가 처리하면 COMPLETED.
CREATE TABLE member_withdrawal (
    id                 BIGSERIAL PRIMARY KEY,
    member_id          BIGINT NOT NULL REFERENCES member(id),
    channel            VARCHAR(10) NOT NULL,
    delete_contents    BOOLEAN NOT NULL DEFAULT FALSE,
    status             VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    requested_at       TIMESTAMPTZ NOT NULL,
    purge_scheduled_at TIMESTAMPTZ NOT NULL,
    cancelled_at       TIMESTAMPTZ,
    completed_at       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (channel IN ('APP', 'WEB')),
    CHECK (status IN ('PENDING', 'CANCELLED', 'COMPLETED')),
    CHECK (purge_scheduled_at > requested_at)
);

-- 회원당 처리 대기 중인 탈퇴 요청은 하나뿐이다.
CREATE UNIQUE INDEX uq_member_withdrawal_member_pending
    ON member_withdrawal (member_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_member_withdrawal_status_purge_scheduled_at
    ON member_withdrawal (status, purge_scheduled_at);
