package com.ssafy.ssabangpalbang.batch.matching;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestDataType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.PendingGap;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository.AttachedTransaction;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository.RuleRow;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 수동 매칭 규칙 삭제(2026-10-21 사용자 결정 D2). 관리자 화면·API(207)가 호출하는 서비스 메서드만 제공한다.
 *
 * <p>한 트랜잭션에서 다음을 한다.
 * <ol>
 *   <li>규칙을 소프트 삭제한다({@code deleted_at}). 지운 규칙은 매처가 "그 aptSeq(+동) 거래를 이 아파트에 자동 매칭하지
 *       않는다"는 표시로 쓴다(docs/BATCH_INGEST.md 9.2).</li>
 *   <li>그 규칙({@code MANUAL_RULE})으로 붙어 있던 실거래를 단지에서 떼어낸다. {@code apartment_id}가 NOT NULL이라
 *       행을 삭제하고, 같은 거래를 {@code ingest_gap} PENDING({@code APARTMENT_NOT_FOUND}, {@code gap_key} = 저장돼 있던
 *       {@code dedup_key})으로 기록한다.</li>
 * </ol>
 *
 * <p>결손 payload는 저장돼 있던 행 값으로 다시 만든다(160 payload 계약 필드, {@code TradePayloadReader}가 읽는 형식).
 * 원본 API 항목은 남아 있지 않으므로 단지명·도로명은 넣지 않고, 매처 형식 검사를 통과하도록 {@code sggCd}·{@code umdCd}는
 * 붙어 있던 아파트의 법정동코드에서 가져온다. 그래서 재처리(161)는 같은 키의 살아 있는 수동 규칙이 새로 생기면 다시 저장하고,
 * 규칙이 없으면 {@code APARTMENT_NOT_FOUND}로 남긴다. 그 월을 다시 수집하면 API 원문으로 자동 매칭을 다시 시도한다.
 *
 * <p>예외: 아파트 {@code legal_dong_code}가 NULL이거나 10자리 숫자가 아니면 payload에 {@code umdCd}가 없다
 * ({@code district_code}도 5자리 숫자가 아니면 {@code sggCd}도 없다). 매처는 형식 검사를 수동 규칙보다 먼저 하므로 같은 키의
 * 규칙을 다시 만들어도 재처리는 {@code INVALID_FIELD}로 다시 실패하고, 그 월을 다시 수집해야 풀린다
 * (docs/BATCH_INGEST.md 9.7).
 *
 * <p>호출 조건: 수집 Job이 실행 중이면 그 Job의 스냅샷(Job 시작 시점)에는 지운 규칙이 아직 살아 있어, 그 Job이 같은 거래를
 * 다시 붙이고 결손을 닫을 수 있다. 다음 수집에서 다시 떼어진다(같은 거래가 그 아파트로 자동 매칭되면 지운 규칙이 막는다).
 */
@Service
@RequiredArgsConstructor
public class ApartmentMatchRuleDeletionService {

    // V38 ck_ingest_gap_resolved_by의 관리자 형식. 규칙 삭제는 관리자만 한다.
    private static final Pattern ADMIN_ACTOR = Pattern.compile("^ADMIN:[0-9]+$");
    private static final Pattern LEGAL_DONG_CODE = Pattern.compile("[0-9]{10}");
    private static final Pattern DISTRICT_CODE = Pattern.compile("[0-9]{5}");
    // 실거래 API 해제일 원문 형식(TradeNormalizer와 같은 yy.MM.dd)
    private static final DateTimeFormatter CANCELLATION_DAY = DateTimeFormatter.ofPattern("yy.MM.dd");
    // 실거래 API 해제 여부 원문 값. TradeNormalizer는 비어 있지 않으면 해제로 본다.
    private static final String CANCELED_TYPE = "O";

    private static final Logger log = LoggerFactory.getLogger(ApartmentMatchRuleDeletionService.class);

    private final ApartmentMatchRuleRepository ruleRepository;
    private final TransactionUpsertRepository transactionRepository;
    private final IngestGapRepository gapRepository;
    private final ObjectMapper objectMapper;

