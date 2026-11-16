package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoReleaseRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository;

import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.report.dto.response.FieldVisitPhotoPreapprovalResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.PhotoRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * 리포트가 만들어지기 전(임장 진행 중)에 스터디장이 사진 공개 여부를 정한다(S15P31F104-289).
 *
 * <p>사진 공개는 세션의 예/아니오 하나(field_session.photos_public)다. 예면 리포트를 공개하는 순간 가리기가 끝난(READY)
 * 최신 사본이 모두 들어간다. 사진 목록·가림 확인·조정은 스터디장만 하고, 다른 사람 사진의 원본은 주지 않는다.
 * 기록(글) 공개 동의는 지금처럼 작성자마다 따로 거친다.</p>
 *
 * <p>세션이 진행 중이고 리포트가 없으면 개인 종료 뒤에도 선택할 수 있다. 그 뒤에는 리포트 공개 API를 쓴다.</p>
 */
@Service
@RequiredArgsConstructor
public class FieldVisitPhotoPreapprovalService {

    private final MemberRepository memberRepository;
    private final FieldVisitAccessService fieldVisitAccessService;
    private final ReportPublicationRepository repository;
    private final MediaAccessUrlProvider mediaAccessUrlProvider;
    private final ReportPhotoRedactionRepository redactionRepository;
    private final ReportPhotoRedactionService redactionService;

    @Transactional(readOnly = true)
    public FieldVisitPhotoPreapprovalResponse myPhotos(Long memberId, Long studyId) {
        Long sessionId = participation(memberId, studyId, false).session().getId();
        // 사진 공개는 스터디장이 스터디 전체 사진을 한 번에 정한다. 스터디원에게는 정할 사진이 없다.
        boolean photosPublic = repository.photosPublic(sessionId);
        boolean consented = repository.publicationPreConsented(sessionId, memberId);
        if (!isLeader(studyId, memberId)) {
            return new FieldVisitPhotoPreapprovalResponse(sessionId, List.of(), photosPublic, consented);
        }
        // 사진 한 장을 여러 항목에 적용했어도 승인은 사진 단위라 한 번만 보여 준다.
        List<PhotoRow> photos = ReportPublicationRepository.onePerPhoto(repository.findSessionPhotos(sessionId));
        Map<Long, MediaAccessUrl> previewUrls = mediaAccessUrlProvider.issueAll(photos.stream()
                .filter(photo -> photo.derivativeStatus() == FileDerivativeStatus.READY)
                .map(PhotoRow::derivativeFileId)
                .toList());
        // 원본은 스터디장 본인이 찍은 사진만 준다. 다른 사람 사진은 얼굴이 그대로인 원본을 보여 주지 않는다.
        Map<Long, MediaAccessUrl> originalUrls = mediaAccessUrlProvider.issueAll(photos.stream()
                .filter(photo -> photo.authorId().equals(memberId))
                .map(PhotoRow::sourceFileId)
                .toList());
        return new FieldVisitPhotoPreapprovalResponse(
                sessionId,
                photos.stream()
                        .map(photo -> {
                            MediaAccessUrl url = photo.derivativeStatus() == FileDerivativeStatus.READY
                                    ? previewUrls.get(photo.derivativeFileId())
                                    : null;
                            MediaAccessUrl original = originalUrls.get(photo.sourceFileId());
                            // shortcut: 사진마다 사본 기록을 한 번씩 읽는다(임장 사진 수십 장 수준), 수백 장이면 한 번에 읽기로 바꾸기
                            return new ReportPublicationPreviewResponse.MyPhoto(
                                    photo.fieldRecordId(),
                                    photo.category(),
                                    photo.derivativeId(),
                                    photo.derivativeStatus(),
                                    photosPublic && photo.derivativeStatus() == FileDerivativeStatus.READY,
                                    url == null ? null : url.url(),
                                    url == null ? null : url.expiresAt(),
                                    original == null ? null : original.url(),
                                    original == null ? null : original.expiresAt(),
                                    redactionService.adjustable(photo.derivativeId(), photo.derivativeStatus())
                            );
                        })
                        .toList(),
                photosPublic,
                consented
        );
    }

    /**
     * S15P31F104-289 참여자가 임장을 끝내기 전에 내 기록 공개에 미리 동의한다(스터디원도 가능). 리포트가 만들어지면
     * 리포트 동의로 옮겨지고, 작성자 전원이 동의했으면 바로 공개된다.
     */
    @Transactional
    public void setPublicationConsent(Long memberId, Long studyId, boolean consented) {
        Long sessionId = participation(memberId, studyId, true).session().getId();
        repository.updatePublicationPreConsent(sessionId, memberId, consented);
    }

