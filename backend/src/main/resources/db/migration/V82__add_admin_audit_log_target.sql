-- BE-021(S15P31F104-104): 관리자가 신고 대상 상세(신고 설명·신고 당시 스냅샷)를 열면 어떤 대상을 봤는지 감사 기록에 남긴다.
-- PM-010 "관리자 접근 기록". 로그인 기록은 대상이 없어 두 칸 모두 NULL이다.
ALTER TABLE admin_audit_log
    ADD COLUMN target_type VARCHAR(30),
    ADD COLUMN target_id   BIGINT;

ALTER TABLE admin_audit_log DROP CONSTRAINT ck_admin_audit_log_action;
ALTER TABLE admin_audit_log ADD CONSTRAINT ck_admin_audit_log_action CHECK (
    action IN ('LOGIN_SUCCEEDED', 'LOGIN_FAILED', 'LOGIN_LOCKED', 'LOGOUT', 'REPORT_TARGET_VIEWED')
);

COMMENT ON COLUMN admin_audit_log.target_type IS '열람한 대상 유형(content_report.target_type 값). 로그인 기록은 NULL';
COMMENT ON COLUMN admin_audit_log.target_id IS '열람한 대상 ID. 로그인 기록은 NULL';
