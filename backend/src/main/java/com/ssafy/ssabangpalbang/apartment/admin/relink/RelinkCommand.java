package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkOperation;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 검증·정규화한 재연결 입력(S15P31F104-226). 이력({@code scope}·{@code target} JSON)에서 다시 만들 수 있어 재시도가 같은 입력으로
 * 실행된다.
 *
 * <ul>
 *   <li>범위: {@code aptSeq}(필수) + {@code aptDong}(''이면 단지 전체) + 계약월 {@code fromYm}~{@code toYm}(포함, 없으면 전체).
 *       계약월은 {@code REMATCH}에만 둘 수 있다. 배포 시 전환은 범위가 {@code match_method='NAME_PARTIAL'} 저장 거래 전체다.</li>
 *   <li>규칙 키는 범위의 {@code (aptSeq, aptDong)}이다. 수정·해제는 규칙 키가 범위와 같아야 한다.</li>
 *   <li>규칙 적용·수정·해제는 기간을 둘 수 없다(2026-10-26 사용자 결정 D2, 400): 저장하는 규칙은 (aptSeq, 동) 전체에 걸리므로
 *       기간을 두면 다음 수집이 기간 밖 거래를 이력 없이 바꾼다. 해제는 D2 삭제 서비스가 그 규칙으로 붙은 거래를 모두 떼어낸다.</li>
 * </ul>
 *
 * @param apartmentId 적용·수정의 대상 아파트
 * @param ruleId      수정·해제할 규칙
 */
