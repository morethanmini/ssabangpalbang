-- S15P31F104-36(BE-012) 리포트 공개본 철회(PM-001 D3). 철회한 공개본은 지우지 않고 WITHDRAWN으로 남겨 누가 언제 왜 내렸는지 기록한다.
-- LEADER: 스터디장이 공개본 전체 철회, CONSENT_REVOKED: 기록 작성자가 공개 동의 철회,
-- PHOTO_REVOKED: 공개본에 들어간 사진의 작성자가 사본 승인 철회.
ALTER TABLE report_publication
    ADD COLUMN withdrawn_at    TIMESTAMPTZ,
    ADD COLUMN withdrawn_by    BIGINT,
    ADD COLUMN withdraw_reason VARCHAR(30),
    ADD CONSTRAINT fk_report_publication_withdrawn_by
        FOREIGN KEY (withdrawn_by) REFERENCES member(id),
    ADD CONSTRAINT ck_report_publication_withdrawal
        CHECK ((status = 'WITHDRAWN') = (withdrawn_at IS NOT NULL)
            AND (status = 'WITHDRAWN') = (withdrawn_by IS NOT NULL)
            AND (status = 'WITHDRAWN') = (withdraw_reason IS NOT NULL)
            AND (withdraw_reason IS NULL OR withdraw_reason IN ('LEADER', 'CONSENT_REVOKED', 'PHOTO_REVOKED')));
