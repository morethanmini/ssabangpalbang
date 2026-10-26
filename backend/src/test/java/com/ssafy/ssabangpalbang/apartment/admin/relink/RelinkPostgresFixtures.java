package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.run.BatchMetadataQueryRepository;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestPipelineExecutor;
import com.ssafy.ssabangpalbang.batch.run.RunKeyGenerator;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-226 검수·재연결 Postgres 테스트 공용 도구. 서비스를 Spring 컨텍스트 없이 직접 조립하고(207·238 테스트와 같은 방식),
 * 적재 Job 실행 여부는 {@link JobExplorer} mock으로 정한다. 저장 거래·원문·결손은 160·207과 같은 형식으로 넣는다. 값은 모두 가짜다.
 *
 * <p>아파트는 강남구 개포동(법정동 1168010300)에 만든다. 원문은 {@link TradeNormalizer#payload}와 같은 payload·content_hash다.
 */
final class RelinkPostgresFixtures {

    static final String DISTRICT = "11680";
    static final String GAEPO = "1168010300";
    static final String ADMIN_RUN_KEY = "20261023_001";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final DataSourceTransactionManager transactionManager;

    RelinkPostgresFixtures(DataSource dataSource) {
        this.dataSource = dataSource;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.transactionManager = new DataSourceTransactionManager(dataSource);
    }

    JdbcTemplate jdbc() {
        return jdbcTemplate;
    }

    DataSource dataSource() {
        return dataSource;
    }

    DataSourceTransactionManager transactionManager() {
        return transactionManager;
    }

    // ---------------------------------------------------------------------
    // 조립
    // ---------------------------------------------------------------------

    static JobExplorer idleExplorer() {
        JobExplorer explorer = mock(JobExplorer.class);
        when(explorer.findRunningJobExecutions(anyString())).thenReturn(Set.of());
        return explorer;
    }

    static JobExplorer runningExplorer() {
        JobExplorer explorer = mock(JobExplorer.class);
        JobExecution running = new JobExecution(new JobInstance(1L, "transactionSyncJob"), 77L, new JobParameters());
        when(explorer.findRunningJobExecutions(anyString())).thenReturn(Set.of(running));
        return explorer;
    }

    static IngestJobRunner runner(JobExplorer explorer) {
        return new IngestJobRunner(
                List.of(),
                mock(JobRepository.class),
                explorer,
                mock(BatchMetadataQueryRepository.class),
                mock(RunKeyGenerator.class),
                mock(IngestPipelineExecutor.class)
        );
    }

    TransactionGapReprocessor reprocessor() {
        return new TransactionGapReprocessor(
                new IngestGapRepository(jdbcTemplate),
                new TransactionUpsertRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate),
                new IngestExclusionRuleRepository(jdbcTemplate),
                transactionManager
        );
    }

    TransactionRelinkEngine engine(IngestJobRunner runner, int batchSize) {
        return engine(new TransactionRelinkRepository(jdbcTemplate), runner, batchSize);
    }

    /** {@code relinkRepository}에 spy를 넣어 묶음 실패를 주입할 수 있다. */
    TransactionRelinkEngine engine(TransactionRelinkRepository relinkRepository, IngestJobRunner runner, int batchSize) {
        ApartmentMatchRuleRepository ruleRepository = new ApartmentMatchRuleRepository(jdbcTemplate);
        // D2 삭제 서비스는 엔진의 규칙 트랜잭션(TransactionTemplate) 안에서 불리므로 프록시 없이 같은 트랜잭션에 참여한다.
        ApartmentMatchRuleDeletionService deletionService = new ApartmentMatchRuleDeletionService(
                ruleRepository,
                new TransactionUpsertRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                OBJECT_MAPPER
        );
        return new TransactionRelinkEngine(
                relinkRepository,
                new AdminTransactionGapRepository(jdbcTemplate),
                ruleRepository,
                deletionService,
                new ApartmentMatchSnapshotLoader(jdbcTemplate),
                new IngestExclusionRuleRepository(jdbcTemplate),
                new TransactionUpsertRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                reprocessor(),
                runner,
                transactionManager,
                OBJECT_MAPPER,
                batchSize
        );
    }

    TransactionRelinkHistoryService historyService() {
        return new TransactionRelinkHistoryService(new TransactionRelinkRepository(jdbcTemplate), OBJECT_MAPPER);
    }

    TransactionLinkReviewService reviewService() {
        return new TransactionLinkReviewService(new TransactionLinkRepository(jdbcTemplate));
    }

    TransactionReviewQueryService reviewQueryService() {
        return new TransactionReviewQueryService(
                new TransactionLinkRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate)
        );
    }

    // ---------------------------------------------------------------------
    // 데이터
    // ---------------------------------------------------------------------

    /** 개포동 K-apt 아파트. */
    long apartment(String complexCode, String name, String address, String completionYearMonth) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude,
                    completion_year_month
                ) VALUES (?, ?, ?, ?, '개포동', ?, 127.05, 37.48, ?)
                RETURNING id
                """, Long.class, complexCode, name, address, DISTRICT, GAEPO, completionYearMonth);
    }

    /** 실거래 원문 항목(개포동). {@code floor}로 거래를 구분한다. */
    static AptTradeItem trade(
            String aptNm,
            String aptSeq,
            String aptDong,
            LocalDate dealDate,
            int floor,
            String roadNm,
            String bonbun,
            String buildYear
    ) {
        return new AptTradeItem(
                aptNm, aptSeq, Integer.toString(dealDate.getYear()), Integer.toString(dealDate.getMonthValue()),
                Integer.toString(dealDate.getDayOfMonth()), "250,000", "84.96", Integer.toString(floor), null,
                roadNm, bonbun, roadNm == null ? null : "00000", DISTRICT, "10300", aptDong, null, "개포동",
                "1234", buildYear
        );
    }

    /** 저장 거래 1건(원문 없음). dedup_key는 160과 같은 키다. */
    String storedTransaction(AptTradeItem item, long apartmentId, String matchMethod) {
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(item);
        String dedupKey = normalized.dedupKey();
        String aptDong = item.aptDong() == null ? "" : item.aptDong().trim();
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, exclusive_area, price, floor, dedup_key, apt_seq, apt_dong,
                    match_method, matcher_version
                ) VALUES (?, ?, 84.96, 250000, ?, ?, ?, ?, ?, 'match-v1')
                """,
                apartmentId,
                java.sql.Date.valueOf(LocalDate.of(Integer.parseInt(item.dealYear()), Integer.parseInt(item.dealMonth()),
                        Integer.parseInt(item.dealDay()))),
                Integer.parseInt(item.floor()),
                dedupKey,
                item.aptSeq(),
                aptDong,
                matchMethod
        );
        return dedupKey;
    }

    /** 저장 거래 + 원문(207 이후 수집분). */
    String storedTransactionWithSource(AptTradeItem item, long apartmentId, String matchMethod) {
        String dedupKey = storedTransaction(item, apartmentId, matchMethod);
        source(item);
        return dedupKey;
    }

    /** 원문 1행. 원문 id를 돌려준다. */
    long source(AptTradeItem item) {
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(item);
        TransactionSourceRecord record = TransactionSourceRecord.of(
                TradeNormalizer.payload(item), normalized.dedupKey(), normalized.dedupKey()
        );
        String dealYm = "%04d%02d".formatted(Integer.parseInt(item.dealYear()), Integer.parseInt(item.dealMonth()));
        return jdbcTemplate.queryForObject("""
                INSERT INTO transaction_source_record (
                    content_hash, dedup_key, gap_key, lawd_code, deal_ym, payload, first_seen_run_key, last_seen_run_key
                ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                RETURNING id
                """, Long.class, record.contentHash(), record.dedupKey(), record.gapKey(), DISTRICT, dealYm,
                record.payloadJson(), ADMIN_RUN_KEY, ADMIN_RUN_KEY);
    }

    /** 160 Writer와 같은 payload·gap_key로 PENDING 결손을 넣는다. */
    long pendingGap(AptTradeItem item, String reasonCode) {
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(item);
        return jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, reason_detail, matcher_version)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), ?, '테스트 결손', 'match-v1')
                RETURNING id
                """, Long.class, normalized.dedupKey(), json(item), reasonCode);
    }

    /** 살아 있는 수동 규칙. */
    long rule(String aptSeq, String aptDong, long apartmentId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by)
                VALUES (?, ?, ?, 9)
                RETURNING id
                """, Long.class, aptSeq, aptDong, apartmentId);
    }

    int count(String sql, Object... parameters) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }

    List<Map<String, Object>> transactions(String aptSeq) {
        return jdbcTemplate.queryForList("""
                SELECT id, dedup_key, apartment_id, deal_date, apt_dong, match_method, matcher_version
                FROM apartment_transaction
                WHERE apt_seq = ?
                ORDER BY id
                """, aptSeq);
    }

    Map<String, Object> history(long historyId) {
        return jdbcTemplate.queryForMap("SELECT * FROM transaction_relink_history WHERE id = ?", historyId);
    }

    void cleanup(String prefix) {
        jdbcTemplate.update("DELETE FROM transaction_relink_item");
        jdbcTemplate.update("DELETE FROM transaction_relink_history");
        jdbcTemplate.update("DELETE FROM transaction_link_review");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM ingest_exclusion_rule");
        jdbcTemplate.update("DELETE FROM transaction_source_record");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE ?", prefix + "%");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE ?", prefix + "%");
    }

    static String json(AptTradeItem item) {
        try {
            return OBJECT_MAPPER.writeValueAsString(new TreeMap<>(TradeNormalizer.payload(item)));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