    /** S15P31F104-289 리포트 생성 전 스터디장이 사진 공개 여부를 정한다. 공개는 리포트가 생긴 뒤 스터디장이 한다. */
    @Transactional
    public void setPhotosPublic(Long memberId, Long studyId, boolean photosPublic) {
        Long sessionId = participation(memberId, studyId, true).session().getId();
        requireLeader(studyId, memberId);
        repository.updatePhotosPublic(sessionId, photosPublic);
    }

    /** 스터디장이 확인한 최신 READY 사본을 공개용으로 미리 승인한다. 다시 보내도 같다. */
    @Transactional
    public void approve(Long memberId, Long studyId, Long fieldRecordId, Long derivativeId) {
        PhotoRow photo = sessionPhoto(memberId, studyId, fieldRecordId);
        if (!derivativeId.equals(photo.derivativeId())
                || photo.derivativeStatus() != FileDerivativeStatus.READY) {
            throw new BusinessException(
                    ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                    Map.of("fieldRecordId", fieldRecordId)
            );
        }
        repository.savePhotoApproval(fieldRecordId, derivativeId);
    }

    /** 미리 한 승인을 거둔다. 리포트 전이라 내려갈 공개본은 없다. 승인한 적이 없어도 성공한다. */
    @Transactional
    public void revoke(Long memberId, Long studyId, Long fieldRecordId) {
        sessionPhoto(memberId, studyId, fieldRecordId);
        repository.deletePhotoApprovals(fieldRecordId);
    }

    /** S15P31F104-289 리포트 생성 전 사진 1장의 가린 사본·자동으로 가린 상자(스터디장). 원본은 본인 사진만. */
    @Transactional(readOnly = true)
    public ReportPhotoReviewResponse review(Long memberId, Long studyId, Long fieldRecordId) {
        ReportPhotoRedactionRepository.PhotoTarget target = leaderTarget(memberId, studyId, fieldRecordId, false);
        return redactionService.reviewTarget(target, target.authorId().equals(memberId));
    }

    /** S15P31F104-289 리포트 생성 전 자동으로 잘못 가린 상자의 가리기를 풀어 달라고 한다. 결과는 review로 본다. */
    public ReportPhotoRedactionResponse release(
            Long memberId,
            Long studyId,
            Long fieldRecordId,
            ReportPhotoReleaseRequest request
    ) {
        return redactionService.releaseTarget(
                () -> leaderTarget(memberId, studyId, fieldRecordId, true),
                memberId,
                null,
                request
        );
    }

    /** 리포트 생성 전 스터디장이 사본이 잘 가려졌다고 확인한다. 확인 필요 사본은 READY가 되어 사진 공개에 들어간다. */
    public ReportPhotoRedactionResponse confirm(Long memberId, Long studyId, Long fieldRecordId, Long derivativeId) {
        return redactionService.confirmTarget(
                () -> leaderTarget(memberId, studyId, fieldRecordId, true),
                derivativeId
        );
    }

    private ReportPhotoRedactionRepository.PhotoTarget leaderTarget(
            Long memberId,
            Long studyId,
            Long fieldRecordId,
            boolean forUpdate
    ) {
        Long sessionId = participation(memberId, studyId, forUpdate).session().getId();
        ReportPhotoRedactionRepository.PhotoTarget target = redactionRepository.findTarget(sessionId, fieldRecordId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                        Map.of("fieldRecordId", fieldRecordId)
                ));
        requireLeader(studyId, memberId);
        return target;
    }

    private PhotoRow sessionPhoto(Long memberId, Long studyId, Long fieldRecordId) {
        Long sessionId = participation(memberId, studyId, true).session().getId();
        PhotoRow photo = repository.findSessionPhotos(sessionId).stream()
                .filter(row -> row.fieldRecordId().equals(fieldRecordId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                        Map.of("fieldRecordId", fieldRecordId)
                ));
        requireLeader(studyId, memberId);
        return photo;
    }

    private boolean isLeader(Long studyId, Long memberId) {
        return repository.findStudyLeaderId(studyId).map(memberId::equals).orElse(false);
    }

    private void requireLeader(Long studyId, Long memberId) {
        if (!isLeader(studyId, memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
    }

    private FieldVisitParticipation participation(Long memberId, Long studyId, boolean forUpdate) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        return fieldVisitAccessService.requirePhotoPreapprovalParticipation(studyId, memberId, forUpdate);
    }
}
