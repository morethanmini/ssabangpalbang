-- S15P31F104-243(MENTOR-02): 공개 리포트 별점. 살아 있는 공개본을 본 회원이 1~5점을 남기고, 랭킹(TOP10)이 이 점수로 줄을 세운다.
-- 공개본을 다시 만들면 버전이 바뀌므로 report 기준으로 둔다(철회 뒤 재공개해도 평가가 남는다).
-- 회원 탈퇴 파기 때 member_id 행을 지운다(report_favorite와 같음).
-- 표 추가만 하며 기존 행은 바꾸지 않는다. 되돌릴 때: DROP TABLE report_rating;

CREATE TABLE report_rating (
    id         BIGSERIAL   PRIMARY KEY,
    report_id  BIGINT      NOT NULL REFERENCES report(id),
    member_id  BIGINT      NOT NULL REFERENCES member(id),
    score      SMALLINT    NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_report_rating UNIQUE (report_id, member_id),
    CONSTRAINT ck_report_rating_score CHECK (score BETWEEN 1 AND 5)
);

CREATE INDEX idx_report_rating_member ON report_rating (member_id);

COMMENT ON TABLE report_rating IS 'MENTOR-02 공개 리포트 별점. 회원당 리포트 하나에 한 번, 다시 보내면 덮어쓴다';
COMMENT ON COLUMN report_rating.score IS '1~5점';
