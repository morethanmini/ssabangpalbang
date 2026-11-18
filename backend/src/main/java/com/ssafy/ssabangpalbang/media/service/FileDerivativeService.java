package com.ssafy.ssabangpalbang.media.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.domain.UploadStatus;
import com.ssafy.ssabangpalbang.media.repository.FileDerivativeRepository;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 현장 사진 원본과 공개용 사본(BE-009)을 연결한다.
 *
 * <p>원본 {@link FileMeta}는 읽기만 하고 바꾸지 않는다. 사본 파일은 처리기(AI-002 등)가
 * 기존 업로드 흐름으로 별도 FileMeta를 만든 뒤 {@link #complete}로 연결한다.
 * 공개 경로는 {@link #findPublicAccessUrl}만 사용하며, 사본이 없으면 원본으로
 * 대체하지 않고 빈 값을 돌려준다.</p>
 */
@Service
@RequiredArgsConstructor
public class FileDerivativeService {

    private static final Set<String> IMAGE_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp"
    );
    private static final int PROCESSOR_MAX_LENGTH = 100;
    private static final int FAILURE_CODE_MAX_LENGTH = 50;
    static final String SOURCE_DELETED = "SOURCE_DELETED";

    private final FileDerivativeRepository derivativeRepository;
    private final FileMetaRepository fileMetaRepository;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final Clock clock;

    @Transactional
    public FileDerivative request(
            Long sourceFileId,
            FileDerivativeKind kind,
            String processor
    ) {
        Objects.requireNonNull(kind, "kind");
        FileMeta source = fileMetaRepository.findByIdForUpdate(sourceFileId)
                .orElseThrow(() -> fileNotFound(sourceFileId));
        validateSource(source);

        int nextVersion =
                derivativeRepository.findMaxVersion(sourceFileId, kind) + 1;
        return derivativeRepository.save(FileDerivative.pending(
                sourceFileId,
                kind,
                nextVersion,
                source.getContentEtag(),
                limited(processor, PROCESSOR_MAX_LENGTH, "processor"),
                clock.instant()
        ));
    }

    /**
     * 처리기가 업로드를 마친 사본 파일을 연결한다. 같은 파일·같은 결과로 다시
     * 호출하면 기존 결과를 그대로 돌려준다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public FileDerivative complete(
            Long derivativeId,
            Long derivativeFileId,
            boolean reviewRequired
    ) {
        FileDerivative derivative = locked(derivativeId);
        FileDerivativeStatus resultStatus = reviewRequired
                ? FileDerivativeStatus.REVIEW_REQUIRED
                : FileDerivativeStatus.READY;
        if (!derivative.isPending()) {
            if (Objects.equals(
                    derivative.getDerivativeFileId(),
                    derivativeFileId
            ) && derivative.getStatus() == resultStatus) {
                return derivative;
            }
            throw stateConflict(derivative);
        }

        Instant now = clock.instant();
        FileMeta source = fileMetaRepository
                .findById(derivative.getSourceFileId())
                .orElseThrow(() -> fileNotFound(
                        derivative.getSourceFileId()
                ));
        if (!isUsableImage(source)) {
            derivative.fail(
                    ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID.name(),
                    now
            );
            throw new BusinessException(
                    ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID,
                    Map.of("fileId", source.getId())
            );
        }
        if (!Objects.equals(
                source.getContentEtag(),
                derivative.getSourceEtag()
        )) {
            derivative.fail(
                    ErrorCode.MEDIA_DERIVATIVE_SOURCE_CHANGED.name(),
                    now
            );
            throw new BusinessException(
                    ErrorCode.MEDIA_DERIVATIVE_SOURCE_CHANGED,
                    Map.of("fileId", source.getId())
            );
        }

        // 같은 파일을 서로 다른 사본에 동시에 연결하지 못하도록 파일 행을 잠근다.
        FileMeta derivativeFile = fileMetaRepository
                .findByIdForUpdate(derivativeFileId)
                .orElseThrow(() -> invalidDerivativeFile(derivativeFileId));
        validateDerivativeFile(source, derivativeFile);

        derivative.attach(derivativeFileId, resultStatus, now);
        return derivative;
    }

    /**
     * 원본이 삭제되면 연결된 사본을 실패 처리하고 사본 파일도 삭제 상태로 바꾼다.
     * 사본 객체의 실제 저장소 삭제는 별도 정리 작업에서 처리한다.
     */
    @Transactional
    public void retireForDeletedSource(Long sourceFileId) {
        Instant now = clock.instant();
        for (FileDerivative derivative : derivativeRepository
                .findAllBySourceFileIdForUpdate(sourceFileId)) {
            if (derivative.getStatus() != FileDerivativeStatus.FAILED) {
                derivative.fail(SOURCE_DELETED, now);
            }
            if (derivative.getDerivativeFileId() == null) {
                continue;
            }
            fileMetaRepository
                    .findByIdForUpdate(derivative.getDerivativeFileId())
                    .filter(file -> file.getDeletedAt() == null)
                    .ifPresent(file -> file.markDeleted(now));
        }
    }

    /** 검토가 필요하던 사본을 공개 가능 상태로 바꾼다. */
    @Transactional
    public FileDerivative approve(Long derivativeId) {
        FileDerivative derivative = locked(derivativeId);
        if (derivative.getStatus() == FileDerivativeStatus.READY) {
            return derivative;
        }
        if (!derivative.isReviewRequired()) {
            throw stateConflict(derivative);
        }
        derivative.approve(clock.instant());
        return derivative;
    }

    /**
     * 사본을 실패 처리한다. 이미 공개(READY)된 사본도 가림 누락 등이 발견되면
     * 이 메서드로 내리며, 그 즉시 공개 URL 발급 대상에서 빠진다.
     */
    @Transactional
    public FileDerivative fail(Long derivativeId, String failureCode) {
        FileDerivative derivative = locked(derivativeId);
        if (derivative.getStatus() == FileDerivativeStatus.FAILED) {
            return derivative;
        }
        derivative.fail(
                limited(failureCode, FAILURE_CODE_MAX_LENGTH, "failureCode"),
                clock.instant()
        );
        return derivative;
    }

    /**
     * 공개 화면에 쓸 사본 URL을 발급한다. 원본이 지워졌거나 공개 가능한(READY)
     * 사본이 없으면 빈 값이며, 어떤 경우에도 원본 URL은 발급하지 않는다.
     *
     * <p>비로그인 열람을 전제로 하므로 사용자 권한은 보지 않는다. 호출하는 쪽이
     * 해당 사진을 공개해도 되는지(공개 리포트 여부 등)를 먼저 확인해야 한다.</p>
     */
    @Transactional(readOnly = true)
    public Optional<MediaAccessUrl> findPublicAccessUrl(
            Long sourceFileId,
            FileDerivativeKind kind
    ) {
        Optional<FileMeta> source = fileMetaRepository.findById(sourceFileId);
        if (source.isEmpty() || !isUsableImage(source.get())) {
            return Optional.empty();
        }
        Optional<FileDerivative> ready = derivativeRepository
                .findFirstBySourceFileIdAndKindAndStatusOrderByVersionDesc(
                        sourceFileId,
                        kind,
                        FileDerivativeStatus.READY
                );
        if (ready.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(accessUrlProvider.issue(
                    ready.get().getDerivativeFileId()
            ));
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.MEDIA_ACCESS_DENIED
                    || exception.getErrorCode()
                    == ErrorCode.MEDIA_FILE_NOT_FOUND) {
                return Optional.empty();
            }
            throw exception;
        }
    }

    private void validateSource(FileMeta source) {
        // 사본을 다시 원본으로 쓰면 버전 추적이 끊기므로 거부한다.
        if (!isUsableImage(source)
                || derivativeRepository.existsByDerivativeFileId(
                        source.getId()
                )) {
            throw new BusinessException(
                    ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID,
                    Map.of("fileId", source.getId())
            );
        }
    }

    /**
     * 사본 파일은 처리기가 새로 올린 파일이어야 한다. 현장 기록에 쓰이는 사진이나
     * 다른 사본의 원본을 연결하면 원본이 공개 경로로 나가므로 거부한다.
     */
    private void validateDerivativeFile(FileMeta source, FileMeta file) {
        if (file.getId().equals(source.getId())
                || !isUsableImage(file)
                || file.getExpiresAt() != null
                || !Objects.equals(file.getStudyId(), source.getStudyId())
                || derivativeRepository.existsByDerivativeFileId(file.getId())
                || derivativeRepository.existsBySourceFileId(file.getId())
                || derivativeRepository.isUsedAsFieldRecordPhoto(
                        file.getId()
                )) {
            throw invalidDerivativeFile(file.getId());
        }
    }

    private boolean isUsableImage(FileMeta file) {
        return file.getFileUsage() == FileUsage.FIELD_PHOTO
                && file.getUploadStatus() == UploadStatus.COMPLETED
                && file.getDeletedAt() == null
                && file.getContentType() != null
                && IMAGE_TYPES.contains(file.getContentType().toLowerCase());
    }

    private FileDerivative locked(Long derivativeId) {
        return derivativeRepository.findByIdForUpdate(derivativeId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEDIA_DERIVATIVE_NOT_FOUND,
                        Map.of("derivativeId", derivativeId)
                ));
    }

    private String limited(String value, int maxLength, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(
                    name + " must be at most " + maxLength + " characters"
            );
        }
        return trimmed;
    }

    private BusinessException fileNotFound(Long fileId) {
        return new BusinessException(
                ErrorCode.MEDIA_FILE_NOT_FOUND,
                Map.of("fileId", fileId)
        );
    }

    private BusinessException invalidDerivativeFile(Long fileId) {
        return new BusinessException(
                ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID,
                Map.of("fileId", fileId)
        );
    }

    private BusinessException stateConflict(FileDerivative derivative) {
        return new BusinessException(
                ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT,
                Map.of(
                        "derivativeId", derivative.getId(),
                        "status", derivative.getStatus()
                )
        );
    }
}
