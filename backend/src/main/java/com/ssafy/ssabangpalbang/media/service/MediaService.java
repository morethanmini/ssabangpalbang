package com.ssafy.ssabangpalbang.media.service;

import com.ssafy.ssabangpalbang.chat.repository.ChatMessageRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.domain.UploadStatus;
import com.ssafy.ssabangpalbang.media.dto.request.MediaPrepareRequest;
import com.ssafy.ssabangpalbang.media.dto.response.MediaDeleteResponse;
import com.ssafy.ssabangpalbang.media.dto.response.MediaFileResponse;
import com.ssafy.ssabangpalbang.media.dto.response.MediaPrepareResponse;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import com.ssafy.ssabangpalbang.study.domain.StudyMemberStatus;
import com.ssafy.ssabangpalbang.study.repository.StudyMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class MediaService {

    private final MediaMutationService mutationService;
    private final FileMetaRepository fileMetaRepository;
    private final StudyMemberRepository studyMemberRepository;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final ChatMessageRepository chatMessageRepository;
    private final FieldVisitAccessService fieldVisitAccessService;

    public MediaPrepareResponse prepare(
            Long memberId,
            MediaPrepareRequest request
    ) {
        return mutationService.prepare(memberId, request);
    }

    public CompleteResult complete(Long memberId, Long fileId) {
        MediaMutationService.CompletionResult completion =
                mutationService.complete(memberId, fileId);
        return new CompleteResult(
                getOwnedCompletedFile(memberId, completion.fileId()),
                completion.alreadyCompleted()
        );
    }

    @Transactional(readOnly = true)
    public MediaFileResponse get(Long memberId, Long fileId) {
        FileMeta file = find(fileId);
        validateReadAccess(file, memberId);
        if (file.getFileUsage() == FileUsage.STT_AUDIO) {
            return MediaFileResponse.from(file, null);
        }
        if (file.getUploadStatus() != UploadStatus.COMPLETED
                || file.getDeletedAt() != null
                || isDeletedChatImage(file)) {
            throw new BusinessException(
                    ErrorCode.MEDIA_ACCESS_DENIED
            );
        }
        return MediaFileResponse.from(
                file,
                accessUrlProvider.issue(fileId)
        );
    }

    /**
     * 본인·운영자가 지운 채팅 메시지의 이미지(BE-027). 채팅 이력은 이미 이미지를 빼지만 파일 ID로 새 URL을 받지 못하게 한다.
     * 파일은 신고 증거라 지우지 않는다.
     */
    private boolean isDeletedChatImage(FileMeta file) {
        return file.getFileUsage() == FileUsage.CHAT_IMAGE
                && chatMessageRepository.existsByImageFileIdAndDeletedAtIsNotNull(file.getId());
    }

    public MediaDeleteResponse delete(Long memberId, Long fileId) {
        return mutationService.delete(memberId, fileId);
    }

    private MediaFileResponse getOwnedCompletedFile(
            Long memberId,
            Long fileId
    ) {
        FileMeta file = find(fileId);
        if (!file.getOwnerId().equals(memberId)
                || file.getUploadStatus() != UploadStatus.COMPLETED
                || file.getDeletedAt() != null
                || isDeletedChatImage(file)) {
            throw new BusinessException(ErrorCode.MEDIA_ACCESS_DENIED);
        }
        if (file.getFileUsage() == FileUsage.STT_AUDIO) {
            return MediaFileResponse.from(file, null);
        }
        return MediaFileResponse.from(
                file,
                accessUrlProvider.issue(fileId)
        );
    }

    private void validateReadAccess(FileMeta file, Long memberId) {
        if (file.getOwnerId().equals(memberId)) {
            return;
        }
        if (file.getStudyId() != null && isFieldOriginal(file)) {
            // 현장 사진·녹음 원본은 현장 기록 조회와 같은 기준: 임장 참여자·스터디장만(BE-033, PM-001 권한표).
            fieldVisitAccessService.readRecordStatus(
                    file.getStudyId(),
                    memberId,
                    ErrorCode.MEDIA_FORBIDDEN
            );
            return;
        }
        if (file.getStudyId() != null) {
            boolean activeMember = studyMemberRepository
                    .findByStudyIdAndMemberId(
                            file.getStudyId(),
                            memberId
                    )
                    .filter(member ->
                            member.getStatus()
                                    == StudyMemberStatus.ACTIVE
                    )
                    .isPresent();
            if (activeMember) {
                return;
            }
        }
        throw new BusinessException(ErrorCode.MEDIA_FORBIDDEN);
    }

    private boolean isFieldOriginal(FileMeta file) {
        return file.getFileUsage() == FileUsage.FIELD_PHOTO
                || file.getFileUsage() == FileUsage.STT_AUDIO;
    }

    private FileMeta find(Long fileId) {
        return fileMetaRepository.findById(fileId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEDIA_FILE_NOT_FOUND,
                        Map.of("fileId", fileId)
                ));
    }

    public record CompleteResult(
            MediaFileResponse response,
            boolean alreadyCompleted
    ) {
    }
}
