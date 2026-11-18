package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository.HistoryRow;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkHistoryItem;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkItemResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 재연결 이력·항목 조회(S15P31F104-226). 데이터를 바꾸지 않는다. */
@Service
public class TransactionRelinkHistoryService {

    private final TransactionRelinkRepository relinkRepository;
    private final ObjectMapper objectMapper;

    public TransactionRelinkHistoryService(TransactionRelinkRepository relinkRepository, ObjectMapper objectMapper) {
        this.relinkRepository = Objects.requireNonNull(relinkRepository);
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    /** 최근 이력부터. {@code aptSeq}·{@code status}가 비면 거르지 않는다. */
    public PageResponse<RelinkHistoryItem> getHistories(String aptSeq, String status, Integer page, Integer size) {
        String normalizedAptSeq = RelinkQueryParameters.aptSeq(aptSeq);
        String normalizedStatus = RelinkQueryParameters.relinkStatus(status);
        int pageNumber = RelinkQueryParameters.page(page);
        int pageSize = RelinkQueryParameters.size(size);
        long total = relinkRepository.countHistories(normalizedAptSeq, normalizedStatus);
        List<RelinkHistoryItem> content = relinkRepository.findHistories(
                        normalizedAptSeq, normalizedStatus, pageSize, (long) pageNumber * pageSize
                ).stream()
                .map(this::item)
                .toList();
        return new PageResponse<>(content, total, pageNumber, pageSize, RelinkQueryParameters.totalPages(total, pageSize));
    }

    /** @throws BusinessException 404 이력 없음 */
    public RelinkHistoryItem getHistory(long historyId) {
        return relinkRepository.findHistory(historyId)
                .map(this::item)
                .orElseThrow(() -> notFound(historyId));
    }

    /** 항목(id 오름차순 = 처리 순서). @throws BusinessException 404 이력 없음 */
    public PageResponse<RelinkItemResponse> getItems(long historyId, Integer page, Integer size) {
        if (relinkRepository.findHistory(historyId).isEmpty()) {
            throw notFound(historyId);
        }
        int pageNumber = RelinkQueryParameters.page(page);
        int pageSize = RelinkQueryParameters.size(size);
        long total = relinkRepository.countItems(historyId);
        List<RelinkItemResponse> content = relinkRepository.findItems(historyId, pageSize, (long) pageNumber * pageSize)
                .stream()
                .map(row -> new RelinkItemResponse(
                        row.id(),
                        row.transactionId(),
                        row.dedupKey(),
                        row.beforeApartmentId(),
                        row.afterApartmentId(),
                        row.beforeMatchMethod(),
                        row.afterMatchMethod(),
                        row.result(),
                        row.gapReasonCode(),
                        row.createdAt()
                ))
                .toList();
        return new PageResponse<>(content, total, pageNumber, pageSize, RelinkQueryParameters.totalPages(total, pageSize));
    }

    private RelinkHistoryItem item(HistoryRow row) {
        return new RelinkHistoryItem(
                row.id(),
                row.operation().name(),
                row.aptSeq(),
                row.aptDong(),
                tree(row.scopeJson()),
                tree(row.targetJson()),
                row.reason(),
                row.status().name(),
                counts(row.countsJson()),
                row.ruleId(),
                row.ruleChanged(),
                row.transactionsDone(),
                row.recoveryDone(),
                row.attemptCount(),
                row.requestedBy(),
                row.startedAt(),
                row.finishedAt(),
                row.lastError()
        );
    }

    private RelinkCounts counts(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return RelinkCounts.EMPTY;
        }
        try {
            return objectMapper.readValue(json, RelinkCounts.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("재연결 건수 JSON을 읽지 못했습니다.", exception);
        }
    }

    private JsonNode tree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            return objectMapper.createObjectNode();
        }
    }

    private static BusinessException notFound(long historyId) {
        return new BusinessException(ErrorCode.RELINK_HISTORY_NOT_FOUND, Map.of("historyId", historyId));
    }
}
