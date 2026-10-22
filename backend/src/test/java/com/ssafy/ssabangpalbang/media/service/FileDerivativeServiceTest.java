package com.ssafy.ssabangpalbang.media.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.repository.FileDerivativeRepository;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileDerivativeServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-10-22T03:00:00Z");
    private static final long STUDY_ID = 7L;
    private static final long SOURCE_ID = 100L;
    private static final long COPY_ID = 200L;
    private static final long DERIVATIVE_ID = 1L;
    private static final String SOURCE_ETAG = "\"source-etag\"";

    private FileDerivativeRepository derivativeRepository;
    private FileMetaRepository fileMetaRepository;
    private MediaAccessUrlProvider accessUrlProvider;
    private FileDerivativeService service;

    @BeforeEach
    void setUp() {
        derivativeRepository = mock(FileDerivativeRepository.class);
        fileMetaRepository = mock(FileMetaRepository.class);
        accessUrlProvider = mock(MediaAccessUrlProvider.class);
        when(derivativeRepository.save(any(FileDerivative.class)))
                .thenAnswer(invocation -> {
                    FileDerivative derivative = invocation.getArgument(0);
                    ReflectionTestUtils.setField(
                            derivative,
                            "id",
                            DERIVATIVE_ID
                    );
                    return derivative;
                });
        service = new FileDerivativeService(
                derivativeRepository,
                fileMetaRepository,
                accessUrlProvider,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void request는_다음_버전의_PENDING_사본을_원본_ETag와_함께_만든다() {
        FileMeta source = photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG);
        when(fileMetaRepository.findByIdForUpdate(SOURCE_ID))
                .thenReturn(Optional.of(source));
        when(derivativeRepository.findMaxVersion(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED
        )).thenReturn(2);

        FileDerivative derivative = service.request(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED,
                " ai-002/redactor-v1 "
        );

        assertThat(derivative.getVersion()).isEqualTo(3);
        assertThat(derivative.getStatus())
                .isEqualTo(FileDerivativeStatus.PENDING);
        assertThat(derivative.getSourceEtag()).isEqualTo(SOURCE_ETAG);
        assertThat(derivative.getProcessor())
                .isEqualTo("ai-002/redactor-v1");
        assertThat(derivative.getDerivativeFileId()).isNull();
    }

    @Test
    void request는_삭제된_원본이면_거부한다() {
        FileMeta source = photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG);
        source.markDeleted(NOW.minusSeconds(1));
        when(fileMetaRepository.findByIdForUpdate(SOURCE_ID))
                .thenReturn(Optional.of(source));

        assertThatThrownBy(() -> service.request(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED,
                "processor"
        )).isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID);
        verify(derivativeRepository, never()).save(any());
    }

    @Test
    void request는_현장_사진이_아닌_원본이면_거부한다() {
        FileMeta chatImage = file(
                SOURCE_ID,
                STUDY_ID,
                FileUsage.CHAT_IMAGE,
                SOURCE_ETAG
        );
        when(fileMetaRepository.findByIdForUpdate(SOURCE_ID))
                .thenReturn(Optional.of(chatImage));

        assertThatThrownBy(() -> service.request(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED,
                "processor"
        )).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID);
    }

    @Test
    void complete는_별도_사본_파일을_연결하고_원본은_바꾸지_않는다() {
        FileMeta source = photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG);
        FileDerivative derivative = pendingDerivative(SOURCE_ETAG);
        givenComplete(derivative, source, photo(COPY_ID, STUDY_ID, "\"c\""));

        FileDerivative result = service.complete(DERIVATIVE_ID, COPY_ID, false);

        assertThat(result.getStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThat(result.getDerivativeFileId()).isEqualTo(COPY_ID);
        assertThat(source.getS3Key()).isEqualTo("photo/" + SOURCE_ID + ".jpg");
        assertThat(source.getContentEtag()).isEqualTo(SOURCE_ETAG);
    }

    @Test
    void complete는_검출_신뢰도가_낮으면_검토_필요_상태로_둔다() {
        FileDerivative derivative = pendingDerivative(SOURCE_ETAG);
        givenComplete(
                derivative,
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, STUDY_ID, "\"c\"")
        );

        FileDerivative result = service.complete(DERIVATIVE_ID, COPY_ID, true);

        assertThat(result.getStatus())
                .isEqualTo(FileDerivativeStatus.REVIEW_REQUIRED);
    }

    @Test
    void complete는_같은_요청을_다시_보내도_같은_결과를_돌려준다() {
        FileDerivative derivative = pendingDerivative(SOURCE_ETAG);
        givenComplete(
                derivative,
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, STUDY_ID, "\"c\"")
        );
        service.complete(DERIVATIVE_ID, COPY_ID, false);

        FileDerivative retried =
                service.complete(DERIVATIVE_ID, COPY_ID, false);

        assertThat(retried.getStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThatThrownBy(() -> service.complete(DERIVATIVE_ID, 201L, false))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);
    }

    @Test
    void complete는_원본_ETag가_바뀌었으면_사본을_실패_처리한다() {
        FileDerivative derivative = pendingDerivative("\"old-etag\"");
        givenComplete(
                derivative,
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, STUDY_ID, "\"c\"")
        );

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, COPY_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_SOURCE_CHANGED);
        assertThat(derivative.getStatus())
                .isEqualTo(FileDerivativeStatus.FAILED);
        assertThat(derivative.getFailureCode())
                .isEqualTo("MEDIA_DERIVATIVE_SOURCE_CHANGED");
        assertThat(derivative.getDerivativeFileId()).isNull();
    }

    @Test
    void complete는_원본_자신을_사본으로_연결할_수_없다() {
        FileMeta source = photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG);
        givenComplete(pendingDerivative(SOURCE_ETAG), source, source);

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, SOURCE_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID);
    }

    @Test
    void complete는_다른_스터디의_파일을_사본으로_연결할_수_없다() {
        givenComplete(
                pendingDerivative(SOURCE_ETAG),
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, 8L, "\"c\"")
        );

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, COPY_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID);
    }

    @Test
    void complete는_업로드가_끝나지_않은_파일을_사본으로_연결할_수_없다() {
        FileMeta pendingCopy = FileMeta.pending(
                10L,
                STUDY_ID,
                FileUsage.FIELD_PHOTO,
                null,
                "pending/copy.jpg",
                "image/jpeg",
                100L,
                NOW.plusSeconds(300),
                NOW
        );
        ReflectionTestUtils.setField(pendingCopy, "id", COPY_ID);
        givenComplete(
                pendingDerivative(SOURCE_ETAG),
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                pendingCopy
        );

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, COPY_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID);
    }

    @Test
    void complete는_이미_다른_사본에_연결된_파일을_재사용할_수_없다() {
        givenComplete(
                pendingDerivative(SOURCE_ETAG),
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, STUDY_ID, "\"c\"")
        );
        when(derivativeRepository.existsByDerivativeFileId(COPY_ID))
                .thenReturn(true);

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, COPY_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID);
    }

    @Test
    void approve는_검토_필요_사본만_공개_가능으로_바꾼다() {
        FileDerivative derivative = pendingDerivative(SOURCE_ETAG);
        when(derivativeRepository.findByIdForUpdate(DERIVATIVE_ID))
                .thenReturn(Optional.of(derivative));

        assertThatThrownBy(() -> service.approve(DERIVATIVE_ID))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);

        derivative.attach(
                COPY_ID,
                FileDerivativeStatus.REVIEW_REQUIRED,
                NOW
        );
        assertThat(service.approve(DERIVATIVE_ID).getStatus())
                .isEqualTo(FileDerivativeStatus.READY);
    }

    @Test
    void fail은_대기_중인_사본을_실패_처리한다() {
        FileDerivative derivative = pendingDerivative(SOURCE_ETAG);
        when(derivativeRepository.findByIdForUpdate(DERIVATIVE_ID))
                .thenReturn(Optional.of(derivative));

        FileDerivative failed =
                service.fail(DERIVATIVE_ID, "FACE_DETECTION_FAILED");

        assertThat(failed.getStatus()).isEqualTo(FileDerivativeStatus.FAILED);
        assertThat(failed.getFailureCode())
                .isEqualTo("FACE_DETECTION_FAILED");
    }

    @Test
    void 이미_공개된_사본도_가림_누락이_발견되면_내릴_수_있다() {
        FileDerivative ready = pendingDerivative(SOURCE_ETAG);
        ready.attach(COPY_ID, FileDerivativeStatus.READY, NOW);
        when(derivativeRepository.findByIdForUpdate(DERIVATIVE_ID))
                .thenReturn(Optional.of(ready));

        FileDerivative withdrawn =
                service.fail(DERIVATIVE_ID, "REDACTION_MISSED");

        assertThat(withdrawn.getStatus())
                .isEqualTo(FileDerivativeStatus.FAILED);
        assertThat(withdrawn.getFailureCode()).isEqualTo("REDACTION_MISSED");
    }

    @Test
    void request는_사본_파일을_원본으로_쓸_수_없다() {
        when(fileMetaRepository.findByIdForUpdate(COPY_ID)).thenReturn(
                Optional.of(photo(COPY_ID, STUDY_ID, "\"c\""))
        );
        when(derivativeRepository.existsByDerivativeFileId(COPY_ID))
                .thenReturn(true);

        assertThatThrownBy(() -> service.request(
                COPY_ID,
                FileDerivativeKind.PUBLIC_REDACTED,
                "processor"
        )).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID);
    }

    @Test
    void complete는_현장_기록에_쓰이는_사진을_사본으로_연결할_수_없다() {
        givenComplete(
                pendingDerivative(SOURCE_ETAG),
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, STUDY_ID, "\"other-original\"")
        );
        when(derivativeRepository.isUsedAsFieldRecordPhoto(COPY_ID))
                .thenReturn(true);

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, COPY_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID);
    }

    @Test
    void complete는_다른_사본의_원본을_사본으로_연결할_수_없다() {
        givenComplete(
                pendingDerivative(SOURCE_ETAG),
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG),
                photo(COPY_ID, STUDY_ID, "\"other-original\"")
        );
        when(derivativeRepository.existsBySourceFileId(COPY_ID))
                .thenReturn(true);

        assertThatThrownBy(() ->
                service.complete(DERIVATIVE_ID, COPY_ID, false)
        ).extracting("errorCode")
                .isEqualTo(ErrorCode.MEDIA_DERIVATIVE_FILE_INVALID);
    }

    @Test
    void 원본이_삭제되면_사본을_실패_처리하고_사본_파일도_삭제한다() {
        FileDerivative ready = pendingDerivative(SOURCE_ETAG);
        ready.attach(COPY_ID, FileDerivativeStatus.READY, NOW);
        FileDerivative pending = pendingDerivative(SOURCE_ETAG);
        FileMeta copy = photo(COPY_ID, STUDY_ID, "\"c\"");
        when(derivativeRepository.findAllBySourceFileIdForUpdate(SOURCE_ID))
                .thenReturn(java.util.List.of(ready, pending));
        when(fileMetaRepository.findByIdForUpdate(COPY_ID))
                .thenReturn(Optional.of(copy));

        service.retireForDeletedSource(SOURCE_ID);

        assertThat(ready.getStatus()).isEqualTo(FileDerivativeStatus.FAILED);
        assertThat(ready.getFailureCode()).isEqualTo("SOURCE_DELETED");
        assertThat(pending.getStatus())
                .isEqualTo(FileDerivativeStatus.FAILED);
        assertThat(copy.getDeletedAt()).isEqualTo(NOW);
    }

    @Test
    void 공개_URL은_사본_파일로만_발급하고_원본으로는_발급하지_않는다() {
        when(fileMetaRepository.findById(SOURCE_ID)).thenReturn(Optional.of(
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG)
        ));
        FileDerivative ready = pendingDerivative(SOURCE_ETAG);
        ready.attach(COPY_ID, FileDerivativeStatus.READY, NOW);
        when(derivativeRepository
                .findFirstBySourceFileIdAndKindAndStatusOrderByVersionDesc(
                        SOURCE_ID,
                        FileDerivativeKind.PUBLIC_REDACTED,
                        FileDerivativeStatus.READY
                )).thenReturn(Optional.of(ready));
        MediaAccessUrl copyUrl = new MediaAccessUrl(
                "https://signed.example/copy",
                NOW.plusSeconds(600)
        );
        when(accessUrlProvider.issue(COPY_ID)).thenReturn(copyUrl);

        Optional<MediaAccessUrl> result = service.findPublicAccessUrl(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED
        );

        assertThat(result).contains(copyUrl);
        verify(accessUrlProvider, never()).issue(SOURCE_ID);
    }

    @Test
    void 공개_가능한_사본이_없으면_원본으로_대체하지_않고_빈_값이다() {
        when(fileMetaRepository.findById(SOURCE_ID)).thenReturn(Optional.of(
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG)
        ));
        when(derivativeRepository
                .findFirstBySourceFileIdAndKindAndStatusOrderByVersionDesc(
                        SOURCE_ID,
                        FileDerivativeKind.PUBLIC_REDACTED,
                        FileDerivativeStatus.READY
                )).thenReturn(Optional.empty());

        assertThat(service.findPublicAccessUrl(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED
        )).isEmpty();
        verify(accessUrlProvider, never()).issue(anyLong());
    }

    @Test
    void 원본이_삭제되면_사본도_공개하지_않는다() {
        FileMeta source = photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG);
        source.markDeleted(NOW.minusSeconds(1));
        when(fileMetaRepository.findById(SOURCE_ID))
                .thenReturn(Optional.of(source));

        assertThat(service.findPublicAccessUrl(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED
        )).isEmpty();
        verify(accessUrlProvider, never()).issue(anyLong());
    }

    @Test
    void 사본_파일이_삭제됐으면_빈_값이다() {
        when(fileMetaRepository.findById(SOURCE_ID)).thenReturn(Optional.of(
                photo(SOURCE_ID, STUDY_ID, SOURCE_ETAG)
        ));
        FileDerivative ready = pendingDerivative(SOURCE_ETAG);
        ready.attach(COPY_ID, FileDerivativeStatus.READY, NOW);
        when(derivativeRepository
                .findFirstBySourceFileIdAndKindAndStatusOrderByVersionDesc(
                        SOURCE_ID,
                        FileDerivativeKind.THUMBNAIL,
                        FileDerivativeStatus.READY
                )).thenReturn(Optional.of(ready));
        when(accessUrlProvider.issue(COPY_ID)).thenThrow(
                new BusinessException(ErrorCode.MEDIA_ACCESS_DENIED)
        );

        assertThat(service.findPublicAccessUrl(
                SOURCE_ID,
                FileDerivativeKind.THUMBNAIL
        )).isEmpty();
    }

    private void givenComplete(
            FileDerivative derivative,
            FileMeta source,
            FileMeta copy
    ) {
        when(derivativeRepository.findByIdForUpdate(DERIVATIVE_ID))
                .thenReturn(Optional.of(derivative));
        when(fileMetaRepository.findById(source.getId()))
                .thenReturn(Optional.of(source));
        when(fileMetaRepository.findByIdForUpdate(copy.getId()))
                .thenReturn(Optional.of(copy));
    }

    private FileDerivative pendingDerivative(String sourceEtag) {
        FileDerivative derivative = FileDerivative.pending(
                SOURCE_ID,
                FileDerivativeKind.PUBLIC_REDACTED,
                1,
                sourceEtag,
                "processor",
                NOW.minusSeconds(60)
        );
        ReflectionTestUtils.setField(derivative, "id", DERIVATIVE_ID);
        return derivative;
    }

    private FileMeta photo(long id, long studyId, String etag) {
        return file(id, studyId, FileUsage.FIELD_PHOTO, etag);
    }

    private FileMeta file(
            long id,
            long studyId,
            FileUsage usage,
            String etag
    ) {
        FileMeta file = FileMeta.pending(
                10L,
                studyId,
                usage,
                "photo.jpg",
                "pending/" + id + ".jpg",
                "image/jpeg",
                100L,
                NOW.plusSeconds(300),
                NOW.minusSeconds(120)
        );
        file.complete("photo/" + id + ".jpg", "image/jpeg", 100L, null, etag);
        ReflectionTestUtils.setField(file, "id", id);
        return file;
    }
}
