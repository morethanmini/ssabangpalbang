package com.ssafy.ssabangpalbang.moderation.repository;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** BE-022 회원 제재 기록(V105 member_sanction, PM-009). */
@Repository
@RequiredArgsConstructor
public class MemberSanctionRepository {

    private static final String COLUMNS = """
            id, member_id, sanction_type, reason_code, public_reason, internal_memo, decision_id,
            starts_at, ends_at, admin_login_id, released_at, release_reason, policy_version, created_at
            """;

    private static final RowMapper<Row> ROW_MAPPER = (rs, rowNum) -> new Row(
            rs.getLong("id"),
            rs.getLong("member_id"),
            MemberSanctionType.valueOf(rs.getString("sanction_type")),
            ContentReportReason.valueOf(rs.getString("reason_code")),
            rs.getString("public_reason"),
            rs.getString("internal_memo"),
            rs.getObject("decision_id", Long.class),
            rs.getTimestamp("starts_at").toInstant(),
            instant(rs.getTimestamp("ends_at")),
            rs.getString("admin_login_id"),
            instant(rs.getTimestamp("released_at")),
            rs.getString("release_reason"),
            rs.getString("policy_version"),
            rs.getTimestamp("created_at").toInstant()
    );

    private final JdbcClient jdbc;

    /** 활성 회원 행을 잠가 같은 회원의 제재 부과를 한 줄로 세운다(연장 시작 시각 계산이 겹치지 않게). */
    public boolean lockActiveMember(Long memberId) {
        return jdbc.sql("SELECT id FROM member WHERE id = :id AND status = 'ACTIVE' FOR UPDATE")
                .param("id", memberId)
                .query(Long.class)
                .optional()
                .isPresent();
    }

    public boolean memberExists(Long memberId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM member WHERE id = :id)")
                .param("id", memberId)
                .query(Boolean.class)
                .single();
    }

    /** 아직 끝나지 않았고 해제되지 않은 소통 제한 중 가장 늦은 종료 시각. 연장은 여기서 시작한다(PM-009 #5). */
    public Optional<Instant> findLatestRestrictionEnd(Long memberId, Instant now) {
        return jdbc.sql("""
                        SELECT max(ends_at)
                        FROM member_sanction
                        WHERE member_id = :memberId
                          AND sanction_type = 'COMMUNICATION_RESTRICTION'
                          AND released_at IS NULL
                          AND ends_at > :now
                        """)
                .param("memberId", memberId)
                .param("now", Timestamp.from(now))
                .query(Timestamp.class)
                .list()
                .stream()
                .filter(Objects::nonNull)
                .findFirst()
                .map(Timestamp::toInstant);
    }

    /**
     * 지금 소통 제한 중이면 이어 붙인 연장까지 포함한 마지막 종료 시각(BE-025, PM-009 #2).
     * 끝나지 않은 행을 시작 순으로 걸으며 지금(또는 앞 행의 끝)보다 늦게 시작하는 행에서 멈춘다.
     * 아직 시작 안 한 연장만 있거나, 가운데 행이 해제돼 공백이 생기면 그 앞까지만 센다.
     */
    public Optional<Instant> findRestrictedUntil(Long memberId, Instant now) {
        List<Instant[]> ranges = jdbc.sql("""
                        SELECT starts_at, ends_at
                        FROM member_sanction
                        WHERE member_id = :memberId
                          AND sanction_type = 'COMMUNICATION_RESTRICTION'
                          AND released_at IS NULL
                          AND ends_at > :now
                        ORDER BY starts_at, ends_at
                        """)
                .param("memberId", memberId)
                .param("now", Timestamp.from(now))
                .query((rs, row) -> new Instant[]{instant(rs.getTimestamp("starts_at")), instant(rs.getTimestamp("ends_at"))})
                .list();
        Instant until = null;
        for (Instant[] range : ranges) {
            if (range[0].isAfter(until == null ? now : until)) {
                break;
            }
            if (until == null || range[1].isAfter(until)) {
                until = range[1];
            }
        }
        return Optional.ofNullable(until);
    }

    public Row insert(NewSanction sanction) {
        return jdbc.sql("""
                        INSERT INTO member_sanction (
                            member_id, sanction_type, reason_code, public_reason, internal_memo, decision_id,
                            starts_at, ends_at, admin_account_id, admin_login_id, policy_version
                        )
                        VALUES (
                            :memberId, :type, :reasonCode, :publicReason, :internalMemo, :decisionId,
                            :startsAt, :endsAt, :adminId, :adminLoginId, :policyVersion
                        )
                        RETURNING
                        """ + COLUMNS)
                .param("memberId", sanction.memberId())
                .param("type", sanction.type().name())
                .param("reasonCode", sanction.reasonCode().name())
                .param("publicReason", sanction.publicReason())
                .param("internalMemo", sanction.internalMemo())
                .param("decisionId", sanction.decisionId())
                .param("startsAt", Timestamp.from(sanction.startsAt()))
                .param("endsAt", sanction.endsAt() == null ? null : Timestamp.from(sanction.endsAt()))
                .param("adminId", sanction.adminAccountId())
                .param("adminLoginId", sanction.adminLoginId())
                .param("policyVersion", sanction.policyVersion())
                .query(ROW_MAPPER)
                .single();
    }

    /**
     * 해제 칸을 채운다(BE-026). 아직 해제 안 된 행만 바꾸므로 동시에 해제하면 한 요청만 행을 돌려받는다.
     * 비면 없는 제재이거나 이미 해제된 제재다({@link #exists}로 가른다).
     */
    public Optional<Row> release(Long memberId, Long sanctionId, Instant releasedAt, Long adminId, String reason) {
        return jdbc.sql("""
                        UPDATE member_sanction
                        SET released_at = :releasedAt, released_by_admin_id = :adminId, release_reason = :reason
                        WHERE id = :id AND member_id = :memberId AND released_at IS NULL
                        RETURNING
                        """ + COLUMNS)
                .param("releasedAt", Timestamp.from(releasedAt))
                .param("adminId", adminId)
                .param("reason", reason)
                .param("id", sanctionId)
                .param("memberId", memberId)
                .query(ROW_MAPPER)
                .optional();
    }

    public boolean exists(Long memberId, Long sanctionId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM member_sanction WHERE id = :id AND member_id = :memberId)")
                .param("id", sanctionId)
                .param("memberId", memberId)
                .query(Boolean.class)
                .single();
    }

    public List<Row> findByMember(Long memberId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM member_sanction WHERE member_id = :memberId ORDER BY starts_at DESC, id DESC")
                .param("memberId", memberId)
                .query(ROW_MAPPER)
                .list();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    public record NewSanction(
            Long memberId,
            MemberSanctionType type,
            ContentReportReason reasonCode,
            String publicReason,
            String internalMemo,
            Long decisionId,
            Instant startsAt,
            Instant endsAt,
            Long adminAccountId,
            String adminLoginId,
            String policyVersion
    ) {
    }

    public record Row(
            Long id,
            Long memberId,
            MemberSanctionType type,
            ContentReportReason reasonCode,
            String publicReason,
            String internalMemo,
            Long decisionId,
            Instant startsAt,
            Instant endsAt,
            String adminLoginId,
            Instant releasedAt,
            String releaseReason,
            String policyVersion,
            Instant createdAt
    ) {
    }
}
