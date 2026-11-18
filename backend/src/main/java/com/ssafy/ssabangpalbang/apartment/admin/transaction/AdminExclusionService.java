package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.ExclusionCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionCreateResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository.RuleRow;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionScope;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionService;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionService.CreateResult;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionService.DeleteResult;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionTarget;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 관리자 결손 제외 규칙 생성·목록·해제(S15P31F104-207). 변경은 적재 Job과 배타로 실행한다({@link AdminIngestOperations}).
 *
 * <ul>
 *   <li>생성: {@code TRANSACTION}은 결손 id로 그 결손의 {@code gap_key}를, {@code COMPLEX}는 aptSeq(+동)을 대상으로 한다. 범위 안에
 *       이미 저장된 거래가 있으면 409(226). 같은 대상의 살아 있는 규칙이 있으면 그 규칙을 돌려준다({@code created=false}).
 *       범위 안 PENDING 결손은 IGNORED(규칙 id 기록)가 된다.</li>
 *   <li>해제: 규칙 소프트 삭제 + 그 규칙으로 IGNORED된 결손을 PENDING으로 되돌림 + 범위 안 원문으로 PENDING 결손 재생성(D3, 커밋)
 *       → 되돌린 결손과 다시 만든 결손을 함께 즉시 재처리.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class AdminExclusionService {

    private final IngestExclusionService exclusionService;
    private final IngestExclusionRuleRepository ruleRepository;
    private final IngestGapRepository gapRepository;
    private final AdminTransactionGapRepository repository;
    private final AdminIngestOperations operations;

    /**
     * @throws BusinessException 400 범위·대상 형식, 404 결손 없음, 409 저장 거래 있음·적재 실행 중
     */
    public ExclusionCreateResponse create(ExclusionCreateRequest request, Long memberId) {
        IngestExclusionScope scope = scope(request.scope());
        String reason = request.reason() == null ? "" : request.reason().trim();
        if (reason.isEmpty()) {
            throw AdminTransactionQueryParameters.invalid("reason", "제외 사유를 입력해 주세요.");
        }
        String aptSeq = AdminTransactionQueryParameters.blankToNull(request.aptSeq());
        String aptDong = AdminTransactionQueryParameters.blankToNull(request.aptDong());
        if (scope == IngestExclusionScope.TRANSACTION) {
            if (request.gapId() == null) {
                throw AdminTransactionQueryParameters.invalid("gapId", "TRANSACTION 범위는 결손 ID가 필요합니다.");
            }
            if (aptSeq != null || aptDong != null) {
                throw AdminTransactionQueryParameters.invalid("aptSeq", "TRANSACTION 범위에는 aptSeq·aptDong을 보내지 않습니다.");
            }
        } else {
            if (aptSeq == null) {
                throw AdminTransactionQueryParameters.invalid("aptSeq", "COMPLEX 범위는 aptSeq가 필요합니다.");
            }
            if (request.gapId() != null) {
                throw AdminTransactionQueryParameters.invalid("gapId", "COMPLEX 범위에는 결손 ID를 보내지 않습니다.");
            }
        }
        String actor = AdminIngestOperations.actor(memberId);
        return operations.exclusive("exclusion-create", () -> {
            IngestExclusionTarget target = scope == IngestExclusionScope.TRANSACTION
                    ? IngestExclusionTarget.transaction(gapRepository.findTransactionGap(request.gapId())
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.INGEST_GAP_NOT_FOUND, Map.of("gapId", request.gapId())
                    ))
                    .gapKey())
                    : IngestExclusionTarget.complex(aptSeq, aptDong);
            CreateResult result = exclusionService.create(target, reason, actor);
            return switch (result.status()) {
                case CREATED -> new ExclusionCreateResponse(result.exclusionId(), true, result.ignoredGaps());
                case ALREADY_EXISTS -> new ExclusionCreateResponse(result.exclusionId(), false, 0);
                case EXISTING_TRANSACTIONS_AFFECTED -> throw new BusinessException(
                        ErrorCode.EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED,
                        Map.of("existingTransactions", result.storedTransactions())
                );
            };
        });
    }

    public List<ExclusionItem> getExclusions(boolean includeDeleted) {
        List<RuleRow> rules = ruleRepository.findAll(includeDeleted);
        Map<Long, Integer> ignored = repository.countIgnoredGapsByExclusion(rules.stream().map(RuleRow::id).toList());
        return rules.stream()
                .map(rule -> new ExclusionItem(
                        rule.id(),
                        rule.target().scope().name(),
                        rule.target().gapKey(),
                        rule.target().aptSeq(),
                        rule.target().aptDong(),
                        rule.reason(),
                        rule.createdBy(),
                        rule.createdAt(),
                        rule.deletedAt(),
                        rule.deletedBy(),
                        ignored.getOrDefault(rule.id(), 0)
                ))
                .toList();
    }

    /**
     * @throws BusinessException 404 규칙 없음, 409 적재 실행 중
     */
    public ExclusionDeleteResponse delete(long exclusionId, Long memberId) {
        String actor = AdminIngestOperations.actor(memberId);
        return operations.exclusive("exclusion-delete", () -> {
            DeleteResult result = exclusionService.delete(exclusionId, actor);
            return switch (result.status()) {
                case NOT_FOUND -> throw new BusinessException(
                        ErrorCode.EXCLUSION_NOT_FOUND, Map.of("exclusionId", exclusionId)
                );
                case ALREADY_DELETED -> new ExclusionDeleteResponse(
                        exclusionId, result.status().name(), 0, 0, ReprocessSummary.notRun()
                );
                case DELETED -> new ExclusionDeleteResponse(
                        exclusionId,
                        result.status().name(),
                        result.reopenedGapIds().size(),
                        result.recreatedGapIds().size(),
                        result.reprocessGapIds().isEmpty()
                                ? ReprocessSummary.notRun()
                                : operations.reprocess(ReprocessScope.byGapIds(result.reprocessGapIds()), actor)
                );
            };
        });
    }

    private static IngestExclusionScope scope(String value) {
        String normalized = AdminTransactionQueryParameters.blankToNull(value);
        if (normalized == null) {
            throw AdminTransactionQueryParameters.invalid("scope", "제외 범위를 입력해 주세요.");
        }
        try {
            return IngestExclusionScope.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw AdminTransactionQueryParameters.invalid("scope", "제외 범위는 TRANSACTION 또는 COMPLEX여야 합니다.");
        }
    }
}
