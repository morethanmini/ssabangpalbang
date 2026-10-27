-- BE-028(S15P31F104-114): 게시글·댓글 자동 점검이 운영자 검토로 보낸 신고를 회원 신고와 구분한다.
-- 자동 신고는 reporter_id가 NULL이다(회원 신고에서 NULL은 탈퇴 신고자라 source로 구분한다).

ALTER TABLE content_report
    ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'MEMBER';

ALTER TABLE content_report
    ADD CONSTRAINT ck_content_report_source CHECK (
        source IN ('MEMBER', 'AUTO_MODERATION')
        AND (source = 'MEMBER' OR reporter_id IS NULL)
    );

-- 같은 글은 처리 전 자동 신고가 하나만 있다. 다시 걸리면 그 행의 사유·내용을 고친다.
CREATE UNIQUE INDEX uk_content_report_auto_open_target
    ON content_report (target_type, target_id)
    WHERE source = 'AUTO_MODERATION' AND status IN ('RECEIVED', 'IN_REVIEW');

COMMENT ON COLUMN content_report.source IS 'MEMBER: 회원 신고, AUTO_MODERATION: 저장 전 자동 점검(BE-028)이 검토로 보낸 글';
