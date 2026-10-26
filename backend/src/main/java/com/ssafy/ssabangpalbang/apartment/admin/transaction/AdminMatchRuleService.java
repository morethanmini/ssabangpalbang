package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.RuleRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.MatchRuleCoverageEvaluator.Coverage;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.MatchRuleRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleApplyResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleBlockReason;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeletePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRulePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService.RuleDeletionResult;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * 관리자 수동 매칭 규칙 미리보기·적용·목록·삭제(S15P31F104-207).
 *
 * <ul>
 *   <li><b>미리보기:</b> 다시 매칭될 PENDING 결손 수(재처리와 같은 코드, {@link MatchRuleCoverageEvaluator}), 이미 저장된 거래 중
 *       대상 아파트가 아닌 수, 분할 단지 경고(후보 둘 이상 또는 저장 거래가 둘 이상의 아파트, 2026-10-22 사용자 결정: 차단하지 않고
 *       238 병합 안내).</li>
 *   <li><b>적용 불가:</b> 저장 거래 영향 &gt; 0({@code EXISTING_TRANSACTIONS_AFFECTED}, 409 {@code data.relinkPreviewPath}로 226
 *       재연결 미리보기 경로와 요청 예시를 안내), 동 규칙인데 덮을 결손 0({@code NOTHING_TO_COVER}). 대상 아파트가 없으면 404.
 *       같은 키 규칙이 다른 아파트면 409 {@code MATCH_RULE_CONFLICT}(226 {@code RULE_UPDATE} 안내).</li>
 *   <li><b>적용:</b> 적재 Job과 배타({@link AdminIngestOperations}) → 한 트랜잭션에서 아파트 공유 잠금·같은 키 규칙 잠금·미리보기 재계산·
 *       INSERT(V40 부분 UNIQUE) → 커밋 뒤 161 재처리({@code byAptSeq} 또는 {@code byAptSeqAndDong}). 같은 키의 살아 있는 규칙이 같은
 *       아파트면 그 규칙을 돌려주고(재처리는 다시 한다), 다른 아파트면 409.</li>
 *   <li><b>삭제:</b> 기존 D2 {@link ApartmentMatchRuleDeletionService}를 그대로 부른다(붙어 있던 거래를 떼어내 PENDING 결손).</li>
 * </ul>
 * 이미 저장된 거래의 {@code apartment_id}를 이 API로 바꾸지 않는다(226 재연결 엔진). 변경은 226·238과 같은 잠금
 * ({@code IngestJobRunner#runExclusive})으로 한 번에 하나만 실행한다.
 */
@Service
public class AdminMatchRuleService {

    /** 저장 거래 영향으로 막혔을 때 안내하는 226 재연결 미리보기 경로. */
    public static final String RELINK_PREVIEW_PATH = AdminApartmentPaths.RELINKS + "/preview";

    private static final Logger log = LoggerFactory.getLogger(AdminMatchRuleService.class);

    private final AdminTransactionGapRepository repository;
    private final IngestExclusionRuleRepository exclusionRuleRepository;
    private final ApartmentMatchRuleRepository matchRuleRepository;
    private final ApartmentMatchRuleDeletionService deletionService;
    private final AdminIngestOperations operations;
    private final TransactionTemplate transactionTemplate;

    public AdminMatchRuleService(
            AdminTransactionGapRepository repository,
            IngestExclusionRuleRepository exclusionRuleRepository,
            ApartmentMatchRuleRepository matchRuleRepository,
            ApartmentMatchRuleDeletionService deletionService,
            AdminIngestOperations operations,
            PlatformTransactionManager transactionManager
    ) {
        this.repository = Objects.requireNonNull(repository);
        this.exclusionRuleRepository = Objects.requireNonNull(exclusionRuleRepository);
        this.matchRuleRepository = Objects.requireNonNull(matchRuleRepository);
        this.deletionService = Objects.requireNonNull(deletionService);
        this.operations = Objects.requireNonNull(operations);
        this.transactionTemplate = new TransactionTemplate(Objects.requireNonNull(transactionManager));
    }

    /**
     * 데이터를 바꾸지 않고 잠그지도 않는다.
     *
     * @throws BusinessException 404 대상 아파트 없음
     */
    public MatchRulePreviewResponse preview(MatchRuleRequest request) {
        RuleKey key = RuleKey.of(request);
        if (repository.findApartmentName(key.apartmentId()).isEmpty()) {
            throw apartmentNotFound(key.apartmentId());
        }
        return compute(key).toResponse(operations.ingestRunning());
    }

    /**
     * @param memberId 인증된 관리자의 관리자 계정 id(BE-071). 규칙 {@code created_by}, 재처리 {@code resolved_by=ADMIN:{id}}
     * @throws BusinessException 404 아파트 없음, 409 적용 불가·다른 아파트 규칙·적재 실행 중
     */
    public MatchRuleApplyResponse apply(MatchRuleRequest request, Long memberId) {
        RuleKey key = RuleKey.of(request);
        String actor = AdminIngestOperations.actor(memberId);
        return operations.exclusive("match-rule-apply", () -> {
            Applied applied = transactionTemplate.execute(status -> applyInTransaction(key, memberId));
            if (applied == null) {
                throw new IllegalStateException("규칙 적용 트랜잭션이 결과를 돌려주지 않았습니다.");
            }
            ReprocessScope scope = key.aptDong().isEmpty()
                    ? ReprocessScope.byAptSeq(key.aptSeq())
                    : ReprocessScope.byAptSeqAndDong(key.aptSeq(), key.aptDong());
            ReprocessSummary reprocess = operations.reprocess(scope, actor);
            log.info("[admin-match-rule] 규칙 적용 · ruleId={} · created={} · apartmentId={} · actor={} · 재처리 {} 해결 {}/{}",
                    applied.ruleId(), applied.created(), key.apartmentId(), actor, reprocess.status(),
                    reprocess.resolved(), reprocess.targeted());
            return new MatchRuleApplyResponse(applied.ruleId(), applied.created(), reprocess);
        });
    }

    public List<MatchRuleItem> getRules(String aptSeq, boolean includeDeleted) {
        return repository.findRules(AdminTransactionQueryParameters.aptSeq(aptSeq), includeDeleted).stream()
                .map(rule -> new MatchRuleItem(
                        rule.id(),
                        rule.aptSeq(),
                        rule.aptDong(),
                        rule.apartmentId(),
                        rule.apartmentName(),
                        rule.createdBy(),
                        rule.createdAt(),
                        rule.updatedAt(),
                        rule.deletedAt()
                ))
                .toList();
    }

    /** 지금 삭제하면 떼어낼 저장 거래 수. 잠그지 않는다. */
    public MatchRuleDeletePreviewResponse previewDelete(long ruleId) {
        ApartmentMatchRuleRepository.RuleRow rule = matchRuleRepository.findById(ruleId)
                .orElseThrow(() -> ruleNotFound(ruleId));
        if (rule.deleted()) {
            return new MatchRuleDeletePreviewResponse(ruleId, true, 0);
        }
        return new MatchRuleDeletePreviewResponse(ruleId, false, matchRuleRepository.countAttachedTransactions(rule));
    }

    /**
     * @throws BusinessException 404 규칙 없음, 409 적재 실행 중
     */
    public MatchRuleDeleteResponse delete(long ruleId, Long memberId) {
        String actor = AdminIngestOperations.actor(memberId);
        RuleDeletionResult result = operations.exclusive(
                "match-rule-delete", () -> deletionService.delete(ruleId, actor)
        );
        if (result.status() == RuleDeletionResult.Status.NOT_FOUND) {
            throw ruleNotFound(ruleId);
        }
        return new MatchRuleDeleteResponse(ruleId, result.status().name(), result.detachedTransactions());
    }

    private Applied applyInTransaction(RuleKey key, Long memberId) {
        if (!repository.lockApartmentForShare(key.apartmentId())) {
            throw apartmentNotFound(key.apartmentId());
        }
        Optional<RuleRow> existing = repository.lockActiveRule(key.aptSeq(), key.aptDong());
        if (existing.isPresent()) {
            return existingOrConflict(existing.get(), key);
        }
        Preview preview = compute(key);
        if (preview.blockReason() != null) {
            throw blocked(preview, key);
        }
        Optional<Long> inserted = repository.insertRule(key.aptSeq(), key.aptDong(), key.apartmentId(), memberId);
        if (inserted.isEmpty()) {
            // 다른 요청이 같은 키 규칙을 먼저 만들었다(V40 부분 UNIQUE).
            return repository.lockActiveRule(key.aptSeq(), key.aptDong())
                    .map(rule -> existingOrConflict(rule, key))
                    .orElseThrow(() -> new IllegalStateException("수동 매칭 규칙을 만들지도 찾지도 못했습니다."));
        }
        return new Applied(inserted.get(), true);
    }

    private static Applied existingOrConflict(RuleRow rule, RuleKey key) {
        if (rule.apartmentId() == key.apartmentId()) {
            return new Applied(rule.id(), false);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ruleId", rule.id());
        data.put("apartmentId", rule.apartmentId());
        // 226: 같은 키 규칙을 다른 아파트로 바꾸려면 재연결 엔진의 규칙 수정(RULE_UPDATE)을 쓴다.
        data.put("relinkPreviewPath", RELINK_PREVIEW_PATH);
        data.put("relinkRequest", relinkRequest(key, Map.of(
                "type", "RULE_UPDATE", "ruleId", rule.id(), "apartmentId", key.apartmentId()
        )));
        throw new BusinessException(ErrorCode.MATCH_RULE_CONFLICT, data);
    }

    private static Map<String, Object> relinkRequest(RuleKey key, Map<String, Object> target) {
        return relinkRequest(key.aptSeq(), key.aptDong(), target);
    }

    /**
     * 226 재연결 미리보기 요청 본문 예시(사유는 관리자가 채운다). 207 적용과 226 재연결의 409 {@code MATCH_RULE_CONFLICT}·
     * {@code MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED}가 같은 키({@code data.relinkRequest})로 안내한다.
     */
    public static Map<String, Object> relinkRequest(String aptSeq, String aptDong, Map<String, Object> target) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("aptSeq", aptSeq);
        request.put("aptDong", aptDong);
        request.put("target", target);
        return request;
    }

    private Preview compute(RuleKey key) {
        List<GapRow> gaps = repository.findPendingGapsByAptSeq(key.aptSeq());
        List<RuleRow> rules = repository.findActiveRules(List.of(key.aptSeq()));
        Coverage coverage = MatchRuleCoverageEvaluator.evaluate(
                gaps, key.aptSeq(), key.aptDong(), key.apartmentId(), rules, exclusionRuleRepository.loadSnapshot()
        );
        int affected = repository.countExistingTransactionsAffected(key.aptSeq(), key.aptDong(), key.apartmentId());

        Set<Long> gapCandidates = new TreeSet<>();
        for (GapRow gap : gaps) {
            gapCandidates.addAll(TransactionGapPayloads.candidateApartmentIds(gap.reasonDetail()));
        }
        Set<Long> storedApartments = repository.findStoredApartmentIds(key.aptSeq());
        boolean splitWarning = gapCandidates.size() >= 2 || storedApartments.size() >= 2;
        Set<Long> candidates = new TreeSet<>(gapCandidates);
        candidates.addAll(storedApartments);

        MatchRuleBlockReason blockReason = null;
        if (affected > 0) {
            blockReason = MatchRuleBlockReason.EXISTING_TRANSACTIONS_AFFECTED;
        } else if (!key.aptDong().isEmpty() && coverage.covered() == 0) {
            blockReason = MatchRuleBlockReason.NOTHING_TO_COVER;
        }
        RuleRow sameKey = rules.stream()
                .filter(rule -> rule.aptDong().equals(key.aptDong()))
                .findFirst()
                .orElse(null);
        return new Preview(coverage.covered(), coverage.notCovered(), affected, blockReason, splitWarning,
                List.copyOf(candidates), sameKey);
    }

    private static BusinessException blocked(Preview preview, RuleKey key) {
        boolean existing = preview.blockReason() == MatchRuleBlockReason.EXISTING_TRANSACTIONS_AFFECTED;
        ErrorCode code = existing
                ? ErrorCode.MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED
                : ErrorCode.MATCH_RULE_NOTHING_TO_COVER;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("blockReason", preview.blockReason().name());
        data.put("pendingGapsCovered", preview.covered());
        data.put("pendingGapsNotCovered", preview.notCovered());
        data.put("existingTransactionsAffected", preview.affected());
        if (existing) {
            // 226: 저장 거래까지 함께 옮기는 경로(재연결 미리보기 → 실행)를 안내한다. 이 API의 단순 적용은 그대로다.
            data.put("relinkPreviewPath", RELINK_PREVIEW_PATH);
            data.put("relinkRequest", relinkRequest(key, Map.of(
                    "type", "RULE_APPLY", "apartmentId", key.apartmentId()
            )));
        }
        return new BusinessException(code, data);
    }

    private static BusinessException apartmentNotFound(long apartmentId) {
        return new BusinessException(ErrorCode.APARTMENT_NOT_FOUND, Map.of("apartmentId", apartmentId));
    }

    private static BusinessException ruleNotFound(long ruleId) {
        return new BusinessException(ErrorCode.MATCH_RULE_NOT_FOUND, Map.of("ruleId", ruleId));
    }

    /** 규칙 키. 앞뒤 공백을 제거한 값이며 {@code aptDong=''}는 단지 전체다. */
    private record RuleKey(String aptSeq, String aptDong, long apartmentId) {

        static RuleKey of(MatchRuleRequest request) {
            String aptSeq = request.normalizedAptSeq();
            if (aptSeq.isEmpty()) {
                throw AdminTransactionQueryParameters.invalid("aptSeq", "aptSeq를 입력해 주세요.");
            }
            return new RuleKey(aptSeq, request.normalizedAptDong(), request.apartmentId());
        }
    }

    private record Applied(long ruleId, boolean created) {
    }

    private record Preview(
            int covered,
            int notCovered,
            int affected,
            MatchRuleBlockReason blockReason,
            boolean splitWarning,
            List<Long> candidates,
            RuleRow sameKeyRule
    ) {

        MatchRulePreviewResponse toResponse(boolean ingestRunning) {
            return new MatchRulePreviewResponse(
                    covered,
                    notCovered,
                    affected,
                    blockReason == null,
                    blockReason,
                    splitWarning,
                    candidates,
                    sameKeyRule == null
                            ? null
                            : new MatchRulePreviewResponse.ActiveRule(sameKeyRule.id(), sameKeyRule.apartmentId()),
                    ingestRunning
            );
        }
    }
}
