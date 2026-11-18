package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.deidentification.DeidReleaseCodec;
import com.ssafy.ssabangpalbang.media.deidentification.DeidentificationTaskService;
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
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoReleaseRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository.DerivativeDetections;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository.PhotoTarget;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.SourceRow;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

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
 *   <li>S15P31F104-289 가리기 취소: 자동 가리기가 잘못 가린 상자(releasable)를 골라 풀어 달라고 하면, 원본에서 다시 가리도록
 *       GPU 작업(PENDING)을 만든다. 공개 중인 사진은 막고(공개 전까지만), GPU가 진짜 얼굴·번호판으로 보면 계속 가린다.</li>
 * </ul>
 */
@Slf4j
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
    private final DeidReleaseCodec releaseCodec;
    private final Clock clock;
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
            PlatformTransactionManager transactionManager,
            DeidReleaseCodec releaseCodec,
            Clock clock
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
        this.releaseCodec = releaseCodec;
        this.clock = clock;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.writable = new TransactionTemplate(transactionManager);
    }

    /** 작성자 본인의 원본·최신 사본 확인용 URL. */
    public ReportPhotoReviewResponse review(Long memberId, Long reportId, Long fieldRecordId) {
        PhotoTarget target = readOnly.execute(status -> leaderTarget(memberId, reportId, fieldRecordId, false));
        return reviewTarget(target, target.authorId().equals(memberId));
    }

    /**
     * 스터디장 확인이 끝난 사진 1장의 최신 사본·자동으로 가린 상자. 리포트 생성 전 화면도 같이 쓴다.
     * 원본은 스터디장 본인이 찍은 사진일 때만 준다(다른 사람의 가리지 않은 얼굴을 보여 주지 않는다).
     */
    public ReportPhotoReviewResponse reviewTarget(PhotoTarget target, boolean includeOriginal) {
        MediaAccessUrl original = includeOriginal ? accessUrlProvider.issue(target.photoFileId()) : null;
        boolean viewable = isRedactable(target);
        DerivativeDetections detections = redactionRepository.findDetections(target.derivativeId()).orElse(null);
        MediaAccessUrl copy = viewable
                ? accessUrlProvider.issue(target.derivativeFileId())
                : pendingReleaseBaseCopy(target, detections);
        return new ReportPhotoReviewResponse(
                target.fieldRecordId(),
                target.derivativeId(),
                target.derivativeVersion(),
                target.derivativeStatus(),
                original == null ? null : original.url(),
                original == null ? null : original.expiresAt(),
                copy == null ? null : copy.url(),
                copy == null ? null : copy.expiresAt(),
                viewable,
                viewable && isAutoRedacted(detections) ? detectedBoxes(detections) : List.of(),
                releaseState(target, detections)
        );
    }

    /**
     * S15P31F104-289 자동으로 가린 상자 중 작성자가 고른 것을 풀도록 원본에서 다시 가리는 GPU 작업을 만든다.
     * 이전에 풀린 상자도 함께 보내야 새 사본에서 다시 가려지지 않는다. 결과는 review의 release로 확인한다.
     */
    public ReportPhotoRedactionResponse release(
            Long memberId,
            Long reportId,
            Long fieldRecordId,
            ReportPhotoReleaseRequest request
    ) {
        return releaseTarget(() -> leaderTarget(memberId, reportId, fieldRecordId, true), memberId, reportId, request);
    }

    /**
     * 가리기 취소 공통 처리. lockedTarget은 트랜잭션 안에서 작성자 확인까지 마친 사진을 돌려준다.
     * reportId가 null이면 리포트 생성 전(임장 진행 중)이라 공개본 검사를 하지 않는다.
     */
    public ReportPhotoRedactionResponse releaseTarget(
            Supplier<PhotoTarget> lockedTarget,
            Long memberId,
            Long reportId,
            ReportPhotoReleaseRequest request
    ) {
        return writable.execute(status -> {
            PhotoTarget first = lockedTarget.get();
            // 다음 사본 버전을 매기는 동안 같은 원본에 다른 사본이 끼어들지 않게 원본 행을 잠그고 다시 읽는다.
            fileMetaRepository.findByIdForUpdate(first.photoFileId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE));
            PhotoTarget locked = lockedTarget.get();
            Long fieldRecordId = locked.fieldRecordId();
            requireBase(locked, request.baseDerivativeId());
            DerivativeDetections detections = redactionRepository.findDetections(locked.derivativeId())
                    .filter(ReportPhotoRedactionService::isAutoRedacted)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT,
                            Map.of("reason", "NOT_AUTO_REDACTED")
                    ));
            if (reportId != null
                    && publicationRepository.livePublicationHasPhoto(reportId, List.of(locked.derivativeId()))) {
                throw new BusinessException(ErrorCode.REPORT_PHOTO_RELEASE_PUBLISHED);
            }

            List<DeidReleaseCodec.ReleaseBox> boxes = new ArrayList<>();
            for (DeidReleaseCodec.ReleaseResult previous : releaseCodec.releaseResults(detections.detections())) {
                if (previous.released()) {
                    boxes.add(new DeidReleaseCodec.ReleaseBox(
                            previous.kind(), previous.box(), null, null, null, true));
                }
            }
            List<DeidReleaseCodec.DetectedBox> detected = releaseCodec.detectedBoxes(detections.detections());
            Set<String> picked = new HashSet<>();
            for (ReportPhotoReleaseRequest.BoxRef ref : request.boxes()) {
                DeidReleaseCodec.DetectedBox box = detected.stream()
                        .filter(candidate -> candidate.kind().equals(ref.kind()))
                        .filter(candidate -> candidate.index() == ref.index())
                        .filter(DeidReleaseCodec.DetectedBox::releasable)
                        .findFirst()
                        .orElseThrow(() -> invalidReleaseBox(ref));
                if (!picked.add(ref.kind() + ":" + ref.index())) {
                    throw invalidReleaseBox(ref);
                }
                boxes.add(new DeidReleaseCodec.ReleaseBox(
                        box.kind(), box.box(), box.score(), box.detector(), box.releaseCheck(), false));
            }

            publicationRepository.deletePhotoApprovals(fieldRecordId);
            FileDerivative created = derivativeService.request(
                    locked.photoFileId(),
                    FileDerivativeKind.PUBLIC_REDACTED,
                    DeidentificationTaskService.PROCESSOR
            );
            created.recordDetections(
                    null,
                    releaseCodec.releaseRequest(memberId, clock.instant().toString(), locked.derivativeId(), boxes),
                    clock.instant()
            );
            log.info("가리기 취소를 요청했습니다. memberId={}, reportId={}, fieldRecordId={}, baseDerivativeId={}, "
                            + "derivativeId={}, requestedBoxes={}",
                    memberId, reportId, fieldRecordId, locked.derivativeId(), created.getId(), request.boxes().size());
            return new ReportPhotoRedactionResponse(
                    created.getId(),
                    created.getVersion(),
                    created.getStatus(),
                    false
            );
        });
    }

    /**
     * 스터디장이 사본을 보고 잘 가려졌다고 확인한다. 확인 필요(REVIEW_REQUIRED) 사본은 READY가 되어 공개에 들어가고,
     * 이미 READY면 그대로 둔다. lockedTarget은 트랜잭션 안에서 권한 확인까지 마친 사진을 돌려준다.
     */
    public ReportPhotoRedactionResponse confirmTarget(Supplier<PhotoTarget> lockedTarget, Long baseDerivativeId) {
        return writable.execute(status -> {
            PhotoTarget locked = lockedTarget.get();
            requireBase(locked, baseDerivativeId);
            FileDerivative confirmed = derivativeService.approve(locked.derivativeId());
            return new ReportPhotoRedactionResponse(
                    confirmed.getId(),
                    confirmed.getVersion(),
                    confirmed.getStatus(),
                    false
            );
        });
    }

    /**
     * 가리기 취소를 처리하는 동안에는 새 사본이 없으므로, 요청할 때 보던 1차 가린 사본을 계속 보여 준다
     * (원본이나 빈 화면이 나오지 않게). 그 외 처리 중·실패면 null.
     */
    private MediaAccessUrl pendingReleaseBaseCopy(PhotoTarget target, DerivativeDetections detections) {
        if (target.derivativeStatus() != FileDerivativeStatus.PENDING
                || detections == null
                || !releaseCodec.hasRelease(detections.detections())) {
            return null;
        }
        Long baseId = releaseCodec.releaseBaseDerivativeId(detections.detections());
        return baseId == null
                ? null
                : redactionRepository.findDerivativeFileId(baseId).map(accessUrlProvider::issue).orElse(null);
    }

    /**
     * 목록에서 "가림 조정" 버튼을 보여 줄지. 확인 필요 사본은 스터디장이 확인해야 공개되므로 항상 true.
     * READY 사본은 자동으로 가린 곳에 다시 보이게 할 수 있는 곳이 있고, 아직 조정하지 않았을 때만 true.
     */
    public boolean adjustable(Long derivativeId, FileDerivativeStatus status) {
        if (status == FileDerivativeStatus.REVIEW_REQUIRED) {
            return true;
        }
        if (status != FileDerivativeStatus.READY) {
            return false;
        }
        DerivativeDetections detections = redactionRepository.findDetections(derivativeId).orElse(null);
        return isAutoRedacted(detections)
                && !releaseCodec.hasRelease(detections.detections())
                && releaseCodec.detectedBoxes(detections.detections()).stream()
                        .anyMatch(DeidReleaseCodec.DetectedBox::releasable);
    }

    private static boolean isAutoRedacted(DerivativeDetections detections) {
        return detections != null
                && DeidentificationTaskService.PROCESSOR.equals(detections.processor())
                && detections.detections() != null;
    }

    private List<ReportPhotoReviewResponse.DetectedBox> detectedBoxes(DerivativeDetections detections) {
        return releaseCodec.detectedBoxes(detections.detections()).stream()
                .map(box -> new ReportPhotoReviewResponse.DetectedBox(
                        box.kind(), box.index(), box.box(), box.releasable()))
                .toList();
    }

    private ReportPhotoReviewResponse.ReleaseState releaseState(
            PhotoTarget target,
            DerivativeDetections detections
    ) {
        if (detections == null || detections.detections() == null) {
            return null;
        }
        boolean pending = target.derivativeStatus() == FileDerivativeStatus.PENDING;
        if (releaseCodec.releaseFailed(detections.detections())) {
            return new ReportPhotoReviewResponse.ReleaseState(pending, true, List.of());
        }
        if (!releaseCodec.hasRelease(detections.detections())) {
            return null;
        }
        if (pending || target.derivativeStatus() == FileDerivativeStatus.FAILED) {
            return new ReportPhotoReviewResponse.ReleaseState(pending, !pending, List.of());
        }
        List<DeidReleaseCodec.ReleaseResult> results = releaseCodec.releaseResults(detections.detections());
        if (results.isEmpty()) {
            // 가리기 취소를 모르는 처리기가 만든 사본이면 모든 상자를 그대로 가렸다.
            results = releaseCodec.releaseBoxes(detections.detections()).stream()
                    .map(box -> new DeidReleaseCodec.ReleaseResult(box.kind(), box.box(), false, "NOT_SUPPORTED"))
                    .toList();
        }
        return new ReportPhotoReviewResponse.ReleaseState(
                false,
                false,
                results.stream()
                        .map(result -> new ReportPhotoReviewResponse.ReleaseResult(
                                result.kind(), result.box(), result.released(), result.reason()))
                        .toList()
        );
    }

    private static BusinessException invalidReleaseBox(ReportPhotoReleaseRequest.BoxRef ref) {
        return new BusinessException(
                ErrorCode.INVALID_INPUT_VALUE,
                Map.of("field", "boxes", "kind", ref.kind(), "index", ref.index())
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
            PhotoTarget found = leaderTarget(memberId, reportId, fieldRecordId, false);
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
            PhotoTarget locked = leaderTarget(memberId, reportId, fieldRecordId, true);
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
            PhotoTarget locked = leaderTarget(memberId, reportId, fieldRecordId, true);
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

    private PhotoTarget leaderTarget(Long memberId, Long reportId, Long fieldRecordId, boolean lock) {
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
        // 사진 공개·가림 조정은 스터디장이 스터디 전체 사진에 대해 한다.
        if (!memberId.equals(source.leaderId())) {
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
