package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkRepository.ReviewUpsert;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.LinkReviewStatus;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.LinkReviewRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkReviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminIngestOperations;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Objects;

/**
 * 연결 검수 상태 저장(S15P31F104-226). 연결 = (aptSeq, aptDong, apartmentId), {@code aptDong=''}은 단지 전체 연결이다.
 *
 * <p>저장할 때 확인 근거(지금 매처 버전, 이 연결에 적용되는 살아 있는 수동 규칙 id, 그 aptSeq 원문 최대 id)를 함께 남긴다. 이후 원문이
 * 추가되거나 규칙·매처 버전이 바뀌면 조회가 {@code CONFIRMED}를 {@code STALE}로 보여 준다(저장 값은 바꾸지 않는다, 배치 경로에
 * 트리거를 두지 않기 위해서다). 검수는 거래를 바꾸지 않으므로 적재 잠금을 쓰지 않는다.
 */
@Service
public class TransactionLinkReviewService {

    private static final Logger log = LoggerFactory.getLogger(TransactionLinkReviewService.class);

    private final TransactionLinkRepository linkRepository;

    public TransactionLinkReviewService(TransactionLinkRepository linkRepository) {
        this.linkRepository = Objects.requireNonNull(linkRepository);
    }

    /**
     * @param memberId 인증된 관리자의 관리자 계정 id(BE-071) → {@code ADMIN:{id}}
     * @throws BusinessException 400 상태 값, 404 그 연결의 저장 거래 없음
     */
    public LinkReviewResponse review(LinkReviewRequest request, Long memberId) {
        String aptSeq = RelinkQueryParameters.requiredAptSeq(request.aptSeq());
        String aptDong = RelinkQueryParameters.aptDong(request.aptDong());
        long apartmentId = Objects.requireNonNull(request.apartmentId(), "apartmentId");
        LinkReviewStatus status = RelinkQueryParameters.reviewStatus(request.status());
        if (status == null || !status.storable()) {
            throw RelinkQueryParameters.invalid("status", "검수 상태는 CONFIRMED, ON_HOLD, UNREVIEWED 중 하나여야 합니다.");
        }
        String note = RelinkQueryParameters.blankToNull(request.note());
        if (!linkRepository.linkExists(aptSeq, aptDong, apartmentId)) {
            throw new BusinessException(ErrorCode.TRANSACTION_LINK_NOT_FOUND, Map.of(
                    "aptSeq", aptSeq, "aptDong", aptDong, "apartmentId", apartmentId
            ));
        }
        String reviewer = AdminIngestOperations.actor(memberId);
        String basisMatcherVersion = ApartmentMatcher.MATCHER_VERSION;
        Long basisRuleId = linkRepository.findActiveRuleId(aptSeq, aptDong);
        Long basisSourceMaxId = linkRepository.findSourceMaxId(aptSeq);
        var reviewedAt = linkRepository.upsertReview(new ReviewUpsert(
                aptSeq, aptDong, apartmentId, status, reviewer, note, basisMatcherVersion, basisRuleId, basisSourceMaxId
        ));
        log.info("[admin-link-review] 검수 저장 · aptSeq={} · aptDong={} · apartmentId={} · status={} · reviewer={}",
                aptSeq, aptDong, apartmentId, status, reviewer);
        return new LinkReviewResponse(
                aptSeq,
                aptDong,
                apartmentId,
                status.name(),
                reviewer,
                reviewedAt,
                note,
                basisMatcherVersion,
                basisRuleId,
                basisSourceMaxId
        );
    }
}
