package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkJudge.Detach;
import com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkJudge.Judgement;
import com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkJudge.Link;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.HistoryRow;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.ItemInsert;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.LatestSource;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.LinkUpdate;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.PendingGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.ScopeTransaction;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkItemResult;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkOperation;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkStatus;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminIngestOperations;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminMatchRuleService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestDataType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.PendingGap;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService.RuleDeletionResult;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository.AttachedTransaction;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunningException;
import com.ssafy.ssabangpalbang.batch.support.SqlStates;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * 저장 실거래 재연결 엔진(S15P31F104-226, ADMIN-BE-003). 규칙 적용·수정·해제와 재판정, 배포 시 {@code NAME_PARTIAL} 전환이 모두
 * 이 실행 경로를 쓴다.
 *
 * <ol>
 *   <li><b>규칙 변경</b>(한 트랜잭션): 적용은 규칙 저장, 수정은 옛 규칙 소프트 삭제 + 새 규칙(지운 규칙은 옛 아파트로의 자동 매칭 금지
 *       표시, D2), 해제는 D2 {@link ApartmentMatchRuleDeletionService}(붙어 있던 거래를 떼어내 PENDING 결손, 원문이 있으면 결손
 *       payload를 원문으로 바꿔 다른 후보를 찾을 수 있게 한다). 이력의 {@code rule_changed}를 같은 트랜잭션에서 기록한다.</li>
 *   <li><b>범위 안 저장 거래 재판정</b>({@value #DEFAULT_BATCH_SIZE}건 묶음 = 트랜잭션 1개, id 오름차순): 현재 스냅샷으로
 *       {@link RelinkJudge} 판정 → 아파트·매칭 방식·버전 갱신, 매칭 실패면 행 삭제 + PENDING 결손(D2와 같음), 원문이 없어 판정할 수
 *       없으면 그대로 두고 {@code SKIPPED_NO_SOURCE}. 항목·진행 위치({@code last_transaction_id})·건수를 같은 트랜잭션에서 기록한다.</li>
 *   <li><b>범위 안 PENDING 결손 복구</b>: 161 {@link TransactionGapReprocessor}({@code byGapIds}).</li>
 * </ol>
 *
 * <p>묶음이 실패하면 그 묶음만 롤백하고 멈춘다. 무엇이든 커밋했으면 {@code PARTIAL}, 아니면 {@code FAILED}다. 재시도는 같은 이력의
 * 진행 위치부터 이어서 맞춘다(재판정은 "현재 규칙·매처의 결과로 맞추기"라 다시 돌려도 이미 맞춰진 거래는 {@code UNCHANGED}다).
 * 규칙만 바뀌고 거래 갱신·결손 복구가 끝나지 않았으면 {@code SUCCEEDED}가 될 수 없다(V72 CHECK).
 *
 * <p>모든 실행·재시도는 162 {@link IngestJobRunner#runExclusive} 잠금 안에서 한다. 적재 Job·결손 재처리 Step(Job의 마지막 Step)·다른
 * 관리자 변경(207 규칙·제외, 238 병합, 다른 재연결)이 실행 중이면 {@code 409 RELINK_INGEST_RUNNING}이고 아무것도 바꾸지 않는다.
 * TransactionSyncJob은 시작 때 만든 스냅샷으로 끝까지 수집하므로, 실행 중에 연결을 바꾸면 옛 스냅샷이 그 연결을 덮을 수 있다.
 */
@Service
public class TransactionRelinkEngine {

    public static final int DEFAULT_BATCH_SIZE = 500;

    private static final Logger log = LoggerFactory.getLogger(TransactionRelinkEngine.class);
    private static final int MAX_ERROR_LENGTH = 200;
    private static final String CONVERSION_NO_SOURCE_DETAIL =
            "배포 시 부분일치 전환: 원문이 없어 저장돼 있던 행 값으로 결손을 만들었습니다(이전 match_method=NAME_PARTIAL).";
    private static final String RELEASE_NO_SOURCE_DETAIL =
            "수동 매칭 규칙 해제로 단지 연결을 해제했습니다(원문 없음).";

    private final TransactionRelinkRepository relinkRepository;
    private final AdminTransactionGapRepository adminRepository;
    private final ApartmentMatchRuleRepository ruleRepository;
    private final ApartmentMatchRuleDeletionService deletionService;
    private final ApartmentMatchSnapshotLoader snapshotLoader;
    private final IngestExclusionRuleRepository exclusionRuleRepository;
    private final TransactionUpsertRepository upsertRepository;
    private final IngestGapRepository gapRepository;
    private final TransactionGapReprocessor reprocessor;
    private final IngestJobRunner ingestJobRunner;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final int batchSize;

    @Autowired
    public TransactionRelinkEngine(
            TransactionRelinkRepository relinkRepository,
            AdminTransactionGapRepository adminRepository,
            ApartmentMatchRuleRepository ruleRepository,
            ApartmentMatchRuleDeletionService deletionService,
            ApartmentMatchSnapshotLoader snapshotLoader,
            IngestExclusionRuleRepository exclusionRuleRepository,
            TransactionUpsertRepository upsertRepository,
            IngestGapRepository gapRepository,
            TransactionGapReprocessor reprocessor,
            IngestJobRunner ingestJobRunner,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this(relinkRepository, adminRepository, ruleRepository, deletionService, snapshotLoader, exclusionRuleRepository,
                upsertRepository, gapRepository, reprocessor, ingestJobRunner, transactionManager, objectMapper,
                DEFAULT_BATCH_SIZE);
    }

    /** 묶음 크기를 정해 만든다(테스트용). */
    TransactionRelinkEngine(
            TransactionRelinkRepository relinkRepository,
            AdminTransactionGapRepository adminRepository,
            ApartmentMatchRuleRepository ruleRepository,
            ApartmentMatchRuleDeletionService deletionService,
            ApartmentMatchSnapshotLoader snapshotLoader,
            IngestExclusionRuleRepository exclusionRuleRepository,
            TransactionUpsertRepository upsertRepository,
            IngestGapRepository gapRepository,
            TransactionGapReprocessor reprocessor,
            IngestJobRunner ingestJobRunner,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper,
            int batchSize
    ) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize는 1 이상이어야 합니다.");
        }
        this.relinkRepository = Objects.requireNonNull(relinkRepository);
        this.adminRepository = Objects.requireNonNull(adminRepository);
        this.ruleRepository = Objects.requireNonNull(ruleRepository);
        this.deletionService = Objects.requireNonNull(deletionService);
        this.snapshotLoader = Objects.requireNonNull(snapshotLoader);
        this.exclusionRuleRepository = Objects.requireNonNull(exclusionRuleRepository);
        this.upsertRepository = Objects.requireNonNull(upsertRepository);
        this.gapRepository = Objects.requireNonNull(gapRepository);
        this.reprocessor = Objects.requireNonNull(reprocessor);
        this.ingestJobRunner = Objects.requireNonNull(ingestJobRunner);
        this.transactionTemplate = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.objectMapper = Objects.requireNonNull(objectMapper);
        this.batchSize = batchSize;
    }

    // =====================================================================
    // 미리보기
    // =====================================================================

    /**
     * 데이터를 바꾸지 않고 잠그지도 않는다. 실행과 같은 검사(404·400·409 규칙 충돌)를 한다.
     */
    public RelinkPreviewResponse preview(RelinkRequest request) {
        return preview(RelinkCommand.of(request));
    }

    /** 배포 시 {@code NAME_PARTIAL} 전환 미리보기. */
    public RelinkPreviewResponse previewNamePartialConversion() {
        return preview(RelinkCommand.namePartialConversion("미리보기"));
    }

    private RelinkPreviewResponse preview(RelinkCommand command) {
        Prepared prepared = prepare(command);
        ApartmentMatcher matcher = new ApartmentMatcher(
                snapshotLoader.load(rules -> hypotheticalRules(rules, command, prepared))
        );

        int total = 0;
        int unchanged = 0;
        int detached = 0;
        int skippedNoSource = 0;
        int ruleDetach = 0;
        Map<ChangeKey, Integer> changes = new LinkedHashMap<>();
        Map<String, Integer> detachReasons = new TreeMap<>();
        long afterId = 0;
        while (true) {
            List<ScopeTransaction> rows = relinkRepository.findScopeTransactions(command, afterId, batchSize, false);
            if (rows.isEmpty()) {
                break;
            }
            Map<String, LatestSource> sources = relinkRepository.findLatestSources(
                    rows.stream().map(ScopeTransaction::dedupKey).toList()
            );
            for (ScopeTransaction row : rows) {
                total++;
                boolean losesRule = losesReleasedRule(command, prepared, matcher, row);
                if (losesRule) {
                    ruleDetach++;
                }
                Judgement judgement = judge(command, matcher, row, sources.get(row.dedupKey()), losesRule);
                if (judgement instanceof Link link) {
                    if (link.apartmentId() == row.apartmentId()) {
                        unchanged++;
                    } else {
                        changes.merge(new ChangeKey(row.apartmentId(), link.apartmentId()), 1, Integer::sum);
                    }
                } else if (judgement instanceof Detach detach) {
                    detached++;
                    detachReasons.merge(detach.reason().name(), 1, Integer::sum);
                } else {
                    skippedNoSource++;
                }
            }
            afterId = rows.get(rows.size() - 1).id();
            if (rows.size() < batchSize) {
                break;
            }
        }

        return new RelinkPreviewResponse(
                command.operation().name(),
                command.aptSeq(),
                command.aptDong(),
                command.fromYm(),
                command.toYm(),
                total,
                changes.entrySet().stream()
                        .sorted(Map.Entry.<ChangeKey, Integer>comparingByValue(Comparator.reverseOrder())
                                .thenComparing(entry -> entry.getKey().from())
                                .thenComparing(entry -> entry.getKey().to()))
                        .map(entry -> new RelinkPreviewResponse.Change(
                                entry.getKey().from(), entry.getKey().to(), entry.getValue()
                        ))
                        .toList(),
                unchanged,
                detached,
                detachReasons,
                pendingRecoverable(command, matcher),
                skippedNoSource,
                ruleDetach,
                prepared.ruleId(),
                ingestJobRunner.isIngestActive()
        );
    }

    /** 범위 안 PENDING 결손 중 이 스냅샷으로 저장될 수 (161 재처리와 같은 Processor·제외 판정). */
    private int pendingRecoverable(RelinkCommand command, ApartmentMatcher matcher) {
        List<PendingGapRow> gaps = relinkRepository.findPendingGapsInScope(command);
        if (gaps.isEmpty()) {
            return 0;
        }
        IngestExclusionSnapshot exclusions = exclusionRuleRepository.loadSnapshot();
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher, exclusions);
        int recoverable = 0;
        for (PendingGapRow gap : gaps) {
            if (exclusions.matchGapKey(gap.gapKey()) != null) {
                continue;
            }
            AptTradeItem item;
            try {
                item = TradePayloadReader.read(gap.payloadJson());
            } catch (IllegalArgumentException exception) {
                continue;
            }
            if (processor.process(item) instanceof TransactionSyncItem.Upsert) {
                recoverable++;
            }
        }
        return recoverable;
    }

    /** 미리보기용 규칙 목록: 실행이 커밋할 규칙 변경을 반영한다(DB는 바꾸지 않는다). */
    private static List<MatchRuleRow> hypotheticalRules(List<MatchRuleRow> rules, RelinkCommand command, Prepared prepared) {
        if (!command.operation().changesRule()) {
            return rules;
        }
        List<MatchRuleRow> result = new ArrayList<>();
        for (MatchRuleRow rule : rules) {
            boolean sameKeyLive = !rule.deleted()
                    && rule.aptSeq().trim().equals(command.aptSeq())
                    && rule.aptDong().trim().equals(command.aptDong());
            if (!sameKeyLive) {
                result.add(rule);
                continue;
            }
            // 같은 키의 살아 있는 규칙: 수정·해제는 지운 규칙(자동 매칭 금지 표시)이 되고, 적용은 같은 아파트 규칙만 있을 수 있다.
            if (command.operation() == RelinkOperation.RULE_APPLY) {
                result.add(rule);
            } else if (command.operation() == RelinkOperation.RULE_RELEASE
                    || rule.apartmentId() != command.apartmentId()) {
                result.add(new MatchRuleRow(rule.aptSeq(), rule.aptDong(), rule.apartmentId(), true));
            } else {
                result.add(rule);
            }
        }
        if (command.operation() == RelinkOperation.RULE_APPLY && prepared.ruleId() == null
                || command.operation() == RelinkOperation.RULE_UPDATE) {
            result.add(new MatchRuleRow(command.aptSeq(), command.aptDong(), command.apartmentId()));
        }
        return result;
    }

    // =====================================================================
    // 실행·재시도
    // =====================================================================

    /**
     * @param memberId 인증된 관리자의 관리자 계정 id(BE-071) → {@code ADMIN:{id}}. 규칙 {@code created_by}, 결손 처리자, 이력 요청자
     * @throws BusinessException 400 범위·목표, 404 아파트·규칙 없음, 409 규칙 충돌·적재/다른 변경 실행 중
     */
    public RelinkResultResponse execute(RelinkRequest request, Long memberId) {
        return start(RelinkCommand.of(request), memberId);
    }

    /** 배포 시 {@code NAME_PARTIAL} 저장 거래 전환을 실행한다(운영 절차, docs/BATCH_INGEST.md 16절). */
    public RelinkResultResponse executeNamePartialConversion(String reason, Long memberId) {
        return start(RelinkCommand.namePartialConversion(reason), memberId);
    }

    private RelinkResultResponse start(RelinkCommand command, Long memberId) {
        String actor = AdminIngestOperations.actor(memberId);
        return exclusive("relink-" + command.operation().name().toLowerCase(), () -> {
            Prepared prepared = prepare(command);
            long historyId = relinkRepository.insertHistory(
                    command, json(command.scopeJson()), json(command.targetJson()), actor
            );
            log.info("[admin-relink] 시작 · historyId={} · operation={} · aptSeq={} · aptDong={} · fromYm={} · toYm={} · "
                            + "ruleId={} · actor={}",
                    historyId, command.operation(), command.aptSeq(), command.aptDong(), command.fromYm(),
                    command.toYm(), prepared.ruleId(), actor);
            return run(historyId, actor, memberId);
        });
    }

    /**
     * 같은 이력을 이어서 실행한다. {@code SUCCEEDED}는 409. {@code RUNNING}은 이 잠금을 잡았다는 것 자체가 그 실행이 끝났다는
     * 뜻이라(서버 중단 등으로 남은 상태, 배치 인스턴스 1개 전제. 기동 시 정리가 FAILED로 바꾸므로 보통 남지 않는다) 이어서 실행한다.
     *
     * <p>이어서 실행하기 전에 목표가 아직 유효한지 본다({@link #retryTargetProblem}). 그 사이 규칙이 지워졌거나 다른 아파트로
     * 바뀌었거나(207 삭제·226 수정·238 병합) 목표 아파트가 없어졌으면, 지금 규칙으로 남은 거래를 맞추면 요청과 다른 결과가 되므로
     * 이력을 {@code FAILED}({@code last_error=RELINK_TARGET_INVALID:…})로 끝내고 409 {@code RELINK_TARGET_INVALID}다.
     *
     * @throws BusinessException 404 이력 없음, 409 완료된 이력·목표 무효·적재/다른 변경 실행 중
     */
    public RelinkResultResponse retry(long historyId, Long memberId) {
        String actor = AdminIngestOperations.actor(memberId);
        return exclusive("relink-retry", () -> {
            HistoryRow history = relinkRepository.findHistory(historyId)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.RELINK_HISTORY_NOT_FOUND, Map.of("historyId", historyId)
                    ));
            if (history.status() == RelinkStatus.SUCCEEDED) {
                throw notRetryable(historyId);
            }
            Optional<TargetProblem> problem = retryTargetProblem(history, commandOf(history));
            if (problem.isPresent()) {
                String error = "RELINK_TARGET_INVALID:" + problem.get().cause();
                relinkRepository.finish(historyId, RelinkStatus.FAILED, null,
                        error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH));
                log.warn("[admin-relink] 재시도 거절, 목표가 유효하지 않아 FAILED로 끝냄 · historyId={} · 원인={} · actor={}",
                        historyId, problem.get().cause(), actor);
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("historyId", historyId);
                data.put("cause", problem.get().cause());
                data.put("reason", problem.get().reason());
                throw new BusinessException(ErrorCode.RELINK_TARGET_INVALID, data);
            }
            if (relinkRepository.markRetrying(historyId) == 0) {
                throw notRetryable(historyId);
            }
            log.info("[admin-relink] 재시도 · historyId={} · 이전 상태={} · actor={}", historyId, history.status(), actor);
            return run(historyId, actor, memberId);
        });
    }

    /**
     * 재시도 목표 검사(잠금 안, 바꾸지 않음). 문제가 없으면 빈 값.
     *
     * <ul>
     *   <li>규칙을 아직 바꾸지 않은 적용·수정·해제: 실행 전 검사({@link #prepare})를 다시 한다(아파트·규칙 없음, 이미 해제됨, 같은 키
     *       다른 아파트 규칙).</li>
     *   <li>규칙을 바꾼 적용·수정: 만든 규칙({@code rule_id})이 살아 있고 목표 아파트를 가리키며 그 아파트가 있어야 한다.</li>
     *   <li>규칙을 바꾼 해제, 재판정, 배포 시 전환: 고정된 목표가 없어 검사하지 않는다(현재 규칙·매처로 맞춘다).</li>
     * </ul>
     */
    private Optional<TargetProblem> retryTargetProblem(HistoryRow history, RelinkCommand command) {
        if (!command.operation().changesRule()) {
            return Optional.empty();
        }
        if (!history.ruleChanged()) {
            try {
                prepare(command);
                return Optional.empty();
            } catch (BusinessException exception) {
                return Optional.of(new TargetProblem(exception.getErrorCode().getCode(),
                        "실행 전 검사를 통과하지 못했습니다: " + exception.getErrorCode().getMessage()));
            }
        }
        if (command.operation() == RelinkOperation.RULE_RELEASE) {
            return Optional.empty();
        }
        Long ruleId = history.ruleId();
        Optional<ApartmentMatchRuleRepository.RuleRow> rule = ruleId == null ? Optional.empty() : ruleRepository.findById(ruleId);
        if (rule.isEmpty() || rule.get().deleted()) {
            return Optional.of(new TargetProblem("RULE_DELETED",
                    "이 재연결이 만든 수동 규칙(ruleId=" + ruleId + ")이 지워졌습니다."));
        }
        if (command.apartmentId() == null || rule.get().apartmentId() != command.apartmentId()) {
            return Optional.of(new TargetProblem("RULE_TARGET_CHANGED",
                    "수동 규칙(ruleId=" + ruleId + ")이 다른 아파트(" + rule.get().apartmentId() + ")를 가리킵니다."));
        }
        if (adminRepository.findApartmentName(command.apartmentId()).isEmpty()) {
            return Optional.of(new TargetProblem("APARTMENT_NOT_FOUND",
                    "목표 아파트(apartmentId=" + command.apartmentId() + ")가 없습니다(병합·삭제)."));
        }
        return Optional.empty();
    }

    private static BusinessException notRetryable(long historyId) {
        return new BusinessException(ErrorCode.RELINK_HISTORY_NOT_RETRYABLE, Map.of(
                "historyId", historyId, "status", RelinkStatus.SUCCEEDED.name()
        ));
    }

    private RelinkResultResponse run(long historyId, String actor, Long memberId) {
        HistoryRow history = relinkRepository.findHistory(historyId)
                .orElseThrow(() -> new IllegalStateException("재연결 이력이 없습니다 · historyId=" + historyId));
        RelinkCommand command = commandOf(history);
        RelinkCounts counts = counts(history.countsJson());
        Long ruleId = history.ruleId();
        boolean committed = history.ruleChanged() || history.lastTransactionId() > 0 || history.transactionsDone();

        // 1. 규칙 변경
        if (command.operation().changesRule() && !history.ruleChanged()) {
            RuleOutcome outcome;
            RelinkCounts before = counts;
            try {
                outcome = transactionTemplate.execute(status -> changeRule(historyId, command, actor, memberId, before));
            } catch (BusinessException exception) {
                finishFailure(historyId, command, committed, exception, counts, ruleId);
                throw exception;
            } catch (RuntimeException exception) {
                return finishFailure(historyId, command, committed, exception, counts, ruleId);
            }
            if (outcome == null) {
                throw new IllegalStateException("규칙 변경 트랜잭션이 결과를 돌려주지 않았습니다.");
            }
            ruleId = outcome.ruleId();
            counts = outcome.counts();
            committed = true;
        }

        // 2. 범위 안 저장 거래 재판정
        if (!history.transactionsDone()) {
            ApartmentMatcher matcher;
            try {
                matcher = new ApartmentMatcher(snapshotLoader.load());
            } catch (RuntimeException exception) {
                return finishFailure(historyId, command, committed, exception, counts, ruleId);
            }
            long afterId = history.lastTransactionId();
            while (true) {
                BatchOutcome batch;
                long from = afterId;
                RelinkCounts before = counts;
                try {
                    batch = transactionTemplate.execute(status -> processBatch(historyId, command, matcher, from, before));
                } catch (RuntimeException exception) {
                    return finishFailure(historyId, command, committed, exception, counts, ruleId);
                }
                if (batch == null || batch.size() == 0) {
                    break;
                }
                committed = true;
                counts = batch.counts();
                afterId = batch.lastId();
                if (batch.size() < batchSize) {
                    break;
                }
            }
            relinkRepository.markTransactionsDone(historyId);
        }

        // 3. 범위 안 PENDING 결손 복구(161). 재처리는 묶음마다 자기 트랜잭션(REQUIRES_NEW)을 쓴다.
        if (!history.recoveryDone()) {
            ReprocessResult result;
            List<RelinkCounts.RecoveredTo> recoveredTo;
            try {
                List<Long> gapIds = relinkRepository.findPendingGapsInScope(command).stream()
                        .map(PendingGapRow::id)
                        .toList();
                result = gapIds.isEmpty()
                        ? ReprocessResult.EMPTY
                        : reprocessor.reprocess(ReprocessScope.byGapIds(gapIds), actor);
                recoveredTo = relinkRepository.countRecoveredDetached(historyId);
            } catch (RuntimeException exception) {
                return finishFailure(historyId, command, committed, exception, counts, ruleId);
            }
            counts = counts.withRecovery(RelinkCounts.Recovery.of(result)).withRecoveredTo(recoveredTo);
            if (result.hasError()) {
                RelinkStatus status = committed || result.resolved() > 0 ? RelinkStatus.PARTIAL : RelinkStatus.FAILED;
                relinkRepository.finish(historyId, status, json(counts), "GAP_REPROCESS_FAILED");
                log.error("[admin-relink] 결손 복구 실패로 멈춤 · historyId={} · status={} · 복구 {}/{}",
                        historyId, status, result.resolved(), result.targeted());
                return new RelinkResultResponse(historyId, command.operation().name(), status.name(), counts, ruleId);
            }
            relinkRepository.markRecoveryDone(historyId, json(counts));
        }

        relinkRepository.finish(historyId, RelinkStatus.SUCCEEDED, json(counts), null);
        log.info("[admin-relink] 완료 · historyId={} · operation={} · 판정 {} · 이동 {} · 유지 {} · 결손 {} · 원문 없음 {} · "
                        + "규칙 해제로 분리 {} · 결손 복구 {}",
                historyId, command.operation(), counts.scanned(), counts.relinked(), counts.unchanged(), counts.detached(),
                counts.skippedNoSource(), counts.ruleDetached(),
                counts.recovery() == null ? 0 : counts.recovery().resolved());
        return new RelinkResultResponse(historyId, command.operation().name(), RelinkStatus.SUCCEEDED.name(), counts, ruleId);
    }

    /** 규칙 변경(호출자 트랜잭션 안). 이력의 {@code rule_changed}·{@code rule_id}·건수를 같은 트랜잭션에서 기록한다. */
    private RuleOutcome changeRule(long historyId, RelinkCommand command, String actor, Long memberId, RelinkCounts counts) {
        Long ruleId;
        RelinkCounts result = counts;
        switch (command.operation()) {
            case RULE_APPLY -> ruleId = applyRule(command, memberId);
            case RULE_UPDATE -> ruleId = updateRule(command, memberId);
            case RULE_RELEASE -> {
                int detached = releaseRule(historyId, command, actor);
                ruleId = command.ruleId();
                result = counts.withRuleDetached(detached);
            }
            default -> throw new IllegalStateException("규칙을 바꾸지 않는 작업입니다: " + command.operation());
        }
        relinkRepository.markRuleChanged(historyId, ruleId, json(result));
        return new RuleOutcome(ruleId, result);
    }

    private Long applyRule(RelinkCommand command, Long memberId) {
        if (!adminRepository.lockApartmentForShare(command.apartmentId())) {
            throw apartmentNotFound(command.apartmentId());
        }
        Optional<AdminTransactionGapRepository.RuleRow> existing =
                adminRepository.lockActiveRule(command.aptSeq(), command.aptDong());
        if (existing.isPresent()) {
            return sameApartmentOrConflict(existing.get(), command);
        }
        Optional<Long> inserted = adminRepository.insertRule(
                command.aptSeq(), command.aptDong(), command.apartmentId(), memberId
        );
        if (inserted.isPresent()) {
            return inserted.get();
        }
        // 다른 인스턴스가 같은 키 규칙을 먼저 만들었다(V40 부분 UNIQUE).
        return adminRepository.lockActiveRule(command.aptSeq(), command.aptDong())
                .map(rule -> sameApartmentOrConflict(rule, command))
                .orElseThrow(() -> new IllegalStateException("수동 매칭 규칙을 만들지도 찾지도 못했습니다."));
    }

    private Long updateRule(RelinkCommand command, Long memberId) {
        ApartmentMatchRuleRepository.RuleRow rule = ruleRepository.lockById(command.ruleId())
                .orElseThrow(() -> ruleNotFound(command.ruleId()));
        requireRuleInScope(rule, command);
        if (!adminRepository.lockApartmentForShare(command.apartmentId())) {
            throw apartmentNotFound(command.apartmentId());
        }
        if (rule.apartmentId() == command.apartmentId()) {
            return rule.id();
        }
        // 옛 규칙은 지운 규칙(옛 아파트로의 자동 매칭 금지 표시)으로 남기고 새 규칙을 만든다. 붙어 있던 거래는 재판정이 옮긴다.
        if (ruleRepository.softDelete(rule.id()) != 1) {
            throw new IllegalStateException("수동 매칭 규칙을 지우지 못했습니다 · ruleId=" + rule.id());
        }
        return adminRepository.insertRule(command.aptSeq(), command.aptDong(), command.apartmentId(), memberId)
                .orElseThrow(() -> new IllegalStateException("새 수동 매칭 규칙을 만들지 못했습니다."));
    }

    /** D2 삭제 서비스로 규칙을 해제한다. 떼어낸 거래 수를 돌려준다. */
    private int releaseRule(long historyId, RelinkCommand command, String actor) {
        ApartmentMatchRuleRepository.RuleRow rule = ruleRepository.lockById(command.ruleId())
                .orElseThrow(() -> ruleNotFound(command.ruleId()));
        requireRuleInScope(rule, command);
        List<AttachedTransaction> attached = ruleRepository.lockAttachedTransactions(rule);
        RuleDeletionResult deletion = deletionService.delete(rule.id(), actor);
        if (deletion.status() != RuleDeletionResult.Status.DELETED || deletion.detachedTransactions() != attached.size()) {
            throw new IllegalStateException("규칙 해제 결과가 다릅니다 · ruleId=" + rule.id() + " · status="
                    + deletion.status() + " · detached=" + deletion.detachedTransactions() + "/" + attached.size());
        }
        // D2 결손 payload에는 단지명·도로명이 없다. 원문이 있으면 원문으로 바꿔 복구 단계가 다른 유효 후보를 찾을 수 있게 한다.
        Map<String, LatestSource> sources = relinkRepository.findLatestSources(
                attached.stream().map(AttachedTransaction::dedupKey).toList()
        );
        Map<String, String> payloads = new LinkedHashMap<>();
        sources.forEach((dedupKey, source) -> {
            try {
                AptTradeItem item = TradePayloadReader.read(source.payloadJson());
                payloads.put(dedupKey, json(new TreeMap<>(TradeNormalizer.payload(item))));
            } catch (IllegalArgumentException exception) {
                // 읽을 수 없는 원문은 쓰지 않는다(D2 payload 유지).
            }
        });
        relinkRepository.replacePendingGapPayloads(payloads);
        relinkRepository.insertItems(historyId, attached.stream()
                .map(transaction -> new ItemInsert(
                        null,
                        transaction.dedupKey(),
                        rule.apartmentId(),
                        null,
                        MatchMethod.MANUAL_RULE.name(),
                        null,
                        RelinkItemResult.DETACHED,
                        GapReasonCode.APARTMENT_NOT_FOUND.name()
                ))
                .toList());
        return attached.size();
    }

    /** 거래 1묶음(호출자 트랜잭션 안): 잠금 → 판정 → 갱신·삭제+결손 → 항목·진행 위치 기록. */
    private BatchOutcome processBatch(
            long historyId,
            RelinkCommand command,
            ApartmentMatcher matcher,
            long afterId,
            RelinkCounts before
    ) {
        List<ScopeTransaction> rows = relinkRepository.findScopeTransactions(command, afterId, batchSize, true);
        if (rows.isEmpty()) {
            return new BatchOutcome(0, afterId, before);
        }
        Map<String, LatestSource> sources = relinkRepository.findLatestSources(
                rows.stream().map(ScopeTransaction::dedupKey).toList()
        );
        List<LinkUpdate> updates = new ArrayList<>();
        List<String> detachKeys = new ArrayList<>();
        List<PendingGap> gaps = new ArrayList<>();
        List<ItemInsert> items = new ArrayList<>();
        int relinked = 0;
        int unchanged = 0;
        int detached = 0;
        int skipped = 0;
        for (ScopeTransaction row : rows) {
            Judgement judgement = judge(command, matcher, row, sources.get(row.dedupKey()), false);
            if (judgement instanceof Link link) {
                boolean moved = link.apartmentId() != row.apartmentId();
                if (moved) {
                    relinked++;
                } else {
                    unchanged++;
                }
                updates.add(new LinkUpdate(row.id(), link.apartmentId(), link.method(), link.matcherVersion()));
                items.add(new ItemInsert(row.id(), row.dedupKey(), row.apartmentId(), link.apartmentId(),
                        row.matchMethod(), link.method().name(),
                        moved ? RelinkItemResult.RELINKED : RelinkItemResult.UNCHANGED, null));
            } else if (judgement instanceof Detach detach) {
                detached++;
                detachKeys.add(row.dedupKey());
                gaps.add(new PendingGap(
                        IngestDataType.TRANSACTION,
                        null,
                        null,
                        row.dedupKey(),
                        detach.payloadJson(),
                        detach.reason().name(),
                        detach.detail(),
                        detach.matcherVersion()
                ));
                items.add(new ItemInsert(row.id(), row.dedupKey(), row.apartmentId(), null, row.matchMethod(), null,
                        RelinkItemResult.DETACHED, detach.reason().name()));
            } else {
                skipped++;
                items.add(new ItemInsert(row.id(), row.dedupKey(), row.apartmentId(), row.apartmentId(),
                        row.matchMethod(), row.matchMethod(), RelinkItemResult.SKIPPED_NO_SOURCE, null));
            }
        }
        relinkRepository.updateLinks(updates);
        int deleted = upsertRepository.deleteByDedupKeys(detachKeys);
        if (deleted != detachKeys.size()) {
            // 잠근 행이라 일어나면 안 된다. 일부만 떼어진 채 커밋하지 않는다.
            throw new IllegalStateException("떼어낸 실거래 수가 다릅니다: expected=" + detachKeys.size() + ", actual=" + deleted);
        }
        gapRepository.upsertPending(gaps);
        relinkRepository.insertItems(historyId, items);
        long lastId = rows.get(rows.size() - 1).id();
        RelinkCounts after = before.plus(new RelinkCounts(rows.size(), relinked, unchanged, detached, skipped, 0, null,
                null));
        relinkRepository.saveBatchProgress(historyId, lastId, json(after));
        return new BatchOutcome(rows.size(), lastId, after);
    }

    /**
     * 판정. 배포 시 전환은 원문이 없어도 떼어낸다({@code NAME_PARTIAL}은 match-v2에서 저장 상태로 둘 수 없다). 미리보기의 규칙 해제는
     * 해제로 규칙을 잃는 거래({@code losesReleasedRule})를 원문이 없어도 떼어낸 것으로 센다(실행에서는 D2 삭제 서비스가 먼저 떼어낸다).
     */
    private static Judgement judge(
            RelinkCommand command,
            ApartmentMatcher matcher,
            ScopeTransaction row,
            LatestSource source,
            boolean losesReleasedRule
    ) {
        if (command.conversion()) {
            return RelinkJudge.judge(row, matcher, source, true, GapReasonCode.REVIEW_REQUIRED,
                    CONVERSION_NO_SOURCE_DETAIL);
        }
        return RelinkJudge.judge(row, matcher, source, losesReleasedRule, GapReasonCode.APARTMENT_NOT_FOUND,
                RELEASE_NO_SOURCE_DETAIL);
    }

    /**
     * 미리보기: 규칙 해제로 규칙을 잃는 거래(실행에서 D2 삭제 서비스가 먼저 떼어내는 거래, 실행 {@code counts.ruleDetached}).
     * 해제할 규칙으로 붙은 {@code MANUAL_RULE} 거래 중 해제 뒤 다른 살아 있는 규칙이 없는 거래다.
     */
    private static boolean losesReleasedRule(
            RelinkCommand command,
            Prepared prepared,
            ApartmentMatcher matcher,
            ScopeTransaction row
    ) {
        return command.operation() == RelinkOperation.RULE_RELEASE
                && MatchMethod.MANUAL_RULE.name().equals(row.matchMethod())
                && prepared.ruleApartmentId() != null
                && row.apartmentId() == prepared.ruleApartmentId()
                && matcher.matchByRule(row.aptSeq(), row.aptDong()) == null;
    }

    // =====================================================================
    // 사전 검사·실패 처리
    // =====================================================================

    /**
     * 실행 전 검사(잠그지 않음). 실행은 같은 검사를 잠금·트랜잭션 안에서 다시 한다.
     *
     * @throws BusinessException 404 아파트·규칙 없음, 400 규칙 키가 범위와 다름·이미 해제됨, 409 같은 키 다른 아파트 규칙(적용)
     */
    private Prepared prepare(RelinkCommand command) {
        switch (command.operation()) {
            case RULE_APPLY -> {
                requireApartment(command.apartmentId());
                Optional<AdminTransactionGapRepository.RuleRow> existing = adminRepository
                        .findActiveRules(List.of(command.aptSeq())).stream()
                        .filter(rule -> rule.aptDong().equals(command.aptDong()))
                        .findFirst();
                if (existing.isPresent()) {
                    return new Prepared(sameApartmentOrConflict(existing.get(), command), command.apartmentId());
                }
                return new Prepared(null, null);
            }
            case RULE_UPDATE, RULE_RELEASE -> {
                ApartmentMatchRuleRepository.RuleRow rule = ruleRepository.findById(command.ruleId())
                        .orElseThrow(() -> ruleNotFound(command.ruleId()));
                requireRuleInScope(rule, command);
                if (command.operation() == RelinkOperation.RULE_UPDATE) {
                    requireApartment(command.apartmentId());
                }
                return new Prepared(rule.id(), rule.apartmentId());
            }
            default -> {
                return Prepared.NONE;
            }
        }
    }

    private void requireApartment(long apartmentId) {
        if (adminRepository.findApartmentName(apartmentId).isEmpty()) {
            throw apartmentNotFound(apartmentId);
        }
    }

    private static void requireRuleInScope(ApartmentMatchRuleRepository.RuleRow rule, RelinkCommand command) {
        if (rule.deleted()) {
            throw RelinkCommand.invalid("target.ruleId", "이미 해제된 규칙입니다(ruleId=" + rule.id() + ").");
        }
        if (!rule.aptSeq().equals(command.aptSeq()) || !rule.aptDong().equals(command.aptDong())) {
            throw RelinkCommand.invalid("target.ruleId", "규칙의 aptSeq·동(" + rule.aptSeq() + "|" + rule.aptDong()
                    + ")이 범위(" + command.aptSeq() + "|" + command.aptDong() + ")와 다릅니다.");
        }
    }

    private static Long sameApartmentOrConflict(AdminTransactionGapRepository.RuleRow rule, RelinkCommand command) {
        if (rule.apartmentId() == command.apartmentId()) {
            return rule.id();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ruleId", rule.id());
        data.put("apartmentId", rule.apartmentId());
        data.put("relinkPreviewPath", AdminMatchRuleService.RELINK_PREVIEW_PATH);
        // 207 적용의 같은 409와 같은 키(relinkRequest)로 규칙 수정 요청 본문을 안내한다.
        data.put("relinkRequest", AdminMatchRuleService.relinkRequest(command.aptSeq(), command.aptDong(), Map.of(
                "type", RelinkOperation.RULE_UPDATE.name(), "ruleId", rule.id(), "apartmentId", command.apartmentId()
        )));
        throw new BusinessException(ErrorCode.MATCH_RULE_CONFLICT, data);
    }

    private RelinkResultResponse finishFailure(
            long historyId,
            RelinkCommand command,
            boolean committed,
            RuntimeException exception,
            RelinkCounts counts,
            Long ruleId
    ) {
        RelinkStatus status = committed ? RelinkStatus.PARTIAL : RelinkStatus.FAILED;
        String error = exception instanceof BusinessException business
                ? business.getErrorCode().getCode()
                : exception.getClass().getSimpleName() + " sqlState=" + SqlStates.of(exception);
        relinkRepository.finish(historyId, status, json(counts),
                error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH));
        // 예외 메시지는 남기지 않는다(SQL 오류 Detail에 payload 값이 담길 수 있다).
        log.error("[admin-relink] 실패로 멈춤 · historyId={} · operation={} · status={} · 오류={}",
                historyId, command.operation(), status, error);
        return new RelinkResultResponse(historyId, command.operation().name(), status.name(), counts, ruleId);
    }

    private <T> T exclusive(String operation, Supplier<T> action) {
        try {
            return ingestJobRunner.runExclusive(action);
        } catch (IngestJobRunningException exception) {
            log.info("[admin-relink] 적재 또는 다른 관리자 변경이 실행 중이라 거절 · operation={} · jobExecutionId={}",
                    operation, exception.getJobExecutionId());
            throw new BusinessException(ErrorCode.RELINK_INGEST_RUNNING);
        }
    }

    private RelinkCommand commandOf(HistoryRow history) {
        return RelinkCommand.fromHistory(
                history.operation(),
                history.aptSeq(),
                history.aptDong(),
                readTree(history.scopeJson()),
                readTree(history.targetJson()),
                history.reason()
        );
    }

    private RelinkCounts counts(String countsJson) {
        if (countsJson == null || countsJson.isBlank() || "{}".equals(countsJson.trim())) {
            return RelinkCounts.EMPTY;
        }
        try {
            return objectMapper.readValue(countsJson, RelinkCounts.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("재연결 건수 JSON을 읽지 못했습니다.", exception);
        }
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("재연결 이력 JSON을 읽지 못했습니다.", exception);
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("재연결 JSON을 만들지 못했습니다.", exception);
        }
    }

    private static BusinessException apartmentNotFound(long apartmentId) {
        return new BusinessException(ErrorCode.APARTMENT_NOT_FOUND, Map.of("apartmentId", apartmentId));
    }

    private static BusinessException ruleNotFound(long ruleId) {
        return new BusinessException(ErrorCode.MATCH_RULE_NOT_FOUND, Map.of("ruleId", ruleId));
    }

    /**
     * @param ruleId          수정·해제할 규칙, 또는 적용 키에 이미 있는 같은 아파트 규칙
     * @param ruleApartmentId 그 규칙의 아파트
     */
    private record Prepared(Long ruleId, Long ruleApartmentId) {

        static final Prepared NONE = new Prepared(null, null);
    }

    private record ChangeKey(long from, long to) {
    }

    /** @param cause 짧은 원인 코드(이력 {@code last_error}와 응답 {@code data.cause}) */
    private record TargetProblem(String cause, String reason) {
    }

    private record RuleOutcome(Long ruleId, RelinkCounts counts) {
    }

    private record BatchOutcome(int size, long lastId, RelinkCounts counts) {
    }
}
