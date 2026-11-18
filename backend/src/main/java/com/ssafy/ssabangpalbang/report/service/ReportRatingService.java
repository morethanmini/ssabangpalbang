package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRankingResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRatingResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportRatingRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportRatingRepository.RankingRow;
import com.ssafy.ssabangpalbang.report.repository.ReportRatingRepository.SummaryRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * MENTOR-02 공개 리포트 별점과 TOP10 랭킹. 살아 있는 공개본에만 별점을 남기고, 그 스터디 사람은 자기 리포트를 평가하지 못한다.
 * 랭킹은 평가 MIN_RATING_COUNT건 이상만 넣고, 하나도 없으면 순위를 만들지 않는다(insufficient).
 */
@Service
@RequiredArgsConstructor
public class ReportRatingService {

    static final int MIN_RATING_COUNT = 3;
    static final int RANKING_LIMIT = 10;

    private final MemberRepository memberRepository;
    private final ReportPublicationRepository publicationRepository;
    private final ReportRatingRepository repository;

    @Transactional(readOnly = true)
    public ReportRatingResponse get(Long memberId, Long publicationId) {
        validateActiveMember(memberId);
        return summary(liveReportId(publicationId), memberId);
    }

    @Transactional
    public ReportRatingResponse rate(Long memberId, Long publicationId, int score) {
        validateActiveMember(memberId);
        Long reportId = liveReportId(publicationId);
        if (repository.isInsider(reportId, memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        repository.upsert(reportId, memberId, score);
        return summary(reportId, memberId);
    }

    /** 남긴 별점이 없어도 성공한다. */
    @Transactional
    public ReportRatingResponse unrate(Long memberId, Long publicationId) {
        validateActiveMember(memberId);
        Long reportId = liveReportId(publicationId);
        repository.delete(reportId, memberId);
        return summary(reportId, memberId);
    }

    @Transactional(readOnly = true)
    public ReportRankingResponse ranking(Long memberId, String cityCode, String districtCode) {
        validateActiveMember(memberId);
        if (cityCode != null && districtCode != null && !districtCode.startsWith(cityCode)) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    Map.of("field", "districtCode", "reason", "시군구 코드가 시도 코드에 속하지 않습니다.")
            );
        }
        List<RankingRow> rows = repository.findRanking(cityCode, districtCode, MIN_RATING_COUNT, RANKING_LIMIT);
        List<ReportRankingResponse.Item> items = IntStream.range(0, rows.size())
                .mapToObj(i -> toItem(i + 1, rows.get(i)))
                .toList();
        return new ReportRankingResponse(cityCode, districtCode, MIN_RATING_COUNT, items.isEmpty(), items);
    }

    /** 철회·운영자 숨김·원본 스터디 삭제·취소된 공개본은 없는 것으로 본다(공개본 조회와 같은 404). */
    private Long liveReportId(Long publicationId) {
        return publicationRepository.findPublished(publicationId)
                .map(ReportPublicationRepository.PublicationRow::reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
    }

    private ReportRatingResponse summary(Long reportId, Long memberId) {
        SummaryRow row = repository.summarize(reportId);
        return new ReportRatingResponse(
                round(row.averageScore()),
                row.ratingCount(),
                repository.findScore(reportId, memberId).orElse(null),
                !repository.isInsider(reportId, memberId)
        );
    }

    private static ReportRankingResponse.Item toItem(int rank, RankingRow row) {
        return new ReportRankingResponse.Item(
                rank,
                row.publicationId(),
                row.reportId(),
                row.title(),
                row.apartmentId(),
                row.apartmentName(),
                row.districtCode(),
                row.districtName(),
                row.visitedOn(),
                row.publishedAt(),
                round(row.averageScore()),
                row.ratingCount()
        );
    }

    private static BigDecimal round(BigDecimal value) {
        return value == null ? null : value.setScale(1, RoundingMode.HALF_UP);
    }

    private void validateActiveMember(Long memberId) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }
}
