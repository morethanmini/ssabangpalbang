package com.ssafy.ssabangpalbang.visitreview;

import com.ssafy.ssabangpalbang.visitreview.dto.ReviewPendingResponse.Item;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 임장 종료 직후 참여자별 「리뷰 작성 대기」 상태(BE-073 1단계).
 * 참여 종료 트랜잭션 안에서 호출되며(JdbcClient가 같은 연결을 쓴다), 같은 요청이 다시 와도 한 행만 남는다.
 * 인증 판정·보정·재방문 정책은 팀 합의 전이라 이 서비스에 없다.
 */
@Service
@RequiredArgsConstructor
public class ApartmentReviewPendingService {

    static final int LIST_LIMIT = 50;

    private final JdbcClient jdbc;

    /**
     * 대기를 만든다. 이미 있으면 그대로 두고, 종료를 취소했다가(VOIDED) 다시 종료한 경우만 되살린다.
     * 이미 완료(COMPLETED)된 대기는 바꾸지 않는다.
     *
     * <p>{@code @Transactional}을 붙이지 않는다: 호출자(종료 트랜잭션)의 연결에서 savepoint 안에 실행되며, 실패해도
     * 바깥 트랜잭션을 rollback-only로 만들지 않아야 한다({@link ApartmentReviewPendingRecorder}).
     *
     * @return 새로 만들었거나 되살렸으면 1, 이미 있어 바뀐 것이 없으면 0
     */
    public int markPending(Long memberId, Long apartmentId, Long studyId, Long fieldSessionId, Instant endedAt) {
        return jdbc.sql("""
                INSERT INTO apartment_review_pending
                    (member_id, apartment_id, study_id, field_session_id, status, ended_at)
                VALUES (:memberId, :apartmentId, :studyId, :sessionId, 'PENDING', :endedAt)
                ON CONFLICT (field_session_id, member_id) DO UPDATE
                    SET status = 'PENDING', ended_at = EXCLUDED.ended_at, updated_at = now(),
                        completed_at = NULL, review_id = NULL
                    WHERE apartment_review_pending.status = 'VOIDED'""")
                .param("memberId", memberId).param("apartmentId", apartmentId)
                .param("studyId", studyId).param("sessionId", fieldSessionId)
                .param("endedAt", Timestamp.from(endedAt))
                .update();
    }

    /** 본인 종료를 취소(재개)했으므로 아직 끝난 것이 아니다. 대기 중인 행만 무효로 돌린다(트랜잭션 주석 없음: markPending 참고). */
    public int voidForReopen(Long fieldSessionId, Long memberId) {
        return jdbc.sql("""
                UPDATE apartment_review_pending SET status = 'VOIDED', updated_at = now()
                WHERE field_session_id = :sessionId AND member_id = :memberId AND status = 'PENDING'""")
                .param("sessionId", fieldSessionId).param("memberId", memberId).update();
    }

    /**
     * 리뷰가 제출됐을 때 해당 회원·단지의 대기를 완료로 바꾼다(멱등). 호출처는 214(리뷰 제출) 연동 때 붙인다.
     * 대기가 없으면(독립 방문 리뷰) 0을 돌려준다.
     */
    @Transactional
    public int complete(Long memberId, Long apartmentId, Long reviewId, Instant submittedAt) {
        return jdbc.sql("""
                UPDATE apartment_review_pending
                SET status = 'COMPLETED', completed_at = :at, review_id = :reviewId, updated_at = now()
                WHERE member_id = :memberId AND apartment_id = :apartmentId AND status = 'PENDING'""")
                .param("at", Timestamp.from(submittedAt)).param("reviewId", reviewId)
                .param("memberId", memberId).param("apartmentId", apartmentId).update();
    }

    /** 본인의 작성 대기 목록(최신순, 최대 50). 다른 회원의 행은 조회되지 않는다. */
    @Transactional(readOnly = true)
    public List<Item> listPending(Long memberId) {
        return jdbc.sql("""
                SELECT p.id, p.apartment_id, a.name AS apartment_name, p.study_id, p.field_session_id, p.ended_at
                FROM apartment_review_pending p
                LEFT JOIN apartment a ON a.id = p.apartment_id
                WHERE p.member_id = :memberId AND p.status = 'PENDING'
                ORDER BY p.created_at DESC, p.id DESC
                LIMIT :limit""")
                .param("memberId", memberId).param("limit", LIST_LIMIT)
                .query((rs, n) -> new Item(rs.getLong("id"), rs.getLong("apartment_id"),
                        rs.getString("apartment_name"), rs.getLong("study_id"),
                        rs.getLong("field_session_id"), rs.getTimestamp("ended_at").toInstant()))
                .list();
    }
}
