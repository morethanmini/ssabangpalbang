package com.ssafy.ssabangpalbang.community.repository;

/**
 * BE-013(S15P31F104-37): 자동 리포트 글은 원본 리포트의 스터디가 삭제·취소되지 않았을 때만 보인다
 * (리포트 상세 {@code source_valid}·챗봇 RAG와 같은 기준). JDBC 쿼리가 함께 쓰고, QueryDSL 쪽은
 * {@code PostQueryRepository.autoReportSourceValid}가 같은 조건이다. 바꿀 때 둘을 같이 고친다.
 */
final class AutoReportPostVisibilitySql {

    /** {@code post} 별칭의 행이 보이는 자동 리포트 글이거나 회원 글이면 참. */
    static final String SOURCE_VISIBLE = """
            (
                post.is_auto_report = FALSE
                OR EXISTS (
                    SELECT 1
                    FROM report auto_report_source
                    JOIN study auto_report_study ON auto_report_study.id = auto_report_source.study_id
                    WHERE auto_report_source.id = post.report_id
                      AND auto_report_study.deleted_at IS NULL
                      AND auto_report_study.canceled_at IS NULL
                      AND auto_report_study.status <> 'CANCELED'
                )
            )""";

    private AutoReportPostVisibilitySql() {
    }
}
