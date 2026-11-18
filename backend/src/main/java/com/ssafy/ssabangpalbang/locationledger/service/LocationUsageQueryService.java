package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerProperties;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import com.ssafy.ssabangpalbang.locationledger.dto.response.AdminLocationUsageItem;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationUsageItem;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationUsageRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 원장 열람(BE-032). 본인은 토큰의 회원 ID로만, 관리자는 REVIEW 권한 + 지정 관리자 목록(Q6=A)으로만 본다.
 *
 * <p>관리자 순서: 입력 검증 → 지정 여부(밖이면 거부 기록 후 403) → 조회 → 열람 기록 커밋 → 응답.
 * 열람 기록을 남기지 못하면 결과를 돌려주지 않는다. 이 서비스는 바깥 트랜잭션을 열지 않는다(기록은 각자 커밋).
 */
@Service
@RequiredArgsConstructor
public class LocationUsageQueryService {

    public static final int MAX_PAGE_SIZE = 50;

    private static final Sort LATEST_FIRST = Sort.by(
            Sort.Order.desc("occurredAt"),
            Sort.Order.desc("id")
    );

    private final LocationUsageRecordRepository repository;
    private final LocationLedgerProperties properties;
    private final LocationLedgerAuditRecorder auditRecorder;

    public PageResponse<LocationUsageItem> getMine(Long memberId, int page, int size) {
        validatePage(page, size);
        int retentionDays = properties.retentionDays();
        return PageResponse.from(find(memberId, page, size)
                .map(record -> LocationUsageItem.from(record, retentionDays)));
    }

    public PageResponse<AdminLocationUsageItem> getForAdmin(
            AdminPrincipal admin,
            String ipAddress,
            Long memberId,
            int page,
            int size
    ) {
        if (memberId == null || memberId < 1) {
            throw invalid("memberId", "회원 ID는 1 이상이어야 합니다.");
        }
        validatePage(page, size);
        if (!properties.isViewer(admin.adminId())) {
            auditRecorder.recordDenied(admin, memberId, ipAddress);
            throw new BusinessException(ErrorCode.LOCATION_LEDGER_VIEWER_REQUIRED);
        }
        int retentionDays = properties.retentionDays();
        PageResponse<AdminLocationUsageItem> response = PageResponse.from(find(memberId, page, size)
                .map(record -> AdminLocationUsageItem.from(record, retentionDays)));
        auditRecorder.recordViewed(admin, memberId, ipAddress);
        return response;
    }

    private Page<LocationUsageRecord> find(Long memberId, int page, int size) {
        return repository.findByMemberId(memberId, PageRequest.of(page, size, LATEST_FIRST));
    }

    private static void validatePage(int page, int size) {
        if (page < 0) {
            throw invalid("page", "페이지 번호는 0 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw invalid("size", "페이지 크기는 1 이상 50 이하이어야 합니다.");
        }
    }

    private static BusinessException invalid(String field, String reason) {
        return new BusinessException(
                ErrorCode.INVALID_INPUT_VALUE,
                Map.of("field", field, "reason", reason)
        );
    }
}
