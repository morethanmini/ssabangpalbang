-- BE-071 관리자 웹 전용 계정. 앱 회원(member)과 분리해 앱 토큰으로는 관리자 API를 쓸 수 없게 한다.
-- 세션은 Redis에 두고, 권한·상태는 요청마다 이 테이블에서 다시 읽어 회수·정지를 바로 반영한다.
CREATE TABLE admin_account (
    id            BIGSERIAL PRIMARY KEY,
    login_id      VARCHAR(50)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    name          VARCHAR(50)  NOT NULL,
    status        VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_admin_account_login_id UNIQUE (login_id),
    CONSTRAINT ck_admin_account_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

-- 관리자 웹 메뉴 묶음 권한(admin/src/auth/types.ts의 ADMIN_PERMISSIONS와 같은 값).
CREATE TABLE admin_account_permission (
    admin_account_id BIGINT      NOT NULL REFERENCES admin_account(id) ON DELETE CASCADE,
    permission       VARCHAR(20) NOT NULL,
    PRIMARY KEY (admin_account_id, permission),
    CONSTRAINT ck_admin_account_permission_permission
        CHECK (permission IN ('COMMUNITY', 'BM', 'APARTMENT', 'REVIEW', 'AI_OPS'))
);

-- 관리자 로그인·중요 행위 감사 이력. 없는 아이디로 실패한 시도도 남기므로 admin_account_id는 비울 수 있다.
-- 보존 기간은 PM-010에서 정한다.
CREATE TABLE admin_audit_log (
    id               BIGSERIAL PRIMARY KEY,
    admin_account_id BIGINT REFERENCES admin_account(id),
    login_id         VARCHAR(50) NOT NULL,
    action           VARCHAR(30) NOT NULL,
    ip_address       VARCHAR(45),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_admin_audit_log_action
        CHECK (action IN ('LOGIN_SUCCEEDED', 'LOGIN_FAILED', 'LOGIN_LOCKED', 'LOGOUT'))
);

CREATE INDEX idx_admin_audit_log_admin_account_created
    ON admin_audit_log (admin_account_id, created_at);