public record RelinkCommand(
        RelinkOperation operation,
        String aptSeq,
        String aptDong,
        String fromYm,
        String toYm,
        Long apartmentId,
        Long ruleId,
        String reason
) {

    static final String NAME_PARTIAL = "NAME_PARTIAL";
    private static final DateTimeFormatter YEAR_MONTH = DateTimeFormatter.ofPattern("yyyyMM");
    private static final String YEAR_MONTH_PATTERN = "[0-9]{4}(0[1-9]|1[0-2])";

    public RelinkCommand {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(reason, "reason");
    }

    /** 요청 → 명령. 형식이 맞지 않으면 {@code 400 RELINK_SCOPE_INVALID}({@code data.field}, {@code data.reason}). */
    public static RelinkCommand of(RelinkRequest request) {
        Objects.requireNonNull(request, "request");
        String aptSeq = trim(request.aptSeq());
        if (aptSeq.isEmpty() || aptSeq.length() > 20) {
            throw invalid("aptSeq", "aptSeq는 1~20자여야 합니다.");
        }
        String aptDong = trim(request.aptDong());
        if (aptDong.length() > 30) {
            throw invalid("aptDong", "aptDong은 30자 이하여야 합니다.");
        }
        String fromYm = yearMonth("fromYm", request.fromYm());
        String toYm = yearMonth("toYm", request.toYm());
        if (fromYm != null && toYm != null && fromYm.compareTo(toYm) > 0) {
            throw invalid("fromYm", "fromYm은 toYm보다 늦을 수 없습니다.");
        }
        String reason = reason(request.reason());
        RelinkRequest.Target target = request.target();
        if (target == null) {
            throw invalid("target", "재연결 목표를 입력해 주세요.");
        }
        RelinkOperation operation = operation(target.type());
        Long apartmentId = target.apartmentId();
        Long ruleId = target.ruleId();
        switch (operation) {
            case RULE_APPLY -> {
                require(apartmentId, "target.apartmentId", "RULE_APPLY는 아파트 ID가 필요합니다.");
                forbid(ruleId, "target.ruleId", "RULE_APPLY에는 규칙 ID를 보내지 않습니다.");
                forbidPeriod(fromYm, toYm, "규칙 적용은 (aptSeq, 동) 전체에 걸리는 규칙을 저장하므로 기간을 둘 수 없습니다.");
            }
            case RULE_UPDATE -> {
                require(ruleId, "target.ruleId", "RULE_UPDATE는 규칙 ID가 필요합니다.");
                require(apartmentId, "target.apartmentId", "RULE_UPDATE는 아파트 ID가 필요합니다.");
                forbidPeriod(fromYm, toYm, "규칙 수정은 (aptSeq, 동) 전체에 걸리는 규칙을 바꾸므로 기간을 둘 수 없습니다.");
            }
            case RULE_RELEASE -> {
                require(ruleId, "target.ruleId", "RULE_RELEASE는 규칙 ID가 필요합니다.");
                forbid(apartmentId, "target.apartmentId", "RULE_RELEASE에는 아파트 ID를 보내지 않습니다.");
                forbidPeriod(fromYm, toYm, "규칙 해제는 그 규칙으로 붙은 거래를 모두 떼어내므로 기간을 둘 수 없습니다.");
            }
            case REMATCH -> {
                forbid(apartmentId, "target.apartmentId", "REMATCH에는 아파트 ID를 보내지 않습니다.");
                forbid(ruleId, "target.ruleId", "REMATCH에는 규칙 ID를 보내지 않습니다.");
            }
            default -> throw invalid("target.type", "목표 종류는 RULE_APPLY, RULE_UPDATE, RULE_RELEASE, REMATCH 중 하나여야 합니다.");
        }
        if (apartmentId != null && apartmentId < 1) {
            throw invalid("target.apartmentId", "아파트 ID는 1 이상이어야 합니다.");
        }
        if (ruleId != null && ruleId < 1) {
            throw invalid("target.ruleId", "규칙 ID는 1 이상이어야 합니다.");
        }
        return new RelinkCommand(operation, aptSeq, aptDong, fromYm, toYm, apartmentId, ruleId, reason);
    }

    /** 배포 시 {@code NAME_PARTIAL} 저장 거래 전환. */
    public static RelinkCommand namePartialConversion(String reason) {
        return new RelinkCommand(RelinkOperation.NAME_PARTIAL_CONVERSION, null, null, null, null, null, null,
                reason(reason));
    }

    /** 이력 행 → 명령(재시도). */
    static RelinkCommand fromHistory(
            RelinkOperation operation,
            String aptSeq,
            String aptDong,
            JsonNode scope,
            JsonNode target,
            String reason
    ) {
        return new RelinkCommand(
                operation,
                aptSeq,
                aptDong,
                text(scope, "fromYm"),
                text(scope, "toYm"),
                number(target, "apartmentId"),
                number(target, "ruleId"),
                reason
        );
    }

    public boolean conversion() {
        return operation == RelinkOperation.NAME_PARTIAL_CONVERSION;
    }

    /** 계약일 하한(포함). 없으면 null. */
    LocalDate fromDate() {
        return fromYm == null ? null : YearMonth.parse(fromYm, YEAR_MONTH).atDay(1);
    }

    /** 계약일 상한(제외, toYm 다음 달 1일). 없으면 null. */
    LocalDate toDateExclusive() {
        return toYm == null ? null : YearMonth.parse(toYm, YEAR_MONTH).plusMonths(1).atDay(1);
    }

    /** 범위 JSON. */
    Map<String, Object> scopeJson() {
        Map<String, Object> scope = new LinkedHashMap<>();
        if (conversion()) {
            scope.put("matchMethod", NAME_PARTIAL);
            return scope;
        }
        scope.put("aptSeq", aptSeq);
        scope.put("aptDong", aptDong);
        scope.put("fromYm", fromYm);
        scope.put("toYm", toYm);
        return scope;
    }

    /** 목표 JSON(요청 값). 적용·수정으로 만든 규칙 id는 이력의 {@code rule_id}에 둔다. */
    Map<String, Object> targetJson() {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("type", operation.name());
        if (apartmentId != null) {
            target.put("apartmentId", apartmentId);
        }
        if (ruleId != null) {
            target.put("ruleId", ruleId);
        }
        return target;
    }

    static BusinessException invalid(String field, String reason) {
        return new BusinessException(ErrorCode.RELINK_SCOPE_INVALID, Map.of("field", field, "reason", reason));
    }

    private static RelinkOperation operation(String type) {
        String normalized = trim(type);
        try {
            RelinkOperation operation = RelinkOperation.valueOf(normalized);
            if (operation == RelinkOperation.NAME_PARTIAL_CONVERSION) {
                throw invalid("target.type", "NAME_PARTIAL_CONVERSION은 전환 전용 API로 실행합니다.");
            }
            return operation;
        } catch (IllegalArgumentException exception) {
            throw invalid("target.type", "목표 종류는 RULE_APPLY, RULE_UPDATE, RULE_RELEASE, REMATCH 중 하나여야 합니다.");
        }
    }

    private static String reason(String value) {
        String reason = trim(value);
        if (reason.isEmpty() || reason.length() > 500) {
            throw invalid("reason", "사유는 1~500자여야 합니다.");
        }
        return reason;
    }

    private static String yearMonth(String field, String value) {
        String normalized = trim(value);
        if (normalized.isEmpty()) {
            return null;
        }
        if (!normalized.matches(YEAR_MONTH_PATTERN)) {
            throw invalid(field, field + "은 yyyyMM 형식이어야 합니다.");
        }
        return normalized;
    }

    private static void require(Long value, String field, String reason) {
        if (value == null) {
            throw invalid(field, reason);
        }
    }

    private static void forbid(Long value, String field, String reason) {
        if (value != null) {
            throw invalid(field, reason);
        }
    }

    /** 규칙을 만들거나 바꾸는 작업은 기간을 받지 않는다(2026-10-26 사용자 결정 D2). */
    private static void forbidPeriod(String fromYm, String toYm, String reason) {
        if (fromYm != null || toYm != null) {
            throw invalid(fromYm != null ? "fromYm" : "toYm", reason);
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Long number(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asLong();
    }
}
