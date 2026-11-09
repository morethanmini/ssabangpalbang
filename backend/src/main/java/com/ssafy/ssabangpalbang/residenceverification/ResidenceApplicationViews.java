package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.DocumentType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.EndReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.Status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** BE-075 응답. 신청자에게는 결과·사유만 준다(PM-010 역할표). 이름·주소 원문·증빙 URL은 없다. */
public final class ResidenceApplicationViews {

    private ResidenceApplicationViews() {
    }

    public record ApplicationView(
            UUID applicationId,
            long apartmentId,
            String apartmentName,
            DocumentType documentType,
            Status status,
            int round,
            String reasonCode,
            String reasonMessage,
            Instant supplementDueAt,
            Instant submittedAt,
            Instant decidedAt,
            Instant approvedAt,
            Instant validUntil,
            Instant endedAt,
            EndReason endReason
    ) {
    }

    /** 지금 유효한 거주 인증(회원당 1개). */
    public record BadgeView(
            UUID applicationId,
            long apartmentId,
            String apartmentName,
            Instant approvedAt,
            Instant validUntil
    ) {
    }

    /** 내 거주 인증 상태. 둘 다 없으면 null이다. latest는 가장 최근 신청(상태 무관). */
    public record MyView(BadgeView badge, ApplicationView latest) {
    }

    public record AdminListItem(
            UUID applicationId,
            long memberId,
            String nickname,
            long apartmentId,
            String apartmentName,
            DocumentType documentType,
            Status status,
            int round,
            Instant submittedAt,
            Long reviewerAdminId
    ) {
    }

    /**
     * 심사 상세. 원본은 {@code residence-evidence-files/{fileId}/view-url}, 이름은
     * {@code identity-verifications/{identityVerificationRequestId}/verified-name}으로 따로 연다(각각 열람 기록).
     * identityLinked가 false면 승인할 수 없다(보완 사유 IDENTITY_REVERIFY로 새 본인확인을 받는다).
     */
    public record AdminDetail(
            ApplicationView application,
            long memberId,
            String nickname,
            boolean memberActive,
            String apartmentAddress,
            UUID identityVerificationRequestId,
            boolean identityLinked,
            Long reviewerAdminId,
            Boolean nameMatched,
            Boolean addressMatched,
            Boolean recentIssued,
            Boolean issuerVerified,
            List<FileView> files,
            List<EventView> events
    ) {
    }

    /** viewable이 false면 파기됐거나 파기 시각이 지나 원본을 열 수 없다. */
    public record FileView(long fileId, int round, boolean viewable) {
    }

    public record EventView(String action, Long adminId, String reasonCode, Instant createdAt) {
    }
}
