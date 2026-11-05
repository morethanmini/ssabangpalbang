-- BE-032(S15P31F104-127): 위치정보 이용·제공사실 확인자료 원장과 위치 동의 이력.
-- 좌표·좌표 해시·거리·주소를 저장하지 않는다. 보존 기간은 설정값(미정 Q9, 144 결과 전 잠정)이고 파기 때 계산한다.
-- 새 테이블이라 backfill이 없다. 과거 위치 사용 기록은 추정해서 만들지 않는다.

CREATE TABLE location_consent_event (
    id             BIGSERIAL    PRIMARY KEY,
    member_id      BIGINT       NOT NULL REFERENCES member(id),
    event_type     VARCHAR(10)  NOT NULL,
    notice_version VARCHAR(40)  NOT NULL,
    occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_location_consent_event_type CHECK (event_type IN ('AGREED', 'WITHDRAWN'))
);
CREATE INDEX idx_location_consent_event_member ON location_consent_event (member_id, id DESC);

CREATE TABLE location_usage_ledger (
    id               BIGSERIAL    PRIMARY KEY,
    member_id        BIGINT       NOT NULL REFERENCES member(id),
    purpose          VARCHAR(40)  NOT NULL,
    processing_type  VARCHAR(10)  NOT NULL,
    recipient        VARCHAR(40),
    outcome          VARCHAR(20)  NOT NULL,
    study_id         BIGINT,
    field_session_id BIGINT,
    consent_state    VARCHAR(10)  NOT NULL,
    consent_event_id BIGINT,
    consent_version  VARCHAR(40),
    occurred_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_location_usage_ledger_purpose CHECK (purpose IN
        ('FIELD_VISIT_START_CHECK', 'HOME_WEATHER', 'APARTMENT_NEARBY_SEARCH', 'CHATBOT_LOCATION')),
    CONSTRAINT ck_location_usage_ledger_processing CHECK (processing_type IN ('USE', 'PROVIDE')),
    CONSTRAINT ck_location_usage_ledger_recipient CHECK ((processing_type = 'PROVIDE') = (recipient IS NOT NULL)),
    CONSTRAINT ck_location_usage_ledger_outcome CHECK (outcome IN
        ('WITHIN_RANGE', 'OUT_OF_RANGE', 'ALREADY_STARTED', 'USED', 'RECEIVED_UNUSED')),
    CONSTRAINT ck_location_usage_ledger_consent_state CHECK (consent_state IN ('AGREED', 'WITHDRAWN', 'NONE')),
    CONSTRAINT ck_location_usage_ledger_consent_ref CHECK ((consent_state = 'NONE') = (consent_event_id IS NULL))
);
CREATE INDEX idx_location_usage_ledger_member ON location_usage_ledger (member_id, occurred_at DESC, id DESC);
CREATE INDEX idx_location_usage_ledger_occurred ON location_usage_ledger (occurred_at);
-- study_id·field_session_id·consent_event_id는 FK를 두지 않는다(원장이 다른 테이블 정리·탈퇴 파기와 독립적으로 남아야 함).

-- append-only: UPDATE는 항상 금지. DELETE·TRUNCATE는 트랜잭션이 SET LOCAL로 플래그를 켰을 때만 허용한다.
-- 플래그를 켜는 코드는 보존 기간 파기 작업과 데모 리셋(DemoSeedResetService, demoseed 프로필 전용)뿐이다.
CREATE FUNCTION location_usage_ledger_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP IN ('DELETE', 'TRUNCATE')
     AND current_setting('ssabangpalbang.location_ledger_purge', true) = 'on' THEN
    IF TG_OP = 'DELETE' THEN
      RETURN OLD;
    END IF;
    RETURN NULL;
  END IF;
  RAISE EXCEPTION 'location_usage_ledger is append-only' USING ERRCODE = '23514';
END; $$;
CREATE TRIGGER location_usage_ledger_guard BEFORE UPDATE OR DELETE ON location_usage_ledger
    FOR EACH ROW EXECUTE FUNCTION location_usage_ledger_guard();
CREATE TRIGGER location_usage_ledger_no_truncate BEFORE TRUNCATE ON location_usage_ledger
    FOR EACH STATEMENT EXECUTE FUNCTION location_usage_ledger_guard();

-- 동의 이벤트: UPDATE만 금지한다(탈퇴 파기의 DELETE는 허용).
CREATE FUNCTION location_consent_event_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'location_consent_event is append-only' USING ERRCODE = '23514';
END; $$;
CREATE TRIGGER location_consent_event_guard BEFORE UPDATE ON location_consent_event
    FOR EACH ROW EXECUTE FUNCTION location_consent_event_guard();

ALTER TABLE admin_audit_log DROP CONSTRAINT ck_admin_audit_log_action;
ALTER TABLE admin_audit_log ADD CONSTRAINT ck_admin_audit_log_action CHECK (action IN (
    'LOGIN_SUCCEEDED', 'LOGIN_FAILED', 'LOGIN_LOCKED', 'LOGOUT', 'REPORT_TARGET_VIEWED',
    'LOCATION_LEDGER_VIEWED', 'LOCATION_LEDGER_VIEW_DENIED'));

COMMENT ON TABLE location_usage_ledger IS
    '위치정보 이용·제공사실 확인자료(BE-032). 좌표 없음. append-only(UPDATE 금지). DELETE·TRUNCATE는 location_ledger_purge 플래그를 켠 파기 작업·데모 리셋만';
COMMENT ON TABLE location_consent_event IS
    '위치정보 이용 동의·철회 이력(BE-032). append-only, 탈퇴 파기 때 삭제';
