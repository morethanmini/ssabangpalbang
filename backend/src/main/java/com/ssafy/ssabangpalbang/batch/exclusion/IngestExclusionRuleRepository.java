package com.ssafy.ssabangpalbang.batch.exclusion;

import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot.ActiveRule;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * 결손 제외 규칙({@code ingest_exclusion_rule}, S15P31F104-207) JDBC 접근. 쓰기는 호출자 트랜잭션 안에서 한다.
 * 살아 있는 규칙(deleted_at IS NULL)끼리 같은 대상은 부분 UNIQUE 인덱스 2개가 막는다.
 */
@Repository
@RequiredArgsConstructor
public class IngestExclusionRuleRepository {

    private static final Logger log = LoggerFactory.getLogger(IngestExclusionRuleRepository.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String SELECT = """
            SELECT id, scope, gap_key, apt_seq, apt_dong, reason, created_by, created_at, deleted_at, deleted_by
            FROM ingest_exclusion_rule
            """;

    private static final RowMapper<RuleRow> ROW_MAPPER = (resultSet, rowNumber) -> new RuleRow(
            resultSet.getLong("id"),
            target(resultSet),
            resultSet.getString("reason"),
            resultSet.getString("created_by"),
            seoul(resultSet.getObject("created_at", OffsetDateTime.class)),
            seoul(resultSet.getObject("deleted_at", OffsetDateTime.class)),
            resultSet.getString("deleted_by")
    );

    private final JdbcTemplate jdbcTemplate;

    /** 살아 있는 규칙으로 판정 스냅샷을 만든다(조회 1회). */
    public IngestExclusionSnapshot loadSnapshot() {
        List<ActiveRule> rules = jdbcTemplate.query("""
                        SELECT id, scope, gap_key, apt_seq, apt_dong
                        FROM ingest_exclusion_rule
                        WHERE deleted_at IS NULL
                        """,
                (resultSet, rowNumber) -> new ActiveRule(resultSet.getLong("id"), target(resultSet))
        );
        IngestExclusionSnapshot snapshot = IngestExclusionSnapshot.of(rules);
        log.info("[batch-exclusion] 제외 규칙 스냅샷 생성: 살아 있는 규칙 {}건", rules.size());
        return snapshot;
    }

    /**
     * 규칙을 만든다. 같은 대상의 살아 있는 규칙이 이미 있으면(동시 생성 포함) 아무것도 하지 않고 빈 값이다.
     *
     * @param createdBy {@code ADMIN:{memberId}}
     */
    public Optional<Long> insert(IngestExclusionTarget target, String reason, String createdBy) {
        List<Long> ids = jdbcTemplate.queryForList("""
                        INSERT INTO ingest_exclusion_rule (scope, gap_key, apt_seq, apt_dong, reason, created_by, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, now())
                        ON CONFLICT DO NOTHING
                        RETURNING id
                        """, Long.class,
                target.scope().name(), target.gapKey(), target.aptSeq(), target.aptDong(), reason, createdBy
        );
        return ids.stream().findFirst();
    }

    /** 같은 대상의 살아 있는 규칙을 잠그고 읽는다. 없으면 빈 값. */
    public Optional<RuleRow> lockActive(IngestExclusionTarget target) {
        if (target.scope() == IngestExclusionScope.TRANSACTION) {
            return jdbcTemplate.query(SELECT + """
                    WHERE scope = 'TRANSACTION' AND deleted_at IS NULL AND gap_key = ?
                    FOR UPDATE
                    """, ROW_MAPPER, target.gapKey()).stream().findFirst();
        }
        return jdbcTemplate.query(SELECT + """
                WHERE scope = 'COMPLEX' AND deleted_at IS NULL AND apt_seq = ? AND apt_dong = ?
                FOR UPDATE
                """, ROW_MAPPER, target.aptSeq(), target.aptDong()).stream().findFirst();
    }

    public Optional<RuleRow> lockById(long id) {
        return jdbcTemplate.query(SELECT + """
                WHERE id = ?
                FOR UPDATE
                """, ROW_MAPPER, id).stream().findFirst();
    }

    public Optional<RuleRow> findById(long id) {
        return jdbcTemplate.query(SELECT + "WHERE id = ?\n", ROW_MAPPER, id).stream().findFirst();
    }

    /** 살아 있는 규칙을 소프트 삭제한다. 바꾼 행 수(0 또는 1). */
    public int softDelete(long id, String deletedBy) {
        return jdbcTemplate.update("""
                UPDATE ingest_exclusion_rule
                SET deleted_at = now(),
                    deleted_by = ?
                WHERE id = ? AND deleted_at IS NULL
                """, deletedBy, id);
    }

    /** 규칙 목록. 최근 생성순. */
    public List<RuleRow> findAll(boolean includeDeleted) {
        return jdbcTemplate.query(SELECT
                + (includeDeleted ? "" : "WHERE deleted_at IS NULL\n")
                + "ORDER BY created_at DESC, id DESC\n", ROW_MAPPER);
    }

    /**
     * 대상 범위에 이미 저장된 실거래 수. 거래 키는 {@code dedup_key}가 같은 행, 단지는 {@code apt_seq}(+동)이 같은 행이다.
     * 0보다 크면 제외 규칙을 만들지 않는다(기존 거래 변경은 S15P31F104-226).
     */
    public int countStoredTransactions(IngestExclusionTarget target) {
        Integer count;
        if (target.scope() == IngestExclusionScope.TRANSACTION) {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM apartment_transaction WHERE dedup_key = ?", Integer.class, target.gapKey()
            );
        } else if (target.aptDong().isEmpty()) {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ?", Integer.class, target.aptSeq()
            );
        } else {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ? AND apt_dong = ?", Integer.class,
                    target.aptSeq(), target.aptDong()
            );
        }
        return count == null ? 0 : count;
    }

    private static IngestExclusionTarget target(ResultSet resultSet) throws SQLException {
        IngestExclusionScope scope = IngestExclusionScope.valueOf(resultSet.getString("scope"));
        return scope == IngestExclusionScope.TRANSACTION
                ? IngestExclusionTarget.transaction(resultSet.getString("gap_key"))
                : IngestExclusionTarget.complex(resultSet.getString("apt_seq"), resultSet.getString("apt_dong"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /** 규칙 1행. 시각은 Asia/Seoul 오프셋이다. */
    public record RuleRow(
            long id,
            IngestExclusionTarget target,
            String reason,
            String createdBy,
            OffsetDateTime createdAt,
            OffsetDateTime deletedAt,
            String deletedBy
    ) {

        public boolean deleted() {
            return deletedAt != null;
        }
    }
}
