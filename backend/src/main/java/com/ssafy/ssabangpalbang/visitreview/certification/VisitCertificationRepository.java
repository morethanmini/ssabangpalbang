package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.OverrideEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 스터디 임장 인증의 계산 근거(실제 참여)와 관리자 보정 이력을 읽고 쓴다(BE-073 2단계). 좌표는 읽지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class VisitCertificationRepository {

    /** 그 단지 스터디의 임장 세션에서 끝까지 참여(ENDED)한 참여 행. 참여 행은 GPS 반경 검증을 통과해야만 생긴다. */
    private static final String ENDED_PARTICIPATION = """
            FROM field_participant p
            JOIN field_session fs ON fs.id = p.session_id
            JOIN study s ON s.id = fs.study_id
            WHERE s.apartment_id = :apartmentId
              AND p.status = 'ENDED'
              AND p.ended_at IS NOT NULL
            """;

    private final JdbcClient jdbc;

    /** 회원별 계산값의 시작 시각(가장 이른 참여 종료). 참여가 없는 회원은 결과에 없다. */
    public Map<Long, Instant> certifiedSince(long apartmentId, Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Instant> result = new HashMap<>();
        jdbc.sql("SELECT p.member_id, min(p.ended_at) AS since " + ENDED_PARTICIPATION
                        + " AND p.member_id IN (:memberIds) GROUP BY p.member_id")
                .param("apartmentId", apartmentId)
                .param("memberIds", memberIds)
                .query(rs -> {
                    result.put(rs.getLong("member_id"), rs.getTimestamp("since").toInstant());
                });
        return result;
    }

    /** 회원별 보정 이력. 보정이 없는 회원은 결과에 없다. */
    public Map<Long, List<OverrideEvent>> overrides(long apartmentId, Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<OverrideEvent>> result = new HashMap<>();
        jdbc.sql("""
                        SELECT id, member_id, action
                        FROM apartment_visit_certification_override
                        WHERE apartment_id = :apartmentId AND member_id IN (:memberIds)
                        ORDER BY id
                        """)
                .param("apartmentId", apartmentId)
                .param("memberIds", memberIds)
                .query(rs -> {
                    result.computeIfAbsent(rs.getLong("member_id"), key -> new ArrayList<>()).add(new OverrideEvent(
                            rs.getLong("id"),
                            VisitCertificationAction.valueOf(rs.getString("action"))
                    ));
                });
        return result;
    }

    /** 관리자 확인용 참여 근거(최근 종료 순). 좌표·체류 경로는 없다. */
    public List<Participation> participations(long memberId, long apartmentId) {
        return jdbc.sql("""
                        SELECT p.session_id, fs.study_id, p.started_at, p.ended_at, p.end_reason, p.stay_duration_sec
                        """ + ENDED_PARTICIPATION + """
                          AND p.member_id = :memberId
                        ORDER BY p.ended_at DESC, p.session_id DESC
                        """)
                .param("apartmentId", apartmentId)
                .param("memberId", memberId)
                .query((rs, row) -> new Participation(
                        rs.getLong("session_id"),
                        rs.getLong("study_id"),
                        rs.getTimestamp("started_at").toInstant(),
                        rs.getTimestamp("ended_at").toInstant(),
                        rs.getString("end_reason"),
                        (Integer) rs.getObject("stay_duration_sec")
                ))
                .list();
    }

    /** 보정 이력 전체(저장 순). */
    public List<OverrideRecord> history(long memberId, long apartmentId) {
        return jdbc.sql("""
                        SELECT id, action, reason, admin_login_id, created_at
                        FROM apartment_visit_certification_override
                        WHERE member_id = :memberId AND apartment_id = :apartmentId
                        ORDER BY id
                        """)
                .param("memberId", memberId)
                .param("apartmentId", apartmentId)
                .query((rs, row) -> new OverrideRecord(
                        rs.getLong("id"),
                        VisitCertificationAction.valueOf(rs.getString("action")),
                        rs.getString("reason"),
                        rs.getString("admin_login_id"),
                        rs.getTimestamp("created_at").toInstant()
                ))
                .list();
    }

    /** 같은 회원·단지의 보정을 트랜잭션 끝까지 한 줄로 세운다(동시에 두 관리자가 눌러도 이력 순서가 섞이지 않게). */
    public void lockSubject(long memberId, long apartmentId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "visit-certification:" + memberId + ":" + apartmentId)
                .query((rs, row) -> 1)
                .single();
    }

    public long insertOverride(
            long memberId,
            long apartmentId,
            VisitCertificationAction action,
            String reason,
            long adminAccountId,
            String adminLoginId
    ) {
        return jdbc.sql("""
                        INSERT INTO apartment_visit_certification_override
                            (member_id, apartment_id, action, reason, admin_account_id, admin_login_id)
                        VALUES (:memberId, :apartmentId, :action, :reason, :adminId, :adminLoginId)
                        RETURNING id
                        """)
                .param("memberId", memberId)
                .param("apartmentId", apartmentId)
                .param("action", action.name())
                .param("reason", reason)
                .param("adminId", adminAccountId)
                .param("adminLoginId", adminLoginId)
                .query(Long.class)
                .single();
    }

    /**
     * 관리자 열람·보정 기록(PM-025 #8, PM-010 #6). {@code admin_audit_log} CHECK를 바꾸지 않으려고 별도 테이블에 쓴다
     * (V88 거주 증빙 열람 기록과 같은 방식). 같은 연결의 JDBC로 써서 보정과 한 트랜잭션에 묶는다.
     */
    public void insertAccessLog(
            long adminAccountId,
            String loginId,
            AccessAction action,
            String ipAddress,
            long memberId,
            long apartmentId
    ) {
        jdbc.sql("""
                        INSERT INTO apartment_visit_certification_access_log
                            (admin_account_id, login_id, action, member_id, target_apartment_id, ip_address)
                        VALUES (:adminId, :loginId, :action, :memberId, :apartmentId, :ip)
                        """)
                .param("adminId", adminAccountId)
                .param("loginId", loginId)
                .param("action", action.name())
                .param("memberId", memberId)
                .param("apartmentId", apartmentId)
                .param("ip", ipAddress)
                .update();
    }

    public enum AccessAction {
        VIEWED,
        OVERRIDDEN
    }

    /** 탈퇴(유예 포함)하지 않은 회원인지. 보정은 활동 중인 회원에게만 남긴다. */
    public boolean memberActive(long memberId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM member WHERE id = :id AND status = 'ACTIVE' AND deleted_at IS NULL)")
                .param("id", memberId).query(Boolean.class).single();
    }

    public boolean memberExists(long memberId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM member WHERE id = :id)")
                .param("id", memberId).query(Boolean.class).single();
    }

    public boolean apartmentExists(long apartmentId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM apartment WHERE id = :id)")
                .param("id", apartmentId).query(Boolean.class).single();
    }

    public record Participation(
            long fieldSessionId,
            long studyId,
            Instant startedAt,
            Instant endedAt,
            String endReason,
            Integer stayDurationSec
    ) {
    }

    public record OverrideRecord(
            long id,
            VisitCertificationAction action,
            String reason,
            String adminLoginId,
            Instant createdAt
    ) {
    }
}
