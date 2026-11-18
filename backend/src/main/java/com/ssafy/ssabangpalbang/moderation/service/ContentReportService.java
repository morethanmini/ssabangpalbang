package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.ContentReportResponse;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository.NewReport;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportTargetReader;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportTargetReader.Target;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * BE-019 신고 접수·BE-020 중복 방지.
 *
 * <p>신고 건수만으로 피신고자를 제재하지 않는다. 판정과 조치는 관리자 기능(BE-022)이 맡는다.
 */
@Service
@RequiredArgsConstructor
public class ContentReportService {

    private final ContentReportRepository contentReportRepository;
    private final ContentReportTargetReader targetReader;
    private final ContentReportRateLimiter rateLimiter;

    @Transactional
    public ContentReportResponse create(Long reporterId, ContentReportCreateRequest request) {
        if (!rateLimiter.tryAcquire(reporterId)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }

        String targetPart = request.normalizedTargetPart();
        Target target = targetReader.read(request.targetType(), request.targetId(), targetPart, reporterId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND
                ));
        if (reporterId.equals(target.ownerId())) {
            throw new BusinessException(ErrorCode.CONTENT_REPORT_SELF_TARGET);
        }

        String description = request.normalizedDescription();
        return contentReportRepository.insertIfAbsent(new NewReport(
                        reporterId,
                        request.targetType(),
                        request.targetId(),
                        targetPart,
                        target.ownerId(),
                        request.reason(),
                        description,
                        target.snapshot(),
                        target.generationSnapshotJson()
                ))
                .flatMap(contentReportRepository::findById)
                .map(created -> ContentReportResponse.of(created, false))
                .orElseGet(() -> ContentReportResponse.of(
                        contentReportRepository.refreshIfReceived(
                                reporterId,
                                request.targetType(),
                                request.targetId(),
                                targetPart,
                                request.reason(),
                                description
                        ),
                        true
                ));
    }

    /** 다른 회원의 신고는 없는 것과 같게 404로 응답한다. */
    @Transactional(readOnly = true)
    public ContentReportResponse get(Long reporterId, Long reportId) {
        return contentReportRepository.findByIdAndReporter(reportId, reporterId)
                .map(row -> ContentReportResponse.of(row, false))
                .orElseThrow(() -> new BusinessException(ErrorCode.CONTENT_REPORT_NOT_FOUND));
    }
}
