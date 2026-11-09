package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.DocumentType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.RejectReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.SupplementReason;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** BE-075 요청 본문. 이름·회원 ID·성공 여부는 받지 않는다(본인확인 결과는 서버 요청 ID로만 잇는다). */
public final class ResidenceApplicationRequests {

    private ResidenceApplicationRequests() {
    }

    public record ReserveUpload(@NotBlank String contentType, @Positive long sizeBytes) {
    }

    public record Submit(
            @NotNull @Positive Long apartmentId,
            @NotNull DocumentType documentType,
            @NotNull @Size(min = 1, max = 3) List<@NotNull @Positive Long> evidenceFileIds,
            @NotNull UUID identityVerificationRequestId
    ) {
    }

    /** 보완 재제출. 본인확인 ID는 보완 사유가 IDENTITY_REVERIFY일 때만 새로 보낸다. */
    public record Resubmit(
            @NotNull @Size(min = 1, max = 3) List<@NotNull @Positive Long> evidenceFileIds,
            UUID identityVerificationRequestId
    ) {
    }

    public record Supplement(@NotNull SupplementReason reasonCode, @Size(max = 200) String message) {
    }

    /** 네 항목이 모두 true여야 승인한다(PM-010 "하나라도 없으면 승인하지 않는다"). */
    public record Approve(
            @NotNull Boolean nameMatched,
            @NotNull Boolean addressMatched,
            @NotNull Boolean recentIssued,
            @NotNull Boolean issuerVerified
    ) {
    }

    public record Reject(
            @NotNull RejectReason reasonCode,
            @Size(max = 200) String message,
            Boolean nameMatched,
            Boolean addressMatched,
            Boolean recentIssued,
            Boolean issuerVerified
    ) {
    }

    public record AdminRevoke(@NotNull RejectReason reasonCode, @Size(max = 200) String message) {
    }
}
