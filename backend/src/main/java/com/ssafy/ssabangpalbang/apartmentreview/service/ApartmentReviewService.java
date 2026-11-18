package com.ssafy.ssabangpalbang.apartmentreview.service;

import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import com.ssafy.ssabangpalbang.apartmentreview.dto.request.ApartmentReviewUpsertRequest;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewListResponse;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewMyResponse;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewSummaryResponse;
import com.ssafy.ssabangpalbang.apartmentreview.repository.ApartmentReviewRepository;
import com.ssafy.ssabangpalbang.apartmentreview.repository.ApartmentReviewRepository.ListRow;
import com.ssafy.ssabangpalbang.apartmentreview.repository.ApartmentReviewRepository.MyRow;
import com.ssafy.ssabangpalbang.apartmentreview.repository.ApartmentReviewRepository.SummaryRow;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import com.ssafy.ssabangpalbang.moderation.text.CommunityTextModerationService;
import com.ssafy.ssabangpalbang.moderation.text.TextModerationResult;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceCertificationBadge;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceCertificationService;
import com.ssafy.ssabangpalbang.visitreview.ApartmentReviewPendingService;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationBadge;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationService;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationService.Subject;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BE-072 아파트 리뷰. 정책은 docs/requirements/PM-025.md(#4 1인 1리뷰, #5 재방문은 수정, #6 500자).
 * 스터디 임장 인증 표시(작성 당시·지금)는 215 2단계({@link VisitCertificationService}), 거주 인증 표시는 218
 * ({@link ResidenceCertificationService})이 계산한다.
 */
@Service
@RequiredArgsConstructor
public class ApartmentReviewService {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final String WITHDRAWN_NICKNAME = "탈퇴한 회원";
    private static final String DEFAULT_CHARACTER_ID = "PALBANG";

    private final ApartmentReviewRepository repository;
    private final CommunityTextModerationService textModerationService;
    private final ApartmentReviewPendingService pendingService;
    private final Clock clock;
    private final UgcRulesAgreementService ugcRulesAgreementService;
    private final VisitCertificationService visitCertificationService;
    private final ResidenceCertificationService residenceCertificationService;

    /** 작성·수정. 같은 요청을 다시 보내도 리뷰는 하나다. 제출하면 215 작성 대기를 완료한다. */
    @Transactional
    public ApartmentReviewMyResponse upsert(Long memberId, Long apartmentId, ApartmentReviewUpsertRequest request) {
        requireApartment(apartmentId);
        BigDecimal rating = requireHalfStep(request.rating());
        String content = normalize(request.content());
        ugcRulesAgreementService.requireWritable(memberId);
        TextModerationResult moderation = textModerationService.inspect(content);
        textModerationService.rejectIfBlocked(moderation);

        long reviewId = repository.upsert(memberId, apartmentId, rating, content, request.experienceType())
                .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_REVIEW_HIDDEN));
        textModerationService.reportIfNeeded(
                moderation, ContentReportTargetType.APARTMENT_REVIEW, reviewId, memberId, content
        );
        pendingService.complete(memberId, apartmentId, reviewId, clock.instant());
        return repository.findMine(memberId, apartmentId)
                .map(row -> toMyResponse(memberId, row))
                .orElseThrow();
    }

    /** 내 리뷰. 없으면 null(앱이 "작성하기"와 "수정하기"를 고른다). */
    @Transactional(readOnly = true)
    public ApartmentReviewMyResponse findMine(Long memberId, Long apartmentId) {
        requireApartment(apartmentId);
        return repository.findMine(memberId, apartmentId)
                .map(row -> toMyResponse(memberId, row))
                .orElse(null);
    }

    /** 지울 리뷰가 없어도 성공으로 본다(재전송). 숨긴 리뷰는 409(수정과 같다). 작성 대기는 다시 만들지 않는다. */
    @Transactional
    public void deleteMine(Long memberId, Long apartmentId) {
        requireApartment(apartmentId);
        if (repository.deleteMine(memberId, apartmentId) == 0 && repository.findMine(memberId, apartmentId).isPresent()) {
            throw new BusinessException(ErrorCode.APARTMENT_REVIEW_HIDDEN);
        }
    }

    @Transactional(readOnly = true)
    public ApartmentReviewListResponse list(
            Long viewerId,
            Long apartmentId,
            ApartmentReviewExperienceType experienceType,
            Long cursor,
            int size
    ) {
        requireApartment(apartmentId);
        List<ListRow> fetched = repository.findPublished(apartmentId, experienceType, viewerId, cursor, size + 1);
        boolean hasNext = fetched.size() > size;
        List<ListRow> page = hasNext ? fetched.subList(0, size) : fetched;
        List<Subject> subjects = page.stream().map(row -> new Subject(row.memberId(), row.writtenAt())).toList();
        Map<Long, VisitCertificationBadge> badges = visitCertificationService.badgesFor(apartmentId, subjects);
        Map<Long, ResidenceCertificationBadge> residenceBadges =
                residenceCertificationService.badgesFor(apartmentId, subjects);
        List<ApartmentReviewListResponse.Item> content = page.stream()
                .map(row -> toItem(row, viewerId,
                        badges.getOrDefault(row.memberId(), VisitCertificationBadge.NONE),
                        residenceBadges.getOrDefault(row.memberId(), ResidenceCertificationBadge.NONE)))
                .toList();
        Long nextCursor = hasNext ? page.get(page.size() - 1).id() : null;
        return new ApartmentReviewListResponse(content, nextCursor, hasNext);
    }

    @Transactional(readOnly = true)
    public ApartmentReviewSummaryResponse summarize(Long apartmentId, ApartmentReviewExperienceType experienceType) {
        requireApartment(apartmentId);
        SummaryRow row = repository.summarize(apartmentId, experienceType);
        Map<String, Long> counts = new LinkedHashMap<>();
        for (int star = 1; star <= 5; star++) {
            counts.put(String.valueOf(star), row.starCounts().get(star - 1));
        }
        return new ApartmentReviewSummaryResponse(row.reviewCount(), row.averageRating(), counts);
    }

    private void requireApartment(Long apartmentId) {
        if (!repository.apartmentExists(apartmentId)) {
            throw new BusinessException(ErrorCode.APARTMENT_NOT_FOUND);
        }
    }

    /** 범위(1~5)는 요청 검증이 본다. 여기서는 0.5 단위만 확인한다. */
    static BigDecimal requireHalfStep(BigDecimal rating) {
        if (rating.multiply(TWO).stripTrailingZeros().scale() > 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return rating;
    }

    private static String normalize(String content) {
        return content == null || content.isBlank() ? null : content.strip();
    }

    private ApartmentReviewMyResponse toMyResponse(Long memberId, MyRow row) {
        return new ApartmentReviewMyResponse(
                row.id(), row.apartmentId(), row.rating(), row.content(), row.experienceType(),
                row.status(), row.edited(), row.createdAt(),
                visitCertificationService.badgeFor(row.apartmentId(), memberId, row.writtenAt()),
                residenceCertificationService.badgeFor(row.apartmentId(), memberId, row.writtenAt())
        );
    }

    private static ApartmentReviewListResponse.Item toItem(
            ListRow row,
            Long viewerId,
            VisitCertificationBadge badge,
            ResidenceCertificationBadge residenceBadge
    ) {
        ApartmentReviewListResponse.Author author = row.authorActive()
                ? new ApartmentReviewListResponse.Author(
                        row.memberId(), row.nickname(), row.profileImageUrl(), row.selectedCharacterId())
                : new ApartmentReviewListResponse.Author(null, WITHDRAWN_NICKNAME, null, DEFAULT_CHARACTER_ID);
        return new ApartmentReviewListResponse.Item(
                row.id(), row.rating(), row.content(), row.experienceType(), row.edited(), row.createdAt(),
                author, viewerId.equals(row.memberId()), badge, residenceBadge
        );
    }
}
