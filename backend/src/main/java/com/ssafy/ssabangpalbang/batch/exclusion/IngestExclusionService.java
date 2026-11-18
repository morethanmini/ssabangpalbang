package com.ssafy.ssabangpalbang.batch.exclusion;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository.RuleRow;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestDataType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.PendingGap;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository.ScopeSource;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 결손 제외 규칙 생성·해제(S15P31F104-207)의 DB 변경. 한 호출 = 한 트랜잭션이다. 해제 뒤 즉시 재처리(161)는 이 트랜잭션이
 * 커밋된 뒤 호출자가 한다(재처리는 묶음마다 새 트랜잭션이라 미커밋 변경을 보지 못한다).
 *
 * <ul>
 *   <li>생성: 같은 대상의 살아 있는 규칙을 잠가 확인(있으면 그 규칙을 돌려준다) → 범위 안 저장 거래가 있으면 만들지 않음 →
 *       INSERT(부분 UNIQUE와 {@code ON CONFLICT DO NOTHING}으로 동시 생성도 1행) → 범위 안 PENDING 결손을 {@code IGNORED}로.</li>
 *   <li>해제: 규칙 행 잠금 → 소프트 삭제 → 그 규칙으로 IGNORED된 결손을 PENDING으로 되돌림(같은 키 PENDING이 있으면 그쪽을 남김) →
 *       범위 안 원문({@code transaction_source_record})으로 PENDING 결손을 다시 만든다(2026-10-26 사용자 결정 D3, 아래).</li>
 * </ul>
 *
 * <p>결손 재생성(D3): 제외 규칙이 살아 있는 동안 처음 들어온 거래는 결손 없이 {@code excluded}로만 세어져, IGNORED 복원만으로는
 * 돌아오지 않는다(최근 3개월 밖이면 정기 수집으로도 돌아오지 않는다). 그래서 해제 시 범위 안 원문을 {@code gap_key}별 최신 1건으로
 * 골라 PENDING 결손을 만든다. 이미 저장된 키, 이미 PENDING인 키(방금 되돌린 결손 포함), 다른 살아 있는 제외 규칙에 걸리는 키는
 * 뺀다. 사유는 원문이 형식 오류면 그 사유(INVALID_FIELD·PARSE_ERROR), 아니면 {@code APARTMENT_NOT_FOUND}(재처리 전 임시)이고
 * 호출자가 되돌린 결손과 함께 즉시 재처리한다.
 * 적재 Job 실행 중에는 호출하지 않는다(호출자가 {@code IngestJobRunner#runExclusive} 안에서 부른다).
 */
@Service
@RequiredArgsConstructor
public class IngestExclusionService {

    // V71 ck_ingest_exclusion_rule_actor와 같은 형식
    private static final Pattern ADMIN_ACTOR = Pattern.compile("^ADMIN:[0-9]+$");
    private static final int MAX_REASON_LENGTH = 500;
    static final String RECREATED_DETAIL = "제외 규칙 해제로 원문에서 다시 만든 결손입니다(재처리 전).";

    private static final Logger log = LoggerFactory.getLogger(IngestExclusionService.class);

    private final IngestExclusionRuleRepository ruleRepository;
    private final IngestGapRepository gapRepository;
    private final TransactionSourceRepository sourceRepository;

    /**
     * @param reason    1~500자(앞뒤 공백 제거)
     * @param createdBy {@code ADMIN:{memberId}}
     * @throws IllegalArgumentException 사유·처리자 형식이 다를 때(아무것도 바꾸지 않는다)
     */
    @Transactional
    public CreateResult create(IngestExclusionTarget target, String reason, String createdBy) {
        Objects.requireNonNull(target, "target");
        String normalizedReason = reason == null ? "" : reason.trim();
        if (normalizedReason.isEmpty() || normalizedReason.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("제외 사유는 1~500자여야 합니다.");
        }
        requireAdmin(createdBy);

        Optional<RuleRow> existing = ruleRepository.lockActive(target);
        if (existing.isPresent()) {
            return CreateResult.alreadyExists(existing.get().id());
        }
        int stored = ruleRepository.countStoredTransactions(target);
        if (stored > 0) {
            return CreateResult.existingTransactions(stored);
        }
        Optional<Long> inserted = ruleRepository.insert(target, normalizedReason, createdBy);
        if (inserted.isEmpty()) {
            // 같은 대상을 다른 요청이 먼저 만들었다(부분 UNIQUE). 그 규칙을 돌려준다.
            return ruleRepository.lockActive(target)
                    .map(rule -> CreateResult.alreadyExists(rule.id()))
                    .orElseThrow(() -> new IllegalStateException("제외 규칙을 만들지도 찾지도 못했습니다."));
        }
        long ruleId = inserted.get();
        int ignored = gapRepository.ignorePendingInScope(target, ruleId, createdBy);
        log.info("[batch-exclusion] 제외 규칙 생성 · exclusionId={} · scope={} · IGNORED 결손 {}건 · createdBy={}",
                ruleId, target.scope(), ignored, createdBy);
        return CreateResult.created(ruleId, ignored);
    }

    /**
     * @param deletedBy {@code ADMIN:{memberId}}
     * @throws IllegalArgumentException 처리자 형식이 다를 때(아무것도 바꾸지 않는다)
     */
    @Transactional
    public DeleteResult delete(long ruleId, String deletedBy) {
        requireAdmin(deletedBy);
        Optional<RuleRow> found = ruleRepository.lockById(ruleId);
        if (found.isEmpty()) {
            return new DeleteResult(DeleteResult.Status.NOT_FOUND, ruleId, List.of(), List.of());
        }
        if (found.get().deleted()) {
            return new DeleteResult(DeleteResult.Status.ALREADY_DELETED, ruleId, List.of(), List.of());
        }
        ruleRepository.softDelete(ruleId, deletedBy);
        List<Long> reopened = gapRepository.reopenIgnoredByExclusion(ruleId);
        List<Long> recreated = recreateFromSource(found.get().target());
        log.info("[batch-exclusion] 제외 규칙 해제 · exclusionId={} · PENDING으로 되돌린 결손 {}건 · 원문으로 다시 만든 결손 {}건"
                        + " · deletedBy={}",
                ruleId, reopened.size(), recreated.size(), deletedBy);
        return new DeleteResult(DeleteResult.Status.DELETED, ruleId, reopened, recreated);
    }

    /** 범위 안 원문 → PENDING 결손(D3). 만든 결손 id(오름차순). 규칙을 소프트 삭제한 뒤 같은 트랜잭션에서 부른다. */
    private List<Long> recreateFromSource(IngestExclusionTarget target) {
        List<ScopeSource> sources = sourceRepository.findLatestUnstoredInScope(target);
        if (sources.isEmpty()) {
            return List.of();
        }
        // 소프트 삭제가 반영된 스냅샷: 남은 살아 있는 제외 규칙만 본다.
        IngestExclusionSnapshot remaining = ruleRepository.loadSnapshot();
        List<PendingGap> gaps = new ArrayList<>();
        for (ScopeSource source : sources) {
            AptTradeItem item;
            try {
                item = TradePayloadReader.read(source.payloadJson());
            } catch (IllegalArgumentException exception) {
                continue;
            }
            if (remaining.match(source.gapKey(), item.aptSeq(), item.aptDong()) != null) {
                continue;
            }
            if (TradeNormalizer.normalize(item) instanceof TradeNormalizer.Invalid invalid) {
                gaps.add(new PendingGap(IngestDataType.TRANSACTION, null, null, source.gapKey(), source.payloadJson(),
                        invalid.reason().name(), invalid.detail(), null));
            } else {
                gaps.add(new PendingGap(IngestDataType.TRANSACTION, null, null, source.gapKey(), source.payloadJson(),
                        GapReasonCode.APARTMENT_NOT_FOUND.name(), RECREATED_DETAIL, ApartmentMatcher.MATCHER_VERSION));
            }
        }
        if (gaps.isEmpty()) {
            return List.of();
        }
        gapRepository.upsertPending(gaps);
        return gapRepository.findPendingTransactionGapIds(gaps.stream().map(PendingGap::gapKey).toList());
    }

    private static void requireAdmin(String actor) {
        if (actor == null || !ADMIN_ACTOR.matcher(actor).matches()) {
            throw new IllegalArgumentException("처리자는 ADMIN:{memberId} 형식이어야 합니다.");
        }
    }

    /**
     * @param exclusionId         {@code CREATED}·{@code ALREADY_EXISTS}면 규칙 id
     * @param ignoredGaps         {@code CREATED}면 IGNORED로 바꾼 PENDING 결손 수
     * @param storedTransactions  {@code EXISTING_TRANSACTIONS_AFFECTED}면 범위 안 저장 거래 수
     */
    public record CreateResult(Status status, Long exclusionId, int ignoredGaps, int storedTransactions) {

        public enum Status {
            CREATED,
            ALREADY_EXISTS,
            EXISTING_TRANSACTIONS_AFFECTED
        }

        static CreateResult created(long exclusionId, int ignoredGaps) {
            return new CreateResult(Status.CREATED, exclusionId, ignoredGaps, 0);
        }

        static CreateResult alreadyExists(long exclusionId) {
            return new CreateResult(Status.ALREADY_EXISTS, exclusionId, 0, 0);
        }

        static CreateResult existingTransactions(int storedTransactions) {
            return new CreateResult(Status.EXISTING_TRANSACTIONS_AFFECTED, null, 0, storedTransactions);
        }
    }

    /**
     * @param reopenedGapIds  PENDING으로 되돌린 결손 id(오름차순)
     * @param recreatedGapIds 범위 안 원문으로 새로 만든 PENDING 결손 id(오름차순, D3)
     */
    public record DeleteResult(Status status, long exclusionId, List<Long> reopenedGapIds, List<Long> recreatedGapIds) {

        public DeleteResult {
            reopenedGapIds = List.copyOf(reopenedGapIds);
            recreatedGapIds = List.copyOf(recreatedGapIds);
        }

        /** 즉시 재처리할 결손 id(되돌린 결손 + 다시 만든 결손, 오름차순). */
        public List<Long> reprocessGapIds() {
            TreeSet<Long> ids = new TreeSet<>(reopenedGapIds);
            ids.addAll(recreatedGapIds);
            return List.copyOf(ids);
        }

        public enum Status {
            DELETED,
            NOT_FOUND,
            ALREADY_DELETED
        }
    }
}
