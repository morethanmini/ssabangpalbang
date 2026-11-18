package com.ssafy.ssabangpalbang.residenceevidence.dto.response;

import java.time.Instant;

/** 관리자 증빙 열람 URL. {@code toString()}은 서명 URL을 가린다. */
public record ResidenceEvidenceViewUrlResponse(
        long fileId,
        String viewUrl,
        Instant expiresAt
) {

    @Override
    public String toString() {
        return "ResidenceEvidenceViewUrlResponse[fileId=" + fileId + ", viewUrl=redacted, expiresAt=" + expiresAt + "]";
    }
}
