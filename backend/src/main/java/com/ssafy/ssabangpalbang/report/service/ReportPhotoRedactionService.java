package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.dto.response.MediaPrepareResponse;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import com.ssafy.ssabangpalbang.media.service.FileDerivativeService;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.media.service.MediaMutationService;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationWithdrawReason;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoRedactionRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository.PhotoTarget;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.SourceRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * FE-004 공개 전 마스킹 수동 보완(작성자 본인).
 *
 * <ul>
 *   <li>작성자는 자기 사진의 원본과 최신 공개 사본을 나란히 본다.</li>
 *   <li>놓친 얼굴·번호판을 네모로 고르면 서버가 최신 사본 위에 검은색으로 칠해 다음 버전 사본(READY)을 만든다.
 *       GPU 비식별화 처리기(AI-002)는 쓰지 않으며, 처리기가 가져가지 않도록 대기(PENDING) 행을 남기지 않고
 *       업로드 확인 → 사본 생성 → 연결을 한 트랜잭션에서 끝낸다.</li>
 *   <li>공개 승인은 사본마다 붙으므로 새 사본은 다시 승인해야 공개에 들어간다. 이전 사본 승인은 지우고,
 *       그 사본이 살아 있는 공개본에 들어 있으면 공개본을 내린다(사진 승인 철회와 같은 규칙).</li>
 *   <li>작성자가 본 사본보다 새 사본이 생겼으면(다른 기기·재처리) 409로 막는다.</li>
 *   <li>REVIEW_REQUIRED 사본은 가릴 곳이 없다고 확인(boxes 비움)하면 그대로 READY가 된다. 자동 승인은 하지 않는다.</li>
 * </ul>
 */
@Service
public class ReportPhotoRedactionService {

    static final String PROCESSOR = "fe-004/author-manual";
    static final String OUTPUT_CONTENT_TYPE = "image/jpeg";

    private final MemberRepository memberRepository;
    private final ReportPublicationRepository publicationRepository;
    private final ReportPhotoRedactionRepository redactionRepository;
    private final FileMetaRepository fileMetaRepository;
    private final FileDerivativeService derivativeService;
    private final MediaMutationService mediaMutationService;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final PhotoRedactionImageRenderer renderer;
    private final PhotoRedactionStorageClient storage;
    private final TransactionTemplate readOnly;
    private final TransactionTemplate writable;

    public ReportPhotoRedactionService(
            MemberRepository memberRepository,
            ReportPublicationRepository publicationRepository,
            ReportPhotoRedactionRepository redactionRepository,
            FileMetaRepository fileMetaRepository,
            FileDerivativeService derivativeService,
            MediaMutationService mediaMutationService,
            MediaAccessUrlProvider accessUrlProvider,
            PhotoRedactionImageRenderer renderer,
            PhotoRedactionStorageClient storage,
            PlatformTransactionManager transactionManager
    ) {
        this.memberRepository = memberRepository;
        this.publicationRepository = publicationRepository;
        this.redactionRepository = redactionRepository;
        this.fileMetaRepository = fileMetaRepository;
        this.derivativeService = derivativeService;
        this.mediaMutationService = mediaMutationService;
        this.accessUrlProvider = accessUrlProvider;
        this.renderer = renderer;
        this.storage = storage;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.writable = new TransactionTemplate(transactionManager);
    }

    /** 작성자 본인의 원본·최신 사본 확인용 URL. */
    public ReportPhotoReviewResponse review(Long memberId, Long reportId, Long fieldRecordId) {
        PhotoTarget target = readOnly.execute(status -> authorTarget(memberId, reportId, fieldRecordId, false));
        MediaAccessUrl original = accessUrlProvider.issue(target.photoFileId());
        boolean viewable = isRedactable(target);
        MediaAccessUrl copy = viewable ? accessUrlProvider.issue(target.derivativeFileId()) : null;
        return new ReportPhotoReviewResponse(
                target.fieldRecordId(),
                target.derivativeId(),
                target.derivativeVersion(),
                target.derivativeStatus(),
                original.url(),
                original.expiresAt(),
                copy == null ? null : copy.url(),
                copy == null ? null : copy.expiresAt(),
                viewable
        );
    }