    /**
     * 규칙을 소프트 삭제하고 그 규칙으로 붙어 있던 실거래를 떼어내 결손으로 남긴다.
     *
     * @param ruleId    {@code apartment_match_rule.id}
     * @param deletedBy {@code ADMIN:{memberId}}. 로그와 결손 {@code reason_detail}에 남긴다
     * @throws IllegalArgumentException {@code deletedBy} 형식이 다를 때(아무것도 바꾸지 않는다)
     */
    @Transactional
    public RuleDeletionResult delete(long ruleId, String deletedBy) {
        if (deletedBy == null || !ADMIN_ACTOR.matcher(deletedBy).matches()) {
            throw new IllegalArgumentException("deletedBy는 ADMIN:{memberId} 형식이어야 합니다.");
        }
        Optional<RuleRow> found = ruleRepository.lockById(ruleId);
        if (found.isEmpty()) {
            return new RuleDeletionResult(RuleDeletionResult.Status.NOT_FOUND, ruleId, 0);
        }
        RuleRow rule = found.get();
        if (rule.deleted()) {
            return new RuleDeletionResult(RuleDeletionResult.Status.ALREADY_DELETED, ruleId, 0);
        }
        ruleRepository.softDelete(ruleId);

        List<AttachedTransaction> attached = ruleRepository.lockAttachedTransactions(rule);
        String detail = "수동 매칭 규칙 삭제로 단지 연결을 해제했습니다(ruleId=" + ruleId
                + ", apartmentId=" + rule.apartmentId() + ", deletedBy=" + deletedBy + ")";
        List<PendingGap> gaps = attached.stream()
                .map(transaction -> new PendingGap(
                        IngestDataType.TRANSACTION,
                        null,
                        null,
                        transaction.dedupKey(),
                        toJson(payload(transaction)),
                        GapReasonCode.APARTMENT_NOT_FOUND.name(),
                        detail,
                        null
                ))
                .toList();
        int deleted = transactionRepository.deleteByDedupKeys(
                attached.stream().map(AttachedTransaction::dedupKey).toList()
        );
        if (deleted != attached.size()) {
            // 잠근 행이라 일어나면 안 된다. 일부만 떼어진 채 커밋하지 않는다.
            throw new IllegalStateException("떼어낸 실거래 수가 다릅니다: expected=" + attached.size() + ", actual=" + deleted);
        }
        gapRepository.upsertPending(gaps);
        log.info("[batch-matching] 수동 매칭 규칙 삭제 · ruleId={} · apartmentId={} · 떼어낸 실거래 {}건 · deletedBy={}",
                ruleId, rule.apartmentId(), deleted, deletedBy);
        return new RuleDeletionResult(RuleDeletionResult.Status.DELETED, ruleId, deleted);
    }

    /**
     * 저장돼 있던 행 값 → 160 payload 계약 필드(값 있는 것만). 226 재연결 엔진이 원문 없는 거래를 떼어낼 때도 같은 형식을 쓴다.
     */
    public static Map<String, String> payload(AttachedTransaction transaction) {
        Map<String, String> payload = new TreeMap<>();
        String legalDongCode = trim(transaction.legalDongCode());
        String districtCode = trim(transaction.districtCode());
        if (LEGAL_DONG_CODE.matcher(legalDongCode).matches()) {
            payload.put("sggCd", legalDongCode.substring(0, 5));
            payload.put("umdCd", legalDongCode.substring(5));
        } else if (DISTRICT_CODE.matcher(districtCode).matches()) {
            payload.put("sggCd", districtCode);
        }
        put(payload, "aptSeq", transaction.aptSeq());
        put(payload, "aptDong", transaction.aptDong());
        LocalDate dealDate = transaction.dealDate();
        payload.put("dealYear", Integer.toString(dealDate.getYear()));
        payload.put("dealMonth", Integer.toString(dealDate.getMonthValue()));
        payload.put("dealDay", Integer.toString(dealDate.getDayOfMonth()));
        if (transaction.price() != null) {
            payload.put("dealAmount", Long.toString(transaction.price()));
        }
        if (transaction.exclusiveArea() != null) {
            payload.put("excluUseAr", transaction.exclusiveArea().toPlainString());
        }
        if (transaction.floor() != null) {
            payload.put("floor", transaction.floor().toString());
        }
        if (transaction.canceled()) {
            payload.put("cdealType", CANCELED_TYPE);
            if (transaction.canceledDate() != null) {
                payload.put("cdealDay", transaction.canceledDate().format(CANCELLATION_DAY));
            }
        }
        return payload;
    }

    private String toJson(Map<String, String> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("결손 payload를 JSON으로 바꾸지 못했습니다.", exception);
        }
    }

    private static void put(Map<String, String> payload, String key, String value) {
        String trimmed = trim(value);
        if (!trimmed.isEmpty()) {
            payload.put(key, trimmed);
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * @param status               {@code DELETED}(이번에 지움), {@code NOT_FOUND}(규칙 없음), {@code ALREADY_DELETED}(이미 지운
     *                             규칙, 아무것도 바꾸지 않음)
     * @param detachedTransactions 단지에서 떼어내 결손으로 남긴 실거래 수
     */
    public record RuleDeletionResult(Status status, long ruleId, int detachedTransactions) {

        public enum Status {
            DELETED,
            NOT_FOUND,
            ALREADY_DELETED
        }
    }
}
