package com.ssafy.ssabangpalbang.report.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.media.deidentification.DeidReleaseCodec;
import java.time.Clock;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.dto.response.MediaPrepareResponse;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import com.ssafy.ssabangpalbang.media.service.FileDerivativeService;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.media.service.MediaMutationService;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoRedactionRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository.PhotoTarget;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository.SourceRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReportPhotoRedactionServiceTest {

    private static final long AUTHOR = 7L;
    private static final long REPORT = 5L;
    private static final long SESSION = 30L;
    private static final long RECORD = 9L;
    private static final long PHOTO = 100L;
    private static final long STUDY = 3L;
    private static final long BASE = 11L;
    private static final long BASE_FILE = 200L;

    private final MemberRepository members = mock(MemberRepository.class);
    private final ReportPublicationRepository publications = mock(ReportPublicationRepository.class);
    private final ReportPhotoRedactionRepository redactions = mock(ReportPhotoRedactionRepository.class);
    private final FileMetaRepository files = mock(FileMetaRepository.class);
    private final FileDerivativeService derivatives = mock(FileDerivativeService.class);
    private final MediaMutationService mutations = mock(MediaMutationService.class);
    private final MediaAccessUrlProvider urls = mock(MediaAccessUrlProvider.class);
    private final PhotoRedactionImageRenderer renderer = mock(PhotoRedactionImageRenderer.class);
    private final PhotoRedactionStorageClient storage = mock(PhotoRedactionStorageClient.class);

    private ReportPhotoRedactionService service;

    @BeforeEach
    void setUp() {
        Member active = mock(Member.class);
        when(active.getStatus()).thenReturn(MemberStatus.ACTIVE);
        when(members.findById(anyLong())).thenReturn(Optional.of(active));
        // 사진 공개·가림 조정은 스터디장이 한다(S15P31F104-289). 이 시험의 사진 작성자가 스터디장이다.
        SourceRow source = new SourceRow(REPORT, SESSION, ReportStatus.DONE, "COMPLETED",
                OffsetDateTime.parse("2026-11-04T10:00:00+09:00"), "{}", AUTHOR, true);
        when(publications.findSource(REPORT)).thenReturn(Optional.of(source));
        when(publications.findSourceForUpdate(REPORT)).thenReturn(Optional.of(source));
        when(files.findByIdForUpdate(PHOTO)).thenReturn(Optional.of(mock(FileMeta.class)));
        when(urls.issue(anyLong())).thenAnswer(invocation -> new MediaAccessUrl(
                "https://media.test/" + invocation.getArgument(0), Instant.parse("2026-11-05T01:00:00Z")));
        service = new ReportPhotoRedactionService(members, publications, redactions, files, derivatives,
                mutations, urls, renderer, storage, mock(PlatformTransactionManager.class),
                new DeidReleaseCodec(new ObjectMapper()), Clock.systemUTC());
    }

    @Test
    void 스터디장이_아니면_403이고_URL을_발급하지_않는다() {
        target(target(AUTHOR + 1, FileDerivativeStatus.READY));

        assertThatThrownBy(() -> service.review(AUTHOR + 1, REPORT, RECORD))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        verifyNoInteractions(urls);
    }

    @Test
    void 비교_조회는_원본과_READY_사본_URL을_주고_처리_중이면_사본_URL이_없다() {
        target(target(AUTHOR, FileDerivativeStatus.READY));
        ReportPhotoReviewResponse ready = service.review(AUTHOR, REPORT, RECORD);
        assertThat(ready.originalUrl()).isEqualTo("https://media.test/" + PHOTO);
        assertThat(ready.copyUrl()).isEqualTo("https://media.test/" + BASE_FILE);
        assertThat(ready.redactable()).isTrue();

        target(new PhotoTarget(RECORD, AUTHOR, PHOTO, STUDY, BASE, 1, FileDerivativeStatus.PENDING, null));
        ReportPhotoReviewResponse pending = service.review(AUTHOR, REPORT, RECORD);
        assertThat(pending.originalUrl()).isNotNull();
        assertThat(pending.copyUrl()).isNull();
        assertThat(pending.redactable()).isFalse();
        // 스터디장이 다른 사람 사진을 보면 가린 사본만 주고 원본은 주지 않는다.
        target(target(AUTHOR + 1, FileDerivativeStatus.READY));
        ReportPhotoReviewResponse others = service.review(AUTHOR, REPORT, RECORD);
        assertThat(others.originalUrl()).isNull();
        assertThat(others.copyUrl()).isEqualTo("https://media.test/" + BASE_FILE);
    }

    @Test
    void 보고_있던_사본이_최신이_아니면_409이고_이미지를_받지_않는다() {
        target(target(AUTHOR, FileDerivativeStatus.READY));

        assertThatThrownBy(() -> service.redact(AUTHOR, REPORT, RECORD, request(BASE - 1, box())))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);
        verifyNoInteractions(storage, renderer, mutations, derivatives);
    }

    @Test
    void 실패한_사본에는_가림을_요청할_수_없다() {
        target(new PhotoTarget(RECORD, AUTHOR, PHOTO, STUDY, BASE, 1, FileDerivativeStatus.FAILED, null));

        assertThatThrownBy(() -> service.redact(AUTHOR, REPORT, RECORD, request(BASE, box())))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);
    }

    @Test
    void READY_사본에서_영역을_비우면_400이다() {
        target(target(AUTHOR, FileDerivativeStatus.READY));

        assertThatThrownBy(() -> service.redact(AUTHOR, REPORT, RECORD,
                new ReportPhotoRedactionRequest(BASE, List.of())))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        verifyNoInteractions(derivatives);
    }

    @Test
    void 확인_필요_사본을_가릴_곳_없음으로_확인하면_그_사본을_READY로_바꾼다() {
        target(target(AUTHOR, FileDerivativeStatus.REVIEW_REQUIRED));
        FileDerivative approved = derivative(BASE, 1, FileDerivativeStatus.READY);
        when(derivatives.approve(BASE)).thenReturn(approved);

        ReportPhotoRedactionResponse response = service.redact(AUTHOR, REPORT, RECORD,
                new ReportPhotoRedactionRequest(BASE, List.of()));

        assertThat(response.derivativeId()).isEqualTo(BASE);
        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        verify(derivatives, never()).request(anyLong(), any(), any());
        verifyNoInteractions(storage, mutations);
    }

    @Test
    void 추가_가림은_사본에_칠한_새_버전을_만들고_이전_승인과_공개본을_내린다() {
        target(target(AUTHOR, FileDerivativeStatus.READY));
        when(storage.download("https://media.test/" + BASE_FILE)).thenReturn(new byte[]{1, 2, 3});
        when(renderer.render(any(), any())).thenReturn(
                new PhotoRedactionImageRenderer.Rendered(new byte[]{9, 9}, 10, 10, 1));
        MediaPrepareResponse upload = new MediaPrepareResponse(500L, FileUsage.FIELD_PHOTO, "https://s3.test/put",
                "PUT", Map.of("Content-Type", "image/jpeg"), null, Instant.now(), null);
        when(mutations.prepareSystemUpload(AUTHOR, STUDY, FileUsage.FIELD_PHOTO, "image/jpeg", 2L)).thenReturn(upload);
        FileDerivative created = derivative(12L, 2, FileDerivativeStatus.PENDING);
        when(derivatives.request(PHOTO, FileDerivativeKind.PUBLIC_REDACTED, ReportPhotoRedactionService.PROCESSOR))
                .thenReturn(created);
        FileDerivative attached = derivative(12L, 2, FileDerivativeStatus.READY);
        when(derivatives.complete(12L, 500L, false)).thenReturn(attached);
        when(publications.deletePhotoApprovals(RECORD)).thenReturn(List.of(BASE));
        when(publications.livePublicationHasPhoto(REPORT, List.of(BASE))).thenReturn(true);
        when(publications.withdrawLive(REPORT, AUTHOR, "PHOTO_REVOKED")).thenReturn(Optional.of(77L));

        ReportPhotoRedactionResponse response = service.redact(AUTHOR, REPORT, RECORD, request(BASE, box()));

        assertThat(response.derivativeId()).isEqualTo(12L);
        assertThat(response.derivativeVersion()).isEqualTo(2);
        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThat(response.publicationWithdrawn()).isTrue();
        verify(storage).upload(eq(upload), any(), eq("image/jpeg"));
        verify(mutations).completeSystemUpload(500L);
        verify(files).findByIdForUpdate(PHOTO);
    }

    @Test
    void 올리는_사이_새_사본이_생겼으면_409이고_사본을_만들지_않는다() {
        when(redactions.findTarget(SESSION, RECORD))
                .thenReturn(Optional.of(target(AUTHOR, FileDerivativeStatus.READY)))
                .thenReturn(Optional.of(target(AUTHOR, FileDerivativeStatus.READY)))
                .thenReturn(Optional.of(new PhotoTarget(RECORD, AUTHOR, PHOTO, STUDY, BASE + 5, 2,
                        FileDerivativeStatus.READY, 300L)));
        when(storage.download(any())).thenReturn(new byte[]{1});
        when(renderer.render(any(), any())).thenReturn(new PhotoRedactionImageRenderer.Rendered(new byte[]{9}, 1, 1, 1));
        when(mutations.prepareSystemUpload(anyLong(), anyLong(), any(), any(), anyLong()))
                .thenReturn(new MediaPrepareResponse(500L, FileUsage.FIELD_PHOTO, "https://s3.test/put", "PUT",
                        Map.of(), null, Instant.now(), null));

        assertThatThrownBy(() -> service.redact(AUTHOR, REPORT, RECORD, request(BASE, box())))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);
        verify(derivatives, never()).request(anyLong(), any(), any());
        verify(mutations, never()).completeSystemUpload(anyLong());
    }

    @Test
    void 완료되지_않은_리포트는_409다() {
        when(publications.findSource(REPORT)).thenReturn(Optional.of(new SourceRow(REPORT, SESSION,
                ReportStatus.IN_PROGRESS, "GENERATING", null, null, 1L, true)));

        assertThatThrownBy(() -> service.review(AUTHOR, REPORT, RECORD))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
    }

    private void target(PhotoTarget target) {
        when(redactions.findTarget(SESSION, RECORD)).thenReturn(Optional.of(target));
    }

    private static PhotoTarget target(long authorId, FileDerivativeStatus status) {
        return new PhotoTarget(RECORD, authorId, PHOTO, STUDY, BASE, 1, status, BASE_FILE);
    }

    private static FileDerivative derivative(long id, int version, FileDerivativeStatus status) {
        FileDerivative derivative = mock(FileDerivative.class);
        when(derivative.getId()).thenReturn(id);
        when(derivative.getVersion()).thenReturn(version);
        when(derivative.getStatus()).thenReturn(status);
        return derivative;
    }

    private static ReportPhotoRedactionRequest request(long base, ReportPhotoRedactionRequest.Box box) {
        return new ReportPhotoRedactionRequest(base, List.of(box));
    }

    private static ReportPhotoRedactionRequest.Box box() {
        return new ReportPhotoRedactionRequest.Box(10, 20, 30, 40);
    }
}