    /**
     * 최신 사본에 작성자가 고른 영역을 더 가린다. 이미지 내려받기·그리기·올리기는 DB 트랜잭션 밖에서 하고,
     * 마지막에 잠금을 잡고 기준 사본이 그대로인지 다시 본 뒤 새 사본을 연결한다.
     */
    public ReportPhotoRedactionResponse redact(
            Long memberId,
            Long reportId,
            Long fieldRecordId,
            ReportPhotoRedactionRequest request
    ) {
        PhotoTarget target = readOnly.execute(status -> {
            PhotoTarget found = authorTarget(memberId, reportId, fieldRecordId, false);
            requireBase(found, request.baseDerivativeId());
            return found;
        });
        if (request.boxes().isEmpty()) {
            return confirmReviewed(memberId, reportId, fieldRecordId, target);
        }

        MediaAccessUrl copyUrl = accessUrlProvider.issue(target.derivativeFileId());
        PhotoRedactionImageRenderer.Rendered rendered = renderer.render(
                storage.download(copyUrl.url()),
                request.boxes().stream()
                        .map(box -> new PhotoRedactionImageRenderer.Box(box.x(), box.y(), box.width(), box.height()))
                        .toList()
        );
        byte[] bytes = rendered.bytes();
        MediaPrepareResponse upload = mediaMutationService.prepareSystemUpload(
                target.authorId(),
                target.studyId(),
                FileUsage.FIELD_PHOTO,
                OUTPUT_CONTENT_TYPE,
                bytes.length
        );
        storage.upload(upload, bytes, OUTPUT_CONTENT_TYPE);

        return writable.execute(status -> {
            PhotoTarget locked = authorTarget(memberId, reportId, fieldRecordId, true);
            requireBase(locked, request.baseDerivativeId());
            mediaMutationService.completeSystemUpload(upload.fileId());
            FileDerivative created = derivativeService.request(
                    locked.photoFileId(),
                    FileDerivativeKind.PUBLIC_REDACTED,
                    PROCESSOR
            );
            FileDerivative attached = derivativeService.complete(created.getId(), upload.fileId(), false);
            List<Long> revoked = publicationRepository.deletePhotoApprovals(fieldRecordId);
            boolean withdrawn = publicationRepository.livePublicationHasPhoto(reportId, revoked)
                    && publicationRepository.withdrawLive(
                            reportId,
                            memberId,
                            ReportPublicationWithdrawReason.PHOTO_REVOKED.name()
                    ).isPresent();
            return new ReportPhotoRedactionResponse(
                    attached.getId(),
                    attached.getVersion(),
                    attached.getStatus(),
                    withdrawn
            );
        });
    }

    /** REVIEW_REQUIRED 사본을 작성자가 직접 보고 가릴 곳이 없다고 확인한 경우. 새 사본은 만들지 않는다. */
    private ReportPhotoRedactionResponse confirmReviewed(
            Long memberId,
            Long reportId,
            Long fieldRecordId,
            PhotoTarget target
    ) {
        if (target.derivativeStatus() != FileDerivativeStatus.REVIEW_REQUIRED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of("field", "boxes"));
        }
        return writable.execute(status -> {
            PhotoTarget locked = authorTarget(memberId, reportId, fieldRecordId, true);
            requireBase(locked, target.derivativeId());
            FileDerivative approved = derivativeService.approve(locked.derivativeId());
            return new ReportPhotoRedactionResponse(
                    approved.getId(),
                    approved.getVersion(),
                    approved.getStatus(),
                    false
            );
        });
    }

    private PhotoTarget authorTarget(Long memberId, Long reportId, Long fieldRecordId, boolean lock) {
        validateActiveMember(memberId);
        SourceRow source = (lock
                ? publicationRepository.findSourceForUpdate(reportId)
                : publicationRepository.findSource(reportId))
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
        if (!source.sourceValid() || source.status() != ReportStatus.DONE) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        }
        PhotoTarget target = redactionRepository.findTarget(source.sessionId(), fieldRecordId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_PUBLICATION_UNAVAILABLE,
                        Map.of("fieldRecordId", fieldRecordId)
                ));
        if (!target.authorId().equals(memberId)) {
            throw new BusinessException(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        }
        if (lock) {
            // 다음 사본 버전을 매기는 동안 같은 원본에 다른 사본이 끼어들지 않게 원본 행을 잠근다.
            fileMetaRepository.findByIdForUpdate(target.photoFileId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE));
            return redactionRepository.findTarget(source.sessionId(), fieldRecordId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE));
        }
        return target;
    }

    private static void requireBase(PhotoTarget target, Long baseDerivativeId) {
        if (!isRedactable(target) || !Objects.equals(target.derivativeId(), baseDerivativeId)) {
            throw new BusinessException(
                    ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT,
                    target.derivativeId() == null
                            ? Map.of("fieldRecordId", target.fieldRecordId())
                            : Map.of(
                                    "latestDerivativeId", target.derivativeId(),
                                    "status", target.derivativeStatus()
                            )
            );
        }
    }

    private static boolean isRedactable(PhotoTarget target) {
        return target.derivativeId() != null
                && target.derivativeFileId() != null
                && (target.derivativeStatus() == FileDerivativeStatus.READY
                || target.derivativeStatus() == FileDerivativeStatus.REVIEW_REQUIRED);
    }

    private void validateActiveMember(Long memberId) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }
}
