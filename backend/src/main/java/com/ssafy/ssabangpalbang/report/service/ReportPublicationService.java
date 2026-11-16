package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.report.domain.ReportSummarySource;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector;
import com.ssafy.ssabangpalbang.report.domain.ReportProgressStage;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ExcludedPhoto;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ExclusionReason;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextFields;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationWithdrawReason;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationTextOverrideRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse.Blocker;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse.TextRisk;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.ContributorRow;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.PhotoRow;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.ServablePhotoRow;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.SourceRow;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * BE-011 안전한 리포트 공개본(PM-001 정책).
 *
 * <ul>
 *   <li>공개 요청은 스터디장만 한다(D1). 다른 사람의 사진·분석문을 대신 승인하지 못한다.</li>
 *   <li>분석문은 여러 작성자의 기록을 합쳐 기여자를 나눌 수 없으므로 기록 작성자 전원이 동의해야 공개한다(D2).</li>
 *   <li>사진은 작성자가 승인한 최신 READY 비식별 사본만 넣는다. 나머지는 공개를 막지 않고 사유별 건수로 남긴다.</li>
 *   <li>공개 텍스트에 보류 문구나 개인정보 형식이 남아 있으면 공개하지 않는다(BE-010).</li>
 *   <li>살아 있는 공개본은 리포트당 하나다. 다시 요청하면 새로 만들지 않고 있는 공개본을 돌려준다.</li>
 * </ul>
 *
 * 기존 리포트의 요약·자동 게시물·RAG는 바꾸지 않는다(PM-001 정책 2, 연동은 BE-013).
 * 리포트 상세는 살아 있는 공개본의 비식별 사진만 함께 보여 준다({@link #findLiveForReport}).
 */
@Service
@RequiredArgsConstructor
public class ReportPublicationService {

    private final MemberRepository memberRepository;
    private final ReportPublicationRepository repository;
    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final PublicTextPrivacyInspector inspector;
    private final PublicTextResidualRiskDetector residualRiskDetector;
    private final MediaAccessUrlProvider mediaAccessUrlProvider;
    private final UgcRulesAgreementService ugcRulesAgreementService;
    private final AiOutputModerationPolicy aiOutputModerationPolicy;

    /** 기록 작성자 본인의 공개 동의. 기록이 없는 참여자는 동의 대상이 아니라 403이다. 다시 보내도 같다. */
    @Transactional
    public void consent(Long memberId, Long reportId) {
        validateActiveMember(memberId);
        SourceRow source = source(reportId);
        if (!isContributor(source, memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        if (readResult(source) == null) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        }
        repository.saveConsent(reportId, memberId);
    }

    /** 스터디장이 검토한 최신 READY 사본을 공개용으로 승인한다. 다시 보내도 같다. */
    @Transactional
    public void approvePhoto(Long memberId, Long reportId, Long fieldRecordId, Long derivativeId) {
        validateActiveMember(memberId);
        SourceRow source = source(reportId);
        if (readResult(source) == null) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        }
        PhotoRow photo = repository.findSessionPhotos(source.sessionId()).stream()
                .filter(row -> row.fieldRecordId().equals(fieldRecordId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                        Map.of("fieldRecordId", fieldRecordId)
                ));
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        if (!derivativeId.equals(photo.derivativeId())
                || photo.derivativeStatus() != FileDerivativeStatus.READY) {
            throw new BusinessException(
                    ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                    Map.of("fieldRecordId", fieldRecordId)
            );
        }
        repository.savePhotoApproval(fieldRecordId, derivativeId);
    }

    /** 참여자·스터디장이 공개 전에 구성과 막힌 이유를 본다. 저장하지 않는다. */
    @Transactional(readOnly = true)
    public ReportPublicationPreviewResponse preview(Long memberId, Long reportId) {
        validateActiveMember(memberId);
        SourceRow source = source(reportId);
        if (!memberId.equals(source.leaderId())
                && !repository.isParticipant(source.sessionId(), memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        Assessment assessment = assess(source);
        // 사진 공개는 스터디장이 전체 사진을 정한다. 스터디원에게는 정할 사진 목록을 주지 않는다.
        List<PhotoRow> myPhotos = memberId.equals(source.leaderId()) ? assessment.photos() : List.of();
        Map<Long, MediaAccessUrl> previewUrls = mediaAccessUrlProvider.issueAll(myPhotos.stream()
                .filter(photo -> photo.derivativeStatus() == FileDerivativeStatus.READY)
                .map(PhotoRow::derivativeFileId)
                .toList());
        // 원본은 스터디장 본인이 찍은 사진만 준다.
        Map<Long, MediaAccessUrl> originalUrls = mediaAccessUrlProvider.issueAll(myPhotos.stream()
                .filter(photo -> photo.authorId().equals(memberId))
                .map(PhotoRow::sourceFileId)
                .toList());
        List<ContributorRow> contributors = assessment.contributors();
        return new ReportPublicationPreviewResponse(
                reportId,
                source.sourceValid() ? repository.findLivePublicationId(reportId).orElse(null) : null,
                assessment.blockers().isEmpty(),
                assessment.blockers(),
                new ReportPublicationPreviewResponse.Consent(
                        contributors.size(),
                        (int) contributors.stream().filter(ContributorRow::consented).count(),
                        contributors.stream().anyMatch(c -> c.memberId().equals(memberId)),
                        contributors.stream().anyMatch(c -> c.memberId().equals(memberId) && c.consented())
                ),
                assessment.textRiskCount(),
                assessment.textRisks(),
                assessment.hiddenTextFieldKeys(),
                assessment.included().size(),
                assessment.excluded(),
                myPhotos.stream()
                        .map(photo -> {
                            MediaAccessUrl url = photo.derivativeStatus() == FileDerivativeStatus.READY
                                    ? previewUrls.get(photo.derivativeFileId())
                                    : null;
                            MediaAccessUrl original = originalUrls.get(photo.sourceFileId());
                            return new ReportPublicationPreviewResponse.MyPhoto(
                                    photo.fieldRecordId(),
                                    photo.category(),
                                    photo.derivativeId(),
                                    photo.derivativeStatus(),
                                    assessment.photosPublic() && photo.derivativeStatus() == FileDerivativeStatus.READY,
                                    url == null ? null : url.url(),
                                    url == null ? null : url.expiresAt(),
                                    original == null ? null : original.url(),
                                    original == null ? null : original.expiresAt(),
                                    false
                            );
                        })
                        .toList(),
                assessment.photosPublic()
        );
    }

    /**
     * S15P31F104-289 스터디장이 사진 공개 여부를 정한다. 끄면 공개 중인 공개본에 사진이 있을 때 공개를 내린다
     * (사진 승인 철회와 같다). 켜면 다음 공개부터 READY 최신 사본이 모두 들어간다.
     */
    @Transactional
    public void setPhotosPublic(Long memberId, Long reportId, boolean photosPublic) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        repository.updatePhotosPublic(source.sessionId(), photosPublic);
        if (!photosPublic) {
            List<Long> derivativeIds = repository.findSessionPhotos(source.sessionId()).stream()
                    .map(PhotoRow::derivativeId)
                    .filter(java.util.Objects::nonNull)
                    .toList();
            if (repository.livePublicationHasPhoto(reportId, derivativeIds)) {
                withdrawLive(reportId, ReportPublicationWithdrawReason.PHOTO_REVOKED, memberId);
            }
        }
    }

    /**
     * S15P31F104-289 기록 작성자 전원이 동의하면 스터디장이 따로 누르지 않아도 바로 공개한다(사진 공개를 켰으면 사진 포함).
     * 동의가 남았거나 문장 확인이 필요하거나 이미 공개 중이면 아무것도 하지 않는다. 스터디장이 쓸 수 없는 상태(규칙 미동의·제한)면
     * 예외를 던지므로, 동의 저장과 다른 트랜잭션에서 불러야 한다(리포트 완료 커밋 뒤에도 불리므로 새 트랜잭션).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<ReportPublicationResponse> publishIfAllConsented(Long reportId) {
        SourceRow source = lockedSource(reportId);
        if (!source.sourceValid()
                || repository.hasHiddenPublication(reportId)
                || repository.findLivePublicationId(reportId).isPresent()
                || !assess(source).blockers().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(publish(source.leaderId(), reportId));
    }

    /** S15P31F104-289 임장을 끝내기 전에 받은 기록 공개 동의를 리포트 동의로 옮긴다(리포트 완료 커밋 뒤에 불린다). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void applyPreConsents(Long reportId) {
        repository.copyPreConsents(reportId, source(reportId).sessionId());
    }

    /** 스터디장의 공개 요청. 검사를 통과하면 새 공개 버전을 만들고, 이미 공개 중이면 그 공개본을 돌려준다. */
    @Transactional
    public ReportPublicationResponse publish(Long memberId, Long reportId) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        // 스터디가 삭제·취소되면 살아 있는 공개본도 조회되지 않으므로 기존 공개본을 돌려주지 않는다.
        // 운영자가 숨긴 공개본이 있으면 철회 후 다시 공개해 숨김을 우회하지 못하게 복구 전까지 막는다(BE-027, PM-001 D7).
        if (!source.sourceValid() || repository.hasHiddenPublication(reportId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        }
        Optional<Long> live = repository.findLivePublicationId(reportId);
        if (live.isPresent()) {
            return find(live.get());
        }

        ugcRulesAgreementService.requireWritable(memberId);
        Assessment assessment = assess(source);
        if (assessment.blockers().contains(Blocker.REPORT_NOT_READY)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        }
        if (assessment.blockers().contains(Blocker.CONSENT_MISSING)) {
            List<ContributorRow> contributors = assessment.contributors();
            throw new BusinessException(
                    ErrorCode.REPORT_PUBLICATION_CONSENT_MISSING,
                    Map.of(
                            "requiredCount", contributors.size(),
                            "consentedCount", contributors.stream().filter(ContributorRow::consented).count()
                    )
            );
        }
        if (assessment.blockers().contains(Blocker.TEXT_RISK)) {
            throw new BusinessException(
                    ErrorCode.REPORT_PUBLICATION_TEXT_RISK,
                    Map.of("textRiskCount", assessment.textRiskCount())
            );
        }

        ReportPublicationContent content = new ReportPublicationContent(
                assessment.text(),
                assessment.included().stream()
                        .map(photo -> new ReportPublicationContent.Photo(photo.derivativeId(), photo.category()))
                        .toList(),
                assessment.excluded()
        );
        return find(repository.insertPublication(reportId, memberId, write(content)));
    }

    /**
     * BE-010 2단계: 스터디장이 원본 문장 기준으로 개인정보 확인이 필요한 필드를 가린다.
     * 원본 result_json은 바꾸지 않고 다음 공개 버전부터 반영한다. 위험이 없는 필드는 가릴 수 없다(일반 편집 기능이 아님).
     * 문장 고치기는 스터디장이 쓴 문장이 기록 작성자 동의 없이 공개되므로 재동의 정책이 정해질 때까지 열지 않는다.
     */
    @Transactional
    public void saveTextOverride(Long memberId, Long reportId, ReportPublicationTextOverrideRequest request) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        ReportGenerationResultRequest result = readResult(source);
        if (result == null) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        }
        ugcRulesAgreementService.requireWritable(memberId);
        ReportPublicationTextFields.Field field = ReportPublicationTextFields
                .list(ReportPublicationContent.Text.from(result)).stream()
                .filter(candidate -> candidate.key().equals(request.fieldKey()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        Map.of("field", "fieldKey", "reason", "공개본에 없는 필드입니다.")
                ));
        if (riskReasons(field.value()).isEmpty()) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED);
        }
        repository.upsertTextOverride(
                reportId,
                new ReportPublicationTextOverride(
                        field.key(),
                        request.action(),
                        ReportPublicationTextFields.sha256(field.value())
                ),
                memberId
        );
    }

    /** 가림을 되돌린다. 없어도 성공한다. 저장·공개와 같은 리포트 행 잠금으로 직렬화한다. */
    @Transactional
    public void deleteTextOverride(Long memberId, Long reportId, String fieldKey) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        repository.deleteTextOverride(reportId, fieldKey);
    }

    /** 스터디장이 살아 있는 공개본 전체를 철회한다(D3). 공개본이 없어도 성공한다. */
    @Transactional
    public void withdraw(Long memberId, Long reportId) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        withdrawLive(reportId, ReportPublicationWithdrawReason.LEADER, memberId);
    }

    /**
     * 기록 작성자가 공개 동의를 철회한다. 텍스트 공개는 작성자 전원 동의가 조건이라 살아 있는 공개본도 내린다.
     * 기록이 없는 참여자의 동의는 공개 조건이 아니므로 지워도 공개본을 내리지 않는다.
     */
    @Transactional
    public void revokeConsent(Long memberId, Long reportId) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        if (!repository.isParticipant(source.sessionId(), memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        if (repository.deleteConsent(reportId, memberId) > 0 && isContributor(source, memberId)) {
            withdrawLive(reportId, ReportPublicationWithdrawReason.CONSENT_REVOKED, memberId);
        }
    }

    /**
     * 사진 작성자가 사본 승인을 철회한다. 그 사진이 살아 있는 공개본에 들어 있으면 공개본을 내린다(D3).
     * 스터디장이 다시 공개하면 그 사진이 빠진 새 버전이 된다.
     */
    @Transactional
    public void revokePhotoApproval(Long memberId, Long reportId, Long fieldRecordId) {
        validateActiveMember(memberId);
        SourceRow source = lockedSource(reportId);
        PhotoRow photo = repository.findSessionPhotos(source.sessionId()).stream()
                .filter(row -> row.fieldRecordId().equals(fieldRecordId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                        Map.of("fieldRecordId", fieldRecordId)
                ));
        if (!memberId.equals(source.leaderId())) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        List<Long> revoked = repository.deletePhotoApprovals(fieldRecordId);
        if (repository.livePublicationHasPhoto(reportId, revoked)) {
            withdrawLive(reportId, ReportPublicationWithdrawReason.PHOTO_REVOKED, memberId);
        }
    }

    /**
     * 살아 있는 공개본을 WITHDRAWN으로 내린다. 그 순간부터 조회·새 사진 URL 발급이 막힌다.
     * 공개 요청과 겹치지 않도록 리포트 행을 잠근 트랜잭션 안에서 부른다(BE-013 전환도 이 메서드를 쓴다).
     */
    @Transactional
    public Optional<Long> withdrawLive(Long reportId, ReportPublicationWithdrawReason reason, Long actorId) {
        return repository.withdrawLive(reportId, actorId, reason.name());
    }

    private boolean isContributor(SourceRow source, Long memberId) {
        return repository.findContributors(source.reportId(), source.sessionId()).stream()
                .anyMatch(contributor -> contributor.memberId().equals(memberId));
    }

    private SourceRow lockedSource(Long reportId) {
        return repository.findSourceForUpdate(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
    }

    /** 활성 로그인 회원 누구나 본다(PM-001 권한표). 철회·원본 스터디 삭제·취소된 공개본은 없는 것으로 본다. */
    @Transactional(readOnly = true)
    public ReportPublicationResponse get(Long memberId, Long publicationId) {
        validateActiveMember(memberId);
        return find(publicationId);
    }

    /**
     * 리포트 상세에 붙일 살아 있는 공개본. 공개본이 없거나 철회됐거나 원본 스터디가 삭제·취소됐으면 비어 있다.
     * 권한은 리포트 상세 조회가 이미 확인했다(활성 로그인 회원 누구나, PM-001 권한표).
     */
    @Transactional(readOnly = true)
    public Optional<ReportPublicationResponse> findLiveForReport(Long reportId) {
        return repository.findLivePublicationId(reportId)
                .flatMap(repository::findPublished)
                .map(this::toResponse);
    }

    private ReportPublicationResponse find(Long publicationId) {
        return repository.findPublished(publicationId)
                .map(this::toResponse)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
    }

    private ReportPublicationResponse toResponse(ReportPublicationRepository.PublicationRow row) {
        ReportPublicationContent content = read(row.contentJson());

        // 예전 공개본에는 같은 사진이 기록 수만큼 들어 있을 수 있어 사본 기준으로 한 번만 내보낸다.
        Map<Long, ReportPublicationContent.Photo> publishedPhotos = new LinkedHashMap<>();
        for (ReportPublicationContent.Photo photo : content.photos()) {
            publishedPhotos.putIfAbsent(photo.derivativeId(), photo);
        }

        Map<Long, Long> servableFileIds = repository.findServablePhotos(List.copyOf(publishedPhotos.keySet()))
                .stream()
                .collect(Collectors.toMap(ServablePhotoRow::derivativeId, ServablePhotoRow::derivativeFileId));
        Map<Long, MediaAccessUrl> urls = mediaAccessUrlProvider.issueAll(servableFileIds.values());

        List<ReportPublicationResponse.PhotoView> photos = new ArrayList<>();
        int unavailable = 0;
        for (ReportPublicationContent.Photo photo : publishedPhotos.values()) {
            Long fileId = servableFileIds.get(photo.derivativeId());
            // 사본 파일이 만료(작성자 파기 등)돼 URL이 안 나오면 사본이 내려간 것과 같게 센다. url null인 사진은 내보내지 않는다.
            MediaAccessUrl url = fileId == null ? null : urls.get(fileId);
            if (url == null) {
                unavailable++;
                continue;
            }
            photos.add(new ReportPublicationResponse.PhotoView(
                    photo.derivativeId(),
                    photo.category(),
                    url.url(),
                    url.expiresAt()
            ));
        }
        List<ExcludedPhoto> excluded = new ArrayList<>(content.excludedPhotos());
        if (unavailable > 0) {
            excluded.add(new ExcludedPhoto(ExclusionReason.UNAVAILABLE, unavailable));
        }

        return new ReportPublicationResponse(
                row.id(),
                row.reportId(),
                row.version(),
                row.apartmentId(),
                row.apartmentName(),
                row.visitedOn(),
                row.publishedAt(),
                content.text(),
                List.copyOf(photos),
                List.copyOf(excluded),
                // 공개본 요약은 공개 시점 원본 요약(또는 가린 문구)이다. 판정은 원본 리포트 생성 방식으로 한다.
                ReportSummarySource.of(row.generationMode(),
                        content.text() == null ? null : content.text().summary())
        );
    }

    private Assessment assess(SourceRow source) {
        ReportGenerationResultRequest result = readResult(source);
        AppliedOverrides applied = result == null
                ? null
                : applyTextOverrides(source.reportId(), ReportPublicationContent.Text.from(result));
        ReportPublicationContent.Text text = applied == null ? null : applied.text();
        List<String> hiddenTextFieldKeys = applied == null ? List.of() : applied.fieldKeys();
        List<TextRisk> textRisks = text == null ? List.of() : textRisks(text);
        int textRiskCount = textRisks.size();
        List<ContributorRow> contributors = repository.findContributors(source.reportId(), source.sessionId());
        // 사진 한 장을 여러 항목에 적용해도 공개·집계·승인 목록에서는 한 장이다.
        List<PhotoRow> photos = ReportPublicationRepository.onePerPhoto(
                repository.findSessionPhotos(source.sessionId()));
        boolean photosPublic = repository.photosPublic(source.sessionId());

        List<PhotoRow> included = new ArrayList<>();
        Map<ExclusionReason, Integer> excludedCounts = new EnumMap<>(ExclusionReason.class);
        for (PhotoRow photo : photos) {
            ExclusionReason reason = exclusionReason(photo, photosPublic);
            if (reason == null) {
                included.add(photo);
            } else {
                excludedCounts.merge(reason, 1, Integer::sum);
            }
        }

        List<Blocker> blockers = new ArrayList<>();
        if (text == null) {
            blockers.add(Blocker.REPORT_NOT_READY);
        }
        if (contributors.stream().anyMatch(contributor -> !contributor.consented())) {
            blockers.add(Blocker.CONSENT_MISSING);
        }
        if (textRiskCount > 0) {
            blockers.add(Blocker.TEXT_RISK);
        }
        return new Assessment(
                text,
                textRiskCount,
                textRisks,
                hiddenTextFieldKeys,
                contributors,
                photos,
                photosPublic,
                List.copyOf(included),
                excludedCounts.entrySet().stream()
                        .map(entry -> new ExcludedPhoto(entry.getKey(), entry.getValue()))
                        .toList(),
                List.copyOf(blockers)
        );
    }

    /** 공개 시점의 최신 사본 기준. 사진 공개가 켜져 있으면 READY 사본은 모두 넣는다(S15P31F104-289). */
    private static ExclusionReason exclusionReason(PhotoRow photo, boolean photosPublic) {
        if (photo.derivativeStatus() == null) {
            return ExclusionReason.MASKING_PENDING;
        }
        return switch (photo.derivativeStatus()) {
            case REVIEW_REQUIRED -> ExclusionReason.MASKING_REVIEW_REQUIRED;
            case FAILED -> ExclusionReason.MASKING_FAILED;
            case READY -> photosPublic ? null : ExclusionReason.NOT_APPROVED;
            case PENDING -> ExclusionReason.MASKING_PENDING;
        };
    }

    /** 원본 문장의 해시가 같은 가림만 적용한다. 리포트가 다시 생성돼 문장이 바뀌었으면 무시해 다시 위험으로 보이게 한다. */
    private AppliedOverrides applyTextOverrides(Long reportId, ReportPublicationContent.Text original) {
        List<ReportPublicationTextOverride> overrides = repository.findTextOverrides(reportId);
        if (overrides.isEmpty()) {
            return new AppliedOverrides(original, List.of());
        }
        Map<String, String> currentHashes = new LinkedHashMap<>();
        for (ReportPublicationTextFields.Field field : ReportPublicationTextFields.list(original)) {
            currentHashes.put(field.key(), ReportPublicationTextFields.sha256(field.value()));
        }
        Map<String, String> replacements = new HashMap<>();
        for (ReportPublicationTextOverride override : overrides) {
            if (override.sourceTextSha256().equals(currentHashes.get(override.fieldKey()))) {
                replacements.put(override.fieldKey(), override.resolvedText());
            }
        }
        // 화면이 공개본 순서대로 보여 주도록 필드 순서를 따른다.
        List<String> appliedKeys = currentHashes.keySet().stream()
                .filter(replacements::containsKey)
                .toList();
        return new AppliedOverrides(ReportPublicationTextFields.apply(original, replacements), appliedKeys);
    }

    /** 가림을 적용한 문장과, 지금 실제로 적용된 가림의 필드 키. */
    private record AppliedOverrides(ReportPublicationContent.Text text, List<String> fieldKeys) {
    }

    private List<TextRisk> textRisks(ReportPublicationContent.Text text) {
        List<TextRisk> risks = new ArrayList<>();
        for (ReportPublicationTextFields.Field field : ReportPublicationTextFields.list(text)) {
            List<String> reasons = riskReasons(field.value());
            if (!reasons.isEmpty()) {
                risks.add(new TextRisk(field.key(), reasons));
            }
        }
        return List.copyOf(risks);
    }

    /** AI 출력 금칙어 사유 코드. 원문 조각이나 세부 사유는 응답에 넣지 않는다. */
    static final String HARMFUL_REASON = "HARMFUL";

    /**
     * 보류 문구가 남았거나, 가림 전 개인정보 형식이 있거나, 잔여 위험이 있거나, AI 출력 금칙어가 있으면 위험이다. 검사 자체가 실패해도 위험으로 본다.
     * 빈 목록이면 위험이 없다.
     */
    private List<String> riskReasons(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            Set<String> reasons = new LinkedHashSet<>();
            if (value.contains(PublicTextResidualRiskDetector.HELD_PLACEHOLDER)) {
                reasons.add("HELD");
            }
            inspector.inspect(value).forEach(finding -> reasons.add(finding.type().name()));
            if (residualRiskDetector.hasRisk(value)) {
                reasons.add("RESIDUAL");
            }
            // AI 문장에 커뮤니티 금칙어(욕설·불법 홍보·메신저 링크 등)가 있으면 그 문장만 공개 보류한다(AI-014 P11-D3).
            if (aiOutputModerationPolicy.isHarmful(value)) {
                reasons.add(HARMFUL_REASON);
            }
            return List.copyOf(reasons);
        } catch (RuntimeException | StackOverflowError exception) {
            return List.of("CHECK_FAILED");
        }
    }

    private SourceRow source(Long reportId) {
        return repository.findSource(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
    }

    /** 공개할 수 있는 완료 리포트면 결과를, 아니면 null을 돌려준다. */
    private ReportGenerationResultRequest readResult(SourceRow source) {
        if (!source.sourceValid()
                || source.status() != ReportStatus.DONE
                || !ReportProgressStage.COMPLETED.name().equals(source.progressStage())
                || source.completedAt() == null
                || source.resultJson() == null
                || source.resultJson().isBlank()) {
            return null;
        }
        try {
            ReportGenerationResultRequest result =
                    objectMapper.readValue(source.resultJson(), ReportGenerationResultRequest.class);
            return validator.validate(result).isEmpty() ? result : null;
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            return null;
        }
    }

    private void validateActiveMember(Long memberId) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private String write(ReportPublicationContent content) {
        try {
            return objectMapper.writeValueAsString(content);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Report publication content serialization failed", exception);
        }
    }

    private ReportPublicationContent read(String json) {
        try {
            return objectMapper.readValue(json, ReportPublicationContent.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid report publication content", exception);
        }
    }

    private record Assessment(
            ReportPublicationContent.Text text,
            int textRiskCount,
            List<TextRisk> textRisks,
            List<String> hiddenTextFieldKeys,
            List<ContributorRow> contributors,
            List<PhotoRow> photos,
            boolean photosPublic,
            List<PhotoRow> included,
            List<ExcludedPhoto> excluded,
            List<Blocker> blockers
    ) {
    }
}
