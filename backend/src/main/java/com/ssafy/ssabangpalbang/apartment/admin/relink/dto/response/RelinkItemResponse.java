package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import java.time.OffsetDateTime;

/**
 * 재연결 항목 1건(S15P31F104-226). 떼어낸 거래는 행이 없으므로 {@code dedupKey}로 결손·원문을 찾는다.
 *
 * @param transactionId 판정 당시 {@code apartment_transaction.id}(규칙 해제로 떼어낸 거래는 null)
 * @param gapReasonCode DETACHED일 때 남긴 결손 사유
 */
public record RelinkItemResponse(
        long itemId,
        Long transactionId,
        String dedupKey,
        Long beforeApartmentId,
        Long afterApartmentId,
        String beforeMatchMethod,
        String afterMatchMethod,
        String result,
        String gapReasonCode,
        OffsetDateTime createdAt
) {
}
