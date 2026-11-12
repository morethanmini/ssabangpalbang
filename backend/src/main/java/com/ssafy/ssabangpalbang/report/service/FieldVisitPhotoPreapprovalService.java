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
 * 리포트가 만들어지기 전(임장 진행 중)에 내 사진의 공개 여부를 미리 정한다.
 *
 * <p>승인은 리포트 공개와 같은 표(report_publication_photo_approval, 사진 기록·사본 단위)에 저장한다.
 * 그래서 리포트가 생기면 공개 전 점검에서 그 사진은 이미 승인된 상태로 보이고, 작성자 동의·스터디장 공개는
 * 지금과 같이 따로 거친다. 비식별 사본은 사진을 올린 뒤 따로 만들어지므로 READY인 최신 사본만 승인할 수 있다.</p>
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
        // 사진 한 장을 여러 항목에 적용했어도 승인은 사진 단위라 한 번만 보여 준다.
        List<PhotoRow> photos = ReportPublicationRepository.onePerPhoto(
                repository.findSessionPhotos(sessionId).stream()
                        .filter(photo -> photo.authorId().equals(memberId))
                        .toList());
        Map<Long, MediaAccessUrl> previewUrls = mediaAccessUrlProvider.issueAll(photos.stream()
                .filter(photo -> photo.derivativeStatus() == FileDerivativeStatus.READY)
                .map(PhotoRow::derivativeFileId)
                .toList());
        // 작성자 본인 사진만 있는 목록이라 원본을 보여 줘도 된다(사본이 아직 없을 때 빈칸 대신).
        Map<Long, MediaAccessUrl> originalUrls = mediaAccessUrlProvider.issueAll(photos.stream()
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
                                    photo.approved(),
                                    url == null ? null : url.url(),
                                    url == null ? null : url.expiresAt(),
                                    original == null ? null : original.url(),
                                    original == null ? null : original.expiresAt(),
                                    redactionService.adjustable(photo.derivativeId(), photo.derivativeStatus())
                            );
                        })
                        .toList()
        );
    }

    /** 사진 작성자가 확인한 최신 READY 사본을 공개용으로 미리 승인한다. 다시 보내도 같다. */
    @Transactional
    public void approve(Long memberId, Long studyId, Long fieldRecordId, Long derivativeId) {
        PhotoRow photo = myPhoto(memberId, studyId, fieldRecordId);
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
        myPhoto(memberId, studyId, fieldRecordId);
        repository.deletePhotoApprovals(fieldRecordId);
    }

    /** S15P31F104-289 리포트 생성 전 내 사진 1장의 원본·가린 사본·자동으로 가린 상자. */
    @Transactional(readOnly = true)
    public ReportPhotoReviewResponse review(Long memberId, Long studyId, Long fieldRecordId) {
        return redactionService.reviewTarget(myTarget(memberId, studyId, fieldRecordId, false));
    }

    /** S15P31F104-289 리포트 생성 전 자동으로 잘못 가린 상자의 가리기를 풀어 달라고 한다. 결과는 review로 본다. */
    public ReportPhotoRedactionResponse release(
            Long memberId,
            Long studyId,
            Long fieldRecordId,
            ReportPhotoReleaseRequest request
    ) {
        return redactionService.releaseTarget(
                () -> myTarget(memberId, studyId, fieldRecordId, true),
                memberId,
                null,
                request
        );
    }

    private ReportPhotoRedactionRepository.PhotoTarget myTarget(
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
        if (!target.authorId().equals(memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        return target;
    }

    private PhotoRow myPhoto(Long memberId, Long studyId, Long fieldRecordId) {
        Long sessionId = participation(memberId, studyId, true).session().getId();
        PhotoRow photo = repository.findSessionPhotos(sessionId).stream()
                .filter(row -> row.fieldRecordId().equals(fieldRecordId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                        Map.of("fieldRecordId", fieldRecordId)
                ));
        if (!photo.authorId().equals(memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        return photo;
    }

    private FieldVisitParticipation participation(Long memberId, Long studyId, boolean forUpdate) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        return fieldVisitAccessService.requirePhotoPreapprovalParticipation(studyId, memberId, forUpdate);
    }
}
