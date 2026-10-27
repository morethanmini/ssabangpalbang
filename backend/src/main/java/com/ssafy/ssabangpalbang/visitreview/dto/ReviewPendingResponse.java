package com.ssafy.ssabangpalbang.visitreview.dto;

import java.time.Instant;
import java.util.List;

/** 리뷰 작성 대기 목록 응답(초안 계약 — FE-037 확인 전). */
public record ReviewPendingResponse(List<Item> items) {

    public record Item(
            long pendingId, long apartmentId, String apartmentName,
            long studyId, long fieldSessionId, Instant endedAt
    ) {
    }
}
