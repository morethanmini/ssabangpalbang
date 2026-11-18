-- INF-007(S15P31F104-221): 거주 증빙 원본의 저장소 메타데이터와 관리자 열람 기록.
-- 원본 바이트는 저장소(게이트웨이 purpose RESIDENCE_EVIDENCE)에만 있고 DB와 DB 백업에는 키·메타데이터만 남는다(PM-010 #10).
-- 회원 미디어(file_meta·FileUsage)와 분리해 회원이 증빙을 다시 내려받는 경로가 생기지 않게 한다(PM-010:28).
-- 열람 기록은 admin_audit_log의 CHECK를 바꾸지 않으려고 별도 테이블에 둔다(221 Q6 확정). 이 파일은 CREATE만 한다.

CREATE TABLE residence_evidence_file (
    id                BIGSERIAL    PRIMARY KEY,
    member_id         BIGINT       NOT NULL REFERENCES member(id),
    status            VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    upload_key        VARCHAR(500) NOT NULL,
    object_key        VARCHAR(500),
    content_type      VARCHAR(100) NOT NULL,
    size_bytes        BIGINT       NOT NULL,
    content_etag      VARCHAR(200),
    upload_expires_at TIMESTAMPTZ  NOT NULL,
    destroy_after     TIMESTAMPTZ,
    destroy_reason    VARCHAR(30),
    destroyed_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_residence_evidence_file_upload_key UNIQUE (upload_key),
    CONSTRAINT uq_residence_evidence_file_object_key UNIQUE (object_key),
    CONSTRAINT ck_residence_evidence_file_status CHECK (status IN ('PENDING', 'STORED', 'DESTROYED')),
    CONSTRAINT ck_residence_evidence_file_size CHECK (size_bytes > 0),
    CONSTRAINT ck_residence_evidence_file_stored_key CHECK (status <> 'STORED' OR object_key IS NOT NULL),
    CONSTRAINT ck_residence_evidence_file_destroyed CHECK ((status = 'DESTROYED') = (destroyed_at IS NOT NULL)),
    CONSTRAINT ck_residence_evidence_file_reason CHECK (destroy_reason IS NULL OR destroy_reason IN
        ('UPLOAD_ABANDONED', 'RETENTION_EXPIRED', 'CANCELED', 'MEMBER_PURGED'))
);

CREATE INDEX idx_residence_evidence_file_destroy_due
    ON residence_evidence_file (destroy_after) WHERE destroyed_at IS NULL;
CREATE INDEX idx_residence_evidence_file_member
    ON residence_evidence_file (member_id);

COMMENT ON TABLE residence_evidence_file IS '거주 증빙 원본의 저장소 메타데이터(INF-007/221). 원본 바이트는 저장소에만 있고 DB 백업엔 이 메타데이터만 남는다(PM-010 #10)';
COMMENT ON COLUMN residence_evidence_file.upload_key IS '서명 PUT 대상 임시 키(residence-evidence/ 접두). 파기 때 최종 키와 함께 지운다';
COMMENT ON COLUMN residence_evidence_file.object_key IS '게이트웨이 verify가 돌려준 불변 최종 키. STORED부터 있다';
COMMENT ON COLUMN residence_evidence_file.destroy_after IS '이 시각이 지나면 파기 작업이 저장소 원본을 지운다. 열람도 이 시각부터 막힌다';
COMMENT ON COLUMN residence_evidence_file.destroy_reason IS 'UPLOAD_ABANDONED(업로드 미확인), RETENTION_EXPIRED(심사 확정 +30일), CANCELED(신청 취소), MEMBER_PURGED(탈퇴 파기)';
COMMENT ON COLUMN residence_evidence_file.destroyed_at IS '저장소 원본(업로드 키·최종 키) 삭제를 마친 시각';

-- 관리자 증빙 열람 기록(PM-010 #6 "관리자 접근 기록", 1년). 지정되지 않은 관리자의 거부도 남긴다.
-- evidence_file_id는 FK를 두지 않는다. 거부 기록은 행 존재를 확인하기 전에 남기므로 없는 ID일 수 있다.
CREATE TABLE residence_evidence_access_log (
    id               BIGSERIAL   PRIMARY KEY,
    admin_account_id BIGINT      NOT NULL REFERENCES admin_account(id),
    login_id         VARCHAR(50) NOT NULL,
    action           VARCHAR(30) NOT NULL,
    evidence_file_id BIGINT      NOT NULL,
    ip_address       VARCHAR(45),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_residence_evidence_access_log_action
        CHECK (action IN ('EVIDENCE_VIEWED', 'EVIDENCE_VIEW_DENIED'))
);

CREATE INDEX idx_residence_evidence_access_log_file
    ON residence_evidence_access_log (evidence_file_id, created_at);
CREATE INDEX idx_residence_evidence_access_log_admin
    ON residence_evidence_access_log (admin_account_id, created_at);
CREATE INDEX idx_residence_evidence_access_log_created
    ON residence_evidence_access_log (created_at);

COMMENT ON TABLE residence_evidence_access_log IS '거주 증빙 열람 URL 발급·거부 기록(INF-007/221, PM-010 #6 1년 보관). 서명 URL·객체 키는 저장하지 않는다';
COMMENT ON COLUMN residence_evidence_access_log.evidence_file_id IS 'residence_evidence_file.id. 거부 기록은 없는 ID일 수 있어 FK를 두지 않는다';
