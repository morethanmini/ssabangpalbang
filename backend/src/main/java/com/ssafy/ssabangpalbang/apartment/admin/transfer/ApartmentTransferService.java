package com.ssafy.ssabangpalbang.apartment.admin.transfer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository.MergeApartmentRow;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover.MoveCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkEngine;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkOperation;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferRepository.DiscardedRule;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferRepository.LiveRule;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferRepository.TransactionKeyCount;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.request.ApartmentTransferRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse.AptSeqTransactionCount;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse.RelinkStep;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse.RelinkResult;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.TransferWarning;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunningException;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 수동 단지 삭제·이관(S15P31F104-223 검토 반영, 2026-10-26 결정 D1). 수동 단지({@code source='MANUAL'})를 같은 시군구의 다른
 * 아파트로 정리한다. 병합(238)으로 수동 단지를 흡수하면 매칭 키가 사라져 다음 정기 수집이 그 단지에 붙어 있던 거래를 떼어내므로
 * (D2: 매칭 실패 → 행 삭제 + 결손), 거래를 수동 규칙으로 먼저 고정한 뒤 지운다.
 *
 * <ol>
 *   <li><b>규칙·재연결</b>: 수동 단지에 붙은 저장 거래의 {@code (apt_seq, apt_dong)}마다 수동 규칙을 대상 아파트로 저장하고 226
 *       {@link TransactionRelinkEngine}({@code RULE_APPLY}, 전체 기간)로 과거 거래까지 옮긴다. 살아 있는 규칙이 수동 단지를 가리키면
 *       {@code RULE_UPDATE}다. 단지 전체 규칙({@code apt_dong=''})을 만들거나 바꾸면 그 aptSeq의 동별 거래도 함께 덮으므로, 동 규칙이
 *       없는 동은 따로 규칙을 만들지 않는다. 재연결은 묶음마다 커밋하며 각자 이력({@code transaction_relink_history})을 남긴다.</li>
 *   <li>재연결이 하나라도 {@code SUCCEEDED}가 아니면 멈추고 수동 단지를 지우지 않는다({@code PARTIAL}·{@code FAILED} 응답). 재연결
 *       재시도 API로 이어서 맞추거나 이관을 다시 실행하면 남은 거래만 다시 계획한다(이미 대상으로 바뀐 규칙은 재사용).</li>
 *   <li><b>참조 이전·삭제</b>(한 트랜잭션): 두 행을 id 순으로 잠그고 다시 검증한 뒤, 실거래 외 참조(찜·스터디·리포트·게시글·챗봇·RAG·
 *       이미지·규칙·결정 기록 등)를 238 {@link ApartmentReferenceMover}로 옮기고(충돌 규칙 같음) 수동 단지 행을 지우고 이관 이력을
 *       남긴다. aptSeq 없는 거래(재적재 전 행)도 여기서 대상으로 옮긴다. 단, 수동 단지를 가리키던 <b>지운 규칙</b>(V40 소프트 삭제,
 *       "이 단지에 자동 매칭하지 않음" 표시. {@code RULE_UPDATE}가 남긴 옛 규칙 포함)은 옮기지 않고 먼저 지우며, 지운 행을 이관 이력
 *       {@code manual_snapshot.discardedMatchRules}에 남긴다(round1 N1: 옮기면 대상의 자동 매칭이 막혀 다음 수집이 대상의 저장 거래를
 *       떼어낸다). 살아 있는 규칙은 그대로 옮긴다. 238 병합은 이전기 기본 동작대로 지운 규칙도 옮긴다.</li>
 * </ol>
 *
 * <p>전체를 162 {@link IngestJobRunner#runExclusive} 잠금 안에서 실행한다. 적재 Job·파이프라인·다른 관리자 변경이 실행 중이면
 * 409 {@code ADMIN_APARTMENT_INGEST_RUNNING}이다(재연결 엔진은 같은 스레드에서 잠금을 재진입한다).
 */
@Service
public class ApartmentTransferService {

    private static final Logger log = LoggerFactory.getLogger(ApartmentTransferService.class);
    private static final int MAX_RELINK_REASON_LENGTH = 500;
    private static final String TRANSACTION_TABLE = "apartment_transaction";
    private static final String MATCH_RULE_TABLE = "apartment_match_rule";

    private final ApartmentTransferRepository transferRepository;
    private final ApartmentMergeRepository mergeRepository;
    private final ApartmentReferenceMover referenceMover;
    private final TransactionRelinkEngine relinkEngine;
    private final IngestJobRunner ingestJobRunner;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public ApartmentTransferService(
            ApartmentTransferRepository transferRepository,
            ApartmentMergeRepository mergeRepository,
            ApartmentReferenceMover referenceMover,
            TransactionRelinkEngine relinkEngine,
            IngestJobRunner ingestJobRunner,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this.transferRepository = Objects.requireNonNull(transferRepository);
        this.mergeRepository = Objects.requireNonNull(mergeRepository);
        this.referenceMover = Objects.requireNonNull(referenceMover);
        this.relinkEngine = Objects.requireNonNull(relinkEngine);
        this.ingestJobRunner = Objects.requireNonNull(ingestJobRunner);
        this.transactionTemplate = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    // =====================================================================
    // 미리보기
    // =====================================================================

    /**
     * 실행과 같은 검증·계획으로 옮길 거래 수(aptSeq별), 만들거나 바꿀 규칙과 그 재연결 미리보기, 테이블별 이전·삭제 수, 경고를 돌려준다.
     * 데이터를 바꾸지 않고 잠그지도 않는다.
     *
     * @throws BusinessException 실행과 같은 400·404·409(수동 단지 아님, 같은 키 규칙이 다른 아파트를 가리킴)
     */
    public ApartmentTransferPreviewResponse preview(long manualApartmentId, ApartmentTransferRequest request) {
        long targetId = targetId(manualApartmentId, request);
        validate(manualApartmentId, targetId, mergeRepository.findApartments(List.of(manualApartmentId, targetId)));
        TransferPlan plan = plan(manualApartmentId, targetId);
        String reason = relinkReason(manualApartmentId, targetId, request.reason());

        List<RelinkStep> relinks = new ArrayList<>();
        int otherApartmentTransactions = 0;
        int notToTarget = 0;
        for (PlannedStep step : plan.steps()) {
            RelinkPreviewResponse preview = relinkEngine.preview(step.toRequest(targetId, reason));
            relinks.add(new RelinkStep(
                    step.aptSeq(), step.aptDong(), step.operation().name(), ruleIdOf(step, preview),
                    preview.targetTransactions(), preview.changes(), preview.unchangedCount(), preview.detachCount(),
                    preview.pendingRecoverable(), preview.skippedNoSource()
            ));
            for (RelinkPreviewResponse.Change change : preview.changes()) {
                if (change.fromApartmentId() != manualApartmentId) {
                    otherApartmentTransactions += change.count();
                } else if (change.toApartmentId() != targetId) {
                    notToTarget += change.count();
                }
            }
            notToTarget += preview.detachCount();
        }

        MoveCounts counts = referenceMover.count(targetId, List.of(manualApartmentId));
        Map<String, Integer> moves = new LinkedHashMap<>(counts.moves());
        moves.put(TRANSACTION_TABLE, plan.withoutAptSeq());
        // 지운 규칙은 옮기지 않고 지운다(N1). 이번 RULE_UPDATE로 지워질 옛 규칙도 마지막 단계에서는 지운 규칙이다.
        int discardedRules = discardedRuleCount(manualApartmentId, plan);
        moves.put(MATCH_RULE_TABLE, Math.max(0, moves.getOrDefault(MATCH_RULE_TABLE, 0) - discardedRules));
        Map<String, Integer> deletions = withDiscardedRules(counts.deletions(), discardedRules);
        boolean ingestRunning = ingestJobRunner.isIngestActive();
        return new ApartmentTransferPreviewResponse(
                manualApartmentId,
                targetId,
                plan.transactionCount(),
                plan.byAptSeq().entrySet().stream()
                        .map(entry -> new AptSeqTransactionCount(entry.getKey(), entry.getValue()))
                        .toList(),
                plan.withoutAptSeq(),
                List.copyOf(relinks),
                moves,
                deletions,
                warnings(manualApartmentId, plan, otherApartmentTransactions, notToTarget, discardedRules, ingestRunning),
                ingestRunning
        );
    }

    // =====================================================================
    // 실행
    // =====================================================================

    /**
     * @param actorId 인증된 관리자의 관리자 계정(admin_account) id(BE-071). HTTP 경로에서는 항상 있다
     * @throws BusinessException 400 대상·시군구, 404 아파트 없음, 409 수동 단지 아님·같은 키 규칙 충돌·적재/다른 관리자 변경 실행 중
     */
    public ApartmentTransferResponse transfer(long manualApartmentId, ApartmentTransferRequest request, Long actorId) {
        long targetId = targetId(manualApartmentId, request);
        String reason = request.reason().trim();
        try {
            return ingestJobRunner.runExclusive(() -> transferExclusively(manualApartmentId, targetId, reason, actorId));
        } catch (IngestJobRunningException exception) {
            log.info("[admin-apartment-transfer] 적재 또는 다른 관리자 변경이 실행 중이라 거절 · manualApartmentId={} · "
                            + "targetApartmentId={} · jobExecutionId={}",
                    manualApartmentId, targetId, exception.getJobExecutionId());
            throw new BusinessException(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING);
        }
    }

    private ApartmentTransferResponse transferExclusively(long manualId, long targetId, String reason, Long actorId) {
        validate(manualId, targetId, mergeRepository.findApartments(List.of(manualId, targetId)));
        TransferPlan plan = plan(manualId, targetId);
        String relinkReason = relinkReason(manualId, targetId, reason);
        // 실행 전에 모든 단계를 엔진 미리보기로 검사한다. 규칙 충돌·대상 없음이 중간 단계에서 나면 일부만 옮긴 채 멈추기 때문이다.
        for (PlannedStep step : plan.steps()) {
            relinkEngine.preview(step.toRequest(targetId, relinkReason));
        }

        List<RelinkResult> results = new ArrayList<>();
        for (PlannedStep step : plan.steps()) {
            RelinkResultResponse result = relinkEngine.execute(step.toRequest(targetId, relinkReason), actorId);
            results.add(new RelinkResult(step.aptSeq(), step.aptDong(), step.operation().name(), result.ruleId(),
                    result.historyId(), result.status(), result.counts()));
            if (!ApartmentTransferResponse.SUCCEEDED.equals(result.status())) {
                boolean committed = results.size() > 1 || ApartmentTransferResponse.PARTIAL.equals(result.status());
                String status = committed ? ApartmentTransferResponse.PARTIAL : ApartmentTransferResponse.FAILED;
                log.warn("[admin-apartment-transfer] 재연결이 끝나지 않아 수동 단지를 지우지 않음 · manualApartmentId={} · "
                                + "targetApartmentId={} · aptSeq={} · aptDong={} · relinkHistoryId={} · relinkStatus={} · status={}",
                        manualId, targetId, step.aptSeq(), step.aptDong(), result.historyId(), result.status(), status);
                return new ApartmentTransferResponse(null, status, manualId, targetId, List.copyOf(results), Map.of(),
                        Map.of());
            }
        }

        FinishOutcome outcome = transactionTemplate.execute(status -> finish(manualId, targetId, reason, actorId, results));
        if (outcome == null) {
            throw new IllegalStateException("이관 트랜잭션이 결과를 돌려주지 않았습니다.");
        }
        log.info("[admin-apartment-transfer] 이관 · transferHistoryId={} · manualApartmentId={} · targetApartmentId={} · "
                        + "relinks={} · moves={} · deletions={} · transferredBy={}",
                outcome.historyId(), manualId, targetId, results.size(), outcome.counts().moves(),
                outcome.counts().deletions(), actorId);
        return new ApartmentTransferResponse(
                outcome.historyId(),
                ApartmentTransferResponse.SUCCEEDED,
                manualId,
                targetId,
                List.copyOf(results),
                outcome.counts().moves(),
                outcome.counts().deletions()
        );
    }

    /** 참조 이전·삭제·이력(호출자 트랜잭션 안). 두 행을 id 순으로 잠그고 다시 검증한다. */
    private FinishOutcome finish(long manualId, long targetId, String reason, Long actorId, List<RelinkResult> results) {
        Map<Long, MergeApartmentRow> rows = validate(manualId, targetId,
                mergeRepository.lockApartments(List.of(manualId, targetId)));
        MergeApartmentRow manual = rows.get(manualId);
        // N1: 수동 단지를 가리키던 지운 규칙("이 단지에 자동 매칭하지 않음" 표시)은 대상으로 옮기지 않고 지운다. 옮기면 그 aptSeq(+동)
        // 거래가 대상에 자동 매칭되지 않아 다음 수집이 대상의 저장 거래를 떼어낸다(D2). 238 병합은 그대로 옮긴다(이전기 기본 동작).
        List<DiscardedRule> discardedRules = transferRepository.deleteDeletedRules(manualId);
        MoveCounts moved = referenceMover.move(targetId, List.of(manualId));
        MoveCounts counts = new MoveCounts(moved.moves(), withDiscardedRules(moved.deletions(), discardedRules.size()));
        int deleted = mergeRepository.deleteApartments(List.of(manualId));
        if (deleted != 1) {
            // 잠근 행이라 일어나지 않아야 한다. 참조만 옮긴 채 커밋하지 않는다.
            throw new IllegalStateException("수동 단지 삭제 건수가 맞지 않습니다: " + deleted);
        }
        long historyId = transferRepository.insertHistory(
                manualId,
                targetId,
                json(snapshot(manual, discardedRules)),
                json(results.stream().map(ApartmentTransferService::ruleRelink).toList()),
                results.stream().map(RelinkResult::relinkHistoryId).toList(),
                json(counts.moves()),
                json(counts.deletions()),
                reason,
                actorId
        );
        return new FinishOutcome(historyId, counts);
    }

    // =====================================================================
    // 검증·계획
    // =====================================================================

    private static long targetId(long manualId, ApartmentTransferRequest request) {
        if (request == null || request.targetApartmentId() == null || request.reason() == null
                || request.reason().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of(
                    "field", "targetApartmentId",
                    "reason", "이관 대상 아파트와 사유를 입력해 주세요."
            ));
        }
        long targetId = request.targetApartmentId();
        if (targetId == manualId) {
            throw new BusinessException(ErrorCode.APARTMENT_TRANSFER_INVALID_TARGET, Map.of(
                    "manualApartmentId", manualId, "targetApartmentId", targetId
            ));
        }
        return targetId;
    }

    /** 두 아파트가 있고, 이관할 쪽이 수동 단지이고, 같은 시군구인지 검사한다. id → 행을 돌려준다. */
    private static Map<Long, MergeApartmentRow> validate(long manualId, long targetId, List<MergeApartmentRow> found) {
        Map<Long, MergeApartmentRow> rows = found.stream()
                .collect(Collectors.toMap(MergeApartmentRow::id, Function.identity()));
        List<Long> missing = List.of(manualId, targetId).stream().filter(id -> !rows.containsKey(id)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new BusinessException(ErrorCode.APARTMENT_NOT_FOUND, Map.of("missingApartmentIds", missing));
        }
        MergeApartmentRow manual = rows.get(manualId);
        if (manual.source() != ApartmentSource.MANUAL) {
            throw new BusinessException(ErrorCode.APARTMENT_TRANSFER_NOT_MANUAL, Map.of(
                    "apartmentId", manualId, "source", manual.source().name()
            ));
        }
        String districtCode = manual.districtCode();
        if (districtCode == null || !districtCode.equals(rows.get(targetId).districtCode())) {
            throw new BusinessException(ErrorCode.APARTMENT_TRANSFER_DISTRICT_MISMATCH, Map.of(
                    "manualDistrictCode", String.valueOf(districtCode),
                    "targetDistrictCode", String.valueOf(rows.get(targetId).districtCode())
            ));
        }
        return rows;
    }

    /**
     * 저장 거래의 {@code (apt_seq, apt_dong)}과 살아 있는 규칙으로 규칙·재연결 단계를 정한다(aptSeq 오름차순, 단지 전체 → 동 순서).
     *
     * <ul>
     *   <li>단지 전체 규칙이 수동 단지를 가리키면 {@code RULE_UPDATE}. 아니고 동 없는 거래가 있으면 단지 전체 {@code RULE_APPLY}
     *       (대상 아파트 규칙이 이미 있으면 엔진이 재사용, 다른 아파트 규칙이면 엔진이 409 {@code MATCH_RULE_CONFLICT}).</li>
     *   <li>동 규칙이 수동 단지를 가리키면 그 동 {@code RULE_UPDATE}(동 규칙이 단지 전체 규칙보다 우선하므로 따로 바꾼다).</li>
     *   <li>규칙 없는 동의 거래는 단지 전체 단계가 있으면 그 범위에 들고, 없으면 그 동 {@code RULE_APPLY}. 다른 아파트를 가리키는 동
     *       규칙이 있는 동은 단지 전체 단계가 없을 때만 {@code RULE_APPLY}로 넣어 엔진이 충돌(409)로 알리게 한다.</li>
     * </ul>
     */
    private TransferPlan plan(long manualId, long targetId) {
        Map<String, Map<String, Integer>> byKey = new TreeMap<>();
        int total = 0;
        int withoutAptSeq = 0;
        for (TransactionKeyCount row : transferRepository.countTransactionsByKey(manualId)) {
            total += row.count();
            String aptSeq = row.aptSeq().trim();
            if (aptSeq.isEmpty()) {
                withoutAptSeq += row.count();
                continue;
            }
            byKey.computeIfAbsent(aptSeq, key -> new TreeMap<>()).merge(row.aptDong().trim(), row.count(), Integer::sum);
        }
        Map<String, Map<String, LiveRule>> rules = new TreeMap<>();
        for (LiveRule rule : transferRepository.findLiveRules(byKey.keySet())) {
            rules.computeIfAbsent(rule.aptSeq().trim(), key -> new TreeMap<>()).put(rule.aptDong().trim(), rule);
        }

        List<PlannedStep> steps = new ArrayList<>();
        Map<String, Integer> byAptSeq = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Integer>> entry : byKey.entrySet()) {
            String aptSeq = entry.getKey();
            Map<String, Integer> dongs = entry.getValue();
            Map<String, LiveRule> live = rules.getOrDefault(aptSeq, Map.of());
            byAptSeq.put(aptSeq, dongs.values().stream().mapToInt(Integer::intValue).sum());

            boolean complexCovered = false;
            LiveRule complexRule = live.get("");
            if (complexRule != null && complexRule.apartmentId() == manualId) {
                steps.add(new PlannedStep(aptSeq, "", RelinkOperation.RULE_UPDATE, complexRule.id()));
                complexCovered = true;
            } else if (dongs.containsKey("")) {
                steps.add(new PlannedStep(aptSeq, "", RelinkOperation.RULE_APPLY, null));
                complexCovered = true;
            }
            for (LiveRule rule : live.values()) {
                if (!rule.aptDong().trim().isEmpty() && rule.apartmentId() == manualId) {
                    steps.add(new PlannedStep(aptSeq, rule.aptDong().trim(), RelinkOperation.RULE_UPDATE, rule.id()));
                }
            }
            for (String dong : dongs.keySet()) {
                if (dong.isEmpty()) {
                    continue;
                }
                LiveRule dongRule = live.get(dong);
                if (dongRule != null && dongRule.apartmentId() == manualId) {
                    continue;
                }
                boolean pointsToTarget = dongRule != null && dongRule.apartmentId() == targetId;
                if (!complexCovered || pointsToTarget) {
                    steps.add(new PlannedStep(aptSeq, dong, RelinkOperation.RULE_APPLY, null));
                }
            }
        }
        return new TransferPlan(List.copyOf(steps), byAptSeq, total, withoutAptSeq);
    }

    private List<TransferWarning> warnings(
            long manualId,
            TransferPlan plan,
            int otherApartmentTransactions,
            int notToTarget,
            int discardedRules,
            boolean ingestRunning
    ) {
        List<TransferWarning> warnings = new ArrayList<>();
        if (otherApartmentTransactions > 0) {
            warnings.add(new TransferWarning(TransferWarning.OTHER_APARTMENT_TRANSACTIONS_MOVED,
                    "규칙이 aptSeq(+동) 전체에 걸려 다른 아파트에 붙어 있던 거래 " + otherApartmentTransactions
                            + "건도 옮겨집니다. 같은 aptSeq가 여러 단지로 나뉜 경우인지 relinks의 changes를 확인해 주세요."));
        }
        if (notToTarget > 0) {
            warnings.add(new TransferWarning(TransferWarning.TRANSACTIONS_NOT_TO_TARGET,
                    "수동 단지 거래 중 " + notToTarget + "건은 대상 아파트가 아닌 곳(다른 아파트를 가리키는 동 규칙, 결손)으로 갑니다."));
        }
        if (plan.withoutAptSeq() > 0) {
            warnings.add(new TransferWarning(TransferWarning.TRANSACTIONS_WITHOUT_APT_SEQ,
                    "aptSeq가 없는 거래 " + plan.withoutAptSeq() + "건은 규칙 없이 대상 아파트로 바로 옮깁니다(재적재 전 행)."));
        }
        if (discardedRules > 0) {
            warnings.add(new TransferWarning(TransferWarning.DELETED_MATCH_RULES_DISCARDED,
                    "수동 단지를 가리키던 지운 수동 매칭 규칙 " + discardedRules + "건(이번 RULE_UPDATE로 지워질 옛 규칙 포함)은 "
                            + "대상 아파트로 옮기지 않고 삭제해 이관 이력에 남깁니다. 수동 단지가 없어지면 뜻이 없는 "
                            + "\"자동 매칭 금지\" 표시라, 대상 아파트의 자동 매칭을 막지 않게 합니다."));
        }
        int reportsInProgress = mergeRepository.countReportsInProgress(List.of(manualId));
        if (reportsInProgress > 0) {
            warnings.add(new TransferWarning(TransferWarning.REPORT_IN_PROGRESS,
                    "수동 단지에 생성 대기·진행 중인 리포트가 " + reportsInProgress + "건 있습니다. 완료된 뒤 이관하는 것을 권장합니다."));
        }
        int unfinishedRelinks = mergeRepository.countUnfinishedRelinks(List.of(manualId));
        if (unfinishedRelinks > 0) {
            warnings.add(new TransferWarning(TransferWarning.UNFINISHED_RELINK,
                    "수동 단지를 목표로 한 미완료 재연결(RUNNING·PARTIAL·FAILED)이 " + unfinishedRelinks + "건 있습니다. 이관 뒤 "
                            + "재시도하면 없어진 아파트를 가리켜 실패할 수 있습니다."));
        }
        if (ingestRunning) {
            warnings.add(new TransferWarning(TransferWarning.INGEST_RUNNING,
                    "아파트·실거래 적재가 실행 중이라 지금 이관하면 거절됩니다(409). 적재가 끝난 뒤 실행해 주세요."));
        }
        return List.copyOf(warnings);
    }

    /**
     * 마지막 단계에서 지울 "지운 규칙" 수(미리보기). 지금 수동 단지를 가리키는 지운 규칙 + 이번 {@code RULE_UPDATE}로 지워질 옛 규칙
     * (살아 있는 규칙이 수동 단지를 가리켜 바꾸는 단계마다 1건).
     */
    private int discardedRuleCount(long manualId, TransferPlan plan) {
        int replacedRules = (int) plan.steps().stream()
                .filter(step -> step.operation() == RelinkOperation.RULE_UPDATE)
                .count();
        return mergeRepository.countDeletedMatchRules(List.of(manualId)) + replacedRules;
    }

    /** 참조 이전기의 충돌 삭제 수에 지운 규칙 삭제 수({@code apartment_match_rule})를 더한다. */
    private static Map<String, Integer> withDiscardedRules(Map<String, Integer> deletions, int discardedRules) {
        Map<String, Integer> value = new LinkedHashMap<>(deletions);
        value.put(MATCH_RULE_TABLE, discardedRules);
        return value;
    }

    private static Long ruleIdOf(PlannedStep step, RelinkPreviewResponse preview) {
        return step.ruleId() != null ? step.ruleId() : preview.ruleId();
    }

    /** 재연결 이력 사유. 이관임을 앞에 붙이고 500자를 넘으면 자른다. */
    private static String relinkReason(long manualId, long targetId, String reason) {
        String value = "수동 단지 이관(" + manualId + "→" + targetId + "): " + reason.trim();
        return value.length() <= MAX_RELINK_REASON_LENGTH ? value : value.substring(0, MAX_RELINK_REASON_LENGTH);
    }

    /**
     * 삭제 직전 수동 단지 값과, 함께 지운 "지운 수동 매칭 규칙" 행({@code discardedMatchRules}: id, aptSeq, aptDong, deletedAt).
     */
    private static Map<String, Object> snapshot(MergeApartmentRow manual, List<DiscardedRule> discardedRules) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", manual.id());
        snapshot.put("complexCode", manual.complexCode());
        snapshot.put("name", manual.name());
        snapshot.put("address", manual.address());
        snapshot.put("legalDongCode", manual.legalDongCode());
        snapshot.put("dongName", manual.dongName());
        snapshot.put("latitude", manual.latitude());
        snapshot.put("longitude", manual.longitude());
        snapshot.put("householdCount", manual.householdCount());
        snapshot.put("parkingSpaceCount", manual.parkingSpaceCount());
        snapshot.put("discardedMatchRules", discardedRules.stream().map(rule -> {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", rule.id());
            value.put("aptSeq", rule.aptSeq());
            value.put("aptDong", rule.aptDong());
            value.put("deletedAt", rule.deletedAt());
            return value;
        }).toList());
        return snapshot;
    }

    private static Map<String, Object> ruleRelink(RelinkResult result) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("aptSeq", result.aptSeq());
        value.put("aptDong", result.aptDong());
        value.put("operation", result.operation());
        value.put("ruleId", result.ruleId());
        value.put("relinkHistoryId", result.relinkHistoryId());
        value.put("status", result.status());
        return value;
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("이관 이력을 JSON으로 바꾸지 못했습니다.", exception);
        }
    }

    // =====================================================================
    // 내부 타입
    // =====================================================================

    /** 규칙 1건과 그 재연결(전체 기간). {@code ruleId}는 {@code RULE_UPDATE}로 바꿀 규칙이다. */
    record PlannedStep(String aptSeq, String aptDong, RelinkOperation operation, Long ruleId) {

        RelinkRequest toRequest(long targetId, String reason) {
            return new RelinkRequest(
                    aptSeq,
                    aptDong,
                    null,
                    null,
                    new RelinkRequest.Target(operation.name(), targetId, operation == RelinkOperation.RULE_UPDATE ? ruleId : null),
                    reason
            );
        }
    }

    /**
     * @param byAptSeq      aptSeq별 저장 거래 수(aptSeq 오름차순)
     * @param withoutAptSeq aptSeq 없는 저장 거래 수
     */
    record TransferPlan(List<PlannedStep> steps, Map<String, Integer> byAptSeq, int transactionCount, int withoutAptSeq) {
    }

    private record FinishOutcome(long historyId, MoveCounts counts) {
    }
}
