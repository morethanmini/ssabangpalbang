package com.ssafy.ssabangpalbang.residenceverification;

import java.util.Set;

/** residence_application의 값 목록(V109 CHECK와 같다). 정책은 PM-010 "거주 증빙 심사"·PM-025 #3. */
public final class ResidenceApplicationTypes {

    private ResidenceApplicationTypes() {
    }

    public enum Status {
        SUBMITTED, IN_REVIEW, SUPPLEMENT_REQUESTED, APPROVED, REJECTED, EXPIRED, REVOKED, CANCELED;

        /** 회원당 1개만 있을 수 있는 열린 신청. */
        public static final Set<Status> OPEN = Set.of(SUBMITTED, IN_REVIEW, SUPPLEMENT_REQUESTED);
        /** 심사자가 결정(보완 요청·승인·반려)할 수 있는 상태. */
        public static final Set<Status> DECIDABLE = Set.of(SUBMITTED, IN_REVIEW);
    }

    /** 본인 명의 우편물 사진, 관리비·가스·전기 앱 고지·청구 캡처. */
    public enum DocumentType {
        MAIL, BILL_CAPTURE
    }

    /** 보완 요청 사유. IDENTITY_REVERIFY는 DB 복원 등으로 본인확인 연결이 없을 때 새 본인확인을 받는다. */
    public enum SupplementReason {
        UNREADABLE, UNMASKED_SENSITIVE, MISSING_INFO, IDENTITY_REVERIFY, OTHER
    }

    /** 반려·심사자 회수 사유(PM-010 대조 기준: 이름·주소·최근 3개월·발행기관, 가족 명의·이름 누락 불가). */
    public enum RejectReason {
        NAME_MISMATCH, NAME_MISSING, FAMILY_NAME, ADDRESS_MISMATCH, OUTDATED, ISSUER_INVALID, REUSE_SUSPECTED, OTHER
    }

    /** 배지가 끝난 이유. ADMIN_REVOKED만 리뷰의 "작성 당시 인증"까지 없앤다(나머지는 PM-025 #3대로 유지). */
    public enum EndReason {
        EXPIRED, MOVED_OUT, REPLACED, ADMIN_REVOKED
    }
}
