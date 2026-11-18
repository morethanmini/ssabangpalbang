package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionService;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.run.BatchMetadataQueryRepository;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestPipelineExecutor;
import com.ssafy.ssabangpalbang.batch.run.RunKeyGenerator;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-207 관리자 실거래 Postgres 테스트 공용 도구. 서비스를 Spring 컨텍스트 없이 직접 조립하고(238 병합 테스트와 같은 방식),
 * 적재 Job 실행 여부는 {@link JobExplorer} mock으로 정한다. 결손은 160 Writer와 같은 payload·gap_key로 넣는다. 값은 모두 가짜다.
 */
final class AdminTransactionPostgresFixtures {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    AdminTransactionPostgresFixtures(DataSource dataSource) {
        this.dataSource = dataSource;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    JdbcTemplate jdbc() {
        return jdbcTemplate;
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

    DataSourceTransactionManager transactionManager() {
        return new DataSourceTransactionManager(dataSource);
    }

    AdminIngestOperations operations(JobExplorer explorer) {
        IngestGapRepository gapRepository = new IngestGapRepository(jdbcTemplate);
        TransactionGapReprocessor reprocessor = new TransactionGapReprocessor(
                gapRepository,
                new TransactionUpsertRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate),
                new IngestExclusionRuleRepository(jdbcTemplate),
                transactionManager()
        );
        return new AdminIngestOperations(runner(explorer), reprocessor);
    }

    AdminMatchRuleService matchRuleService(JobExplorer explorer) {
        ApartmentMatchRuleRepository ruleRepository = new ApartmentMatchRuleRepository(jdbcTemplate);
        ApartmentMatchRuleDeletionService deletionService = new ApartmentMatchRuleDeletionService(
                ruleRepository,
                new TransactionUpsertRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                OBJECT_MAPPER
        );
        return new AdminMatchRuleService(
                new AdminTransactionGapRepository(jdbcTemplate),
                new IngestExclusionRuleRepository(jdbcTemplate),
                ruleRepository,
                transactional(ApartmentMatchRuleDeletionService.class, deletionService),
                operations(explorer),
                transactionManager()
        );
    }

    AdminExclusionService exclusionService(JobExplorer explorer) {
        IngestExclusionService exclusionService = new IngestExclusionService(
                new IngestExclusionRuleRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                new TransactionSourceRepository(jdbcTemplate)
        );
        return new AdminExclusionService(
                transactional(IngestExclusionService.class, exclusionService),
                new IngestExclusionRuleRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                new AdminTransactionGapRepository(jdbcTemplate),
                operations(explorer)
        );
    }

    AdminTransactionGapQueryService queryService() {
        return new AdminTransactionGapQueryService(
                new AdminTransactionGapRepository(jdbcTemplate),
                new TransactionSourceRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate)
        );
    }

    /**
     * {@code @Transactional} 서비스(D2 규칙 삭제·제외 규칙)는 Spring 프록시 없이 만들면 트랜잭션이 없다. 호출마다
     * {@link TransactionTemplate}로 감싸 원본에 위임하는 mock을 만든다(구체 클래스라 JDK 프록시를 쓸 수 없다).
     */
    private <T> T transactional(Class<T> type, T target) {
        TransactionTemplate template = new TransactionTemplate(transactionManager());
        return mock(type, invocation -> template.execute(status -> {
            try {
                return invocation.getMethod().invoke(target, invocation.getArguments());
            } catch (InvocationTargetException exception) {
                if (exception.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException(exception.getCause());
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException(exception);
            }
        }));
    }

    // ---------------------------------------------------------------------
    // 데이터
    // ---------------------------------------------------------------------

    long apartment(String complexCode, String name) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude)
                VALUES (?, ?, ?, '11680', '역삼동', '1168010100', 127.03, 37.50)
                RETURNING id
                """, Long.class, complexCode, name, "서울특별시 강남구 " + complexCode + "로 1");
    }

    /** 미매칭 실거래(어떤 아파트와도 도로명·이름이 맞지 않음). */
    static AptTradeItem trade(String aptSeq, String aptDong, int month, int floor) {
        return new AptTradeItem(
                "미등록" + aptSeq, aptSeq, "2026", Integer.toString(month), "15", "100,000", "84.9612",
                Integer.toString(floor), null, "없는길" + aptSeq, "00001", "00000", "11680", "10100", aptDong,
                null, "역삼동", "77-" + floor, "1999"
        );
    }

    /** 160 Writer와 같은 payload·gap_key로 PENDING 결손을 넣는다. */
    long pendingGap(AptTradeItem item, String reasonCode, String reasonDetail) {
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(item);
        return jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, reason_detail, matcher_version)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), ?, ?, 'match-v1')
                RETURNING id
                """, Long.class, normalized.dedupKey(), json(item), reasonCode, reasonDetail);
    }

    long pendingGap(AptTradeItem item) {
        return pendingGap(item, "APARTMENT_NOT_FOUND", "모든 단계에서 단지를 찾지 못했습니다. keys=[rule=x, road=y]");
    }

    /** aptSeq로 이미 저장된 거래(자동 매칭 가정). */
    void storedTransaction(String aptSeq, String aptDong, int floor, long apartmentId) {
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, exclusive_area, price, floor, dedup_key, apt_seq, apt_dong,
                    match_method, matcher_version
                ) VALUES (?, DATE '2026-07-15', 84.96, 100000, ?, ?, ?, ?, 'ROAD_ADDRESS', 'match-v1')
                """, apartmentId, floor, aptSeq + "|2026-07-15|84.96|" + floor + "|" + aptDong, aptSeq, aptDong);
    }

    void cleanup(String prefix) {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM ingest_exclusion_rule");
        jdbcTemplate.update("DELETE FROM transaction_source_record");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE ?", prefix + "%");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE ?", prefix + "%");
    }

    int count(String sql, Object... parameters) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }

    static String json(AptTradeItem item) {
        try {
            return OBJECT_MAPPER.writeValueAsString(new TreeMap<>(TradeNormalizer.payload(item)));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
