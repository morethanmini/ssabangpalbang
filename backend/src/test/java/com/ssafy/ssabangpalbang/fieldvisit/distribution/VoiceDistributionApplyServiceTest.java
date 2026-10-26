package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordTranscriptSegment;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.domain.VoiceSourceSpan;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordTranscriptSegmentRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldRecordFingerprint;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoiceDistributionApplyServiceTest {

    private static final long STUDY_ID = 7L;
    private static final long SESSION_ID = 100L;
    private static final long MEMBER_ID = 42L;
    private static final long RECORD_ID = 901L;
    private static final String TEXT = "놀이터 바닥이 푹신해요. 주차장 입구가 좁아요.";
    private static final String UUID_A = "11111111-1111-4111-8111-111111111111";
    private static final String UUID_B = "22222222-2222-4222-8222-222222222222";

    private final FieldVisitAccessService accessService = mock();
    private final FieldRecordRepository recordRepository = mock();
    private final FieldRecordTranscriptSegmentRepository segmentRepository = mock();
    private final ChecklistItemRepository itemRepository = mock();
    private final AtomicLong ids = new AtomicLong(2000);
    private VoiceDistributionApplyService service;

    @BeforeEach
    void setUp() {
        service = new VoiceDistributionApplyService(accessService, recordRepository, segmentRepository, itemRepository);
        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(SESSION_ID);
        when(accessService.requireWritableParticipation(
                STUDY_ID, MEMBER_ID, ErrorCode.FIELD_RECORD_CREATE_FORBIDDEN,
                FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
        )).thenReturn(new FieldVisitParticipation(session, null));
        when(itemRepository.findOwnedBySession(SESSION_ID, MEMBER_ID)).thenReturn(List.of(
                item(501L, "놀이터 바닥"), item(502L, "주차장 진입로")
        ));
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of(
                segment(0, 0, 4000, "놀이터 바닥이 푹신해요."), segment(1, 4000, 9000, "주차장 입구가 좁아요.")
        ));
        when(recordRepository.findByClientRequestId(anyString())).thenReturn(Optional.empty());
        when(recordRepository.saveAndFlush(any(FieldRecord.class))).thenAnswer(invocation -> {
            FieldRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", ids.incrementAndGet());
            return saved;
        });
    }

    @Test
    void 확정문을_항목별_TEXT_기록으로_만들고_출처_구간_시각을_서버가_채운다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);

        VoiceDistributionApplyResponse response = service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request(
                entry(UUID_A, 501L, "놀이터 바닥 푹신함", span(0, 0, 13)),
                entry(UUID_B, 502L, "주차장 입구 좁음", span(1, 0, 12))
        ));

        ArgumentCaptor<FieldRecord> saved = ArgumentCaptor.forClass(FieldRecord.class);
        verify(recordRepository, times(2)).saveAndFlush(saved.capture());
        FieldRecord first = saved.getAllValues().get(0);
        assertThat(first.getSourceType().name()).isEqualTo("TEXT");
        assertThat(first.getChecklistItemId()).isEqualTo(501L);
        assertThat(first.getTextContent()).isEqualTo("놀이터 바닥 푹신함");
        assertThat(first.getSourceRecordId()).isEqualTo(RECORD_ID);
        assertThat(first.getSourceVersion()).isEqualTo(FieldRecordFingerprint.ofSourceText(TEXT));
        assertThat(first.getSourceSpans()).containsExactly(new VoiceSourceSpan(0, 0, 13, 0, 4000));
        assertThat(saved.getAllValues().get(1).getSourceSpans())
                .containsExactly(new VoiceSourceSpan(1, 0, 12, 4000, 9000));
        assertThat(response.createdCount()).isEqualTo(2);
        assertThat(response.alreadyAppliedCount()).isZero();
        assertThat(response.records()).extracting(VoiceDistributionApplyResponse.AppliedRecord::created)
                .containsExactly(true, true);
    }

    @Test
    void 합친_문장은_출처_범위를_여러_개_남긴다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);

        service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request(
                entry(UUID_A, 501L, "놀이터와 주차장", span(0, 0, 13), span(1, 0, 12))
        ));

        ArgumentCaptor<FieldRecord> saved = ArgumentCaptor.forClass(FieldRecord.class);
        verify(recordRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getSourceSpans()).hasSize(2);
    }

    @Test
    void 같은_요청을_다시_보내면_새로_만들지_않고_기존_기록을_돌려준다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);
        List<FieldRecord> created = new ArrayList<>();
        when(recordRepository.saveAndFlush(any(FieldRecord.class))).thenAnswer(invocation -> {
            FieldRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", ids.incrementAndGet());
            created.add(saved);
            return saved;
        });
        VoiceDistributionApplyRequest request = request(entry(UUID_A, 501L, "놀이터 바닥 푹신함", span(0, 0, 13)));
        service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request);
        when(recordRepository.findByClientRequestId(UUID_A)).thenReturn(Optional.of(created.get(0)));

        VoiceDistributionApplyResponse retried = service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request);

        verify(recordRepository, times(1)).saveAndFlush(any());
        assertThat(retried.createdCount()).isZero();
        assertThat(retried.alreadyAppliedCount()).isEqualTo(1);
        assertThat(retried.records().get(0).recordId()).isEqualTo(created.get(0).getId());
    }

    @Test
    void 화면을_다시_열어_새_키로_같은_내용을_보내도_새로_만들지_않는다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);
        List<FieldRecord> created = new ArrayList<>();
        when(recordRepository.saveAndFlush(any(FieldRecord.class))).thenAnswer(invocation -> {
            FieldRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", ids.incrementAndGet());
            created.add(saved);
            return saved;
        });
        service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request(entry(UUID_A, 501L, "놀이터 바닥", span(0, 0, 13))));
        when(recordRepository.findFirstBySourceRecordIdAndRequestFingerprintAndDeletedAtIsNull(
                RECORD_ID, created.get(0).getRequestFingerprint()
        )).thenReturn(Optional.of(created.get(0)));

        VoiceDistributionApplyResponse again = service.apply(STUDY_ID, MEMBER_ID, RECORD_ID,
                request(entry(UUID_B, 501L, "놀이터 바닥", span(0, 0, 13))));

        verify(recordRepository, times(1)).saveAndFlush(any());
        assertThat(again.createdCount()).isZero();
        assertThat(again.records().get(0).recordId()).isEqualTo(created.get(0).getId());
    }

    @Test
    void 같은_키를_다른_내용에_쓰면_거부한다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);
        List<FieldRecord> created = new ArrayList<>();
        when(recordRepository.saveAndFlush(any(FieldRecord.class))).thenAnswer(invocation -> {
            FieldRecord saved = invocation.getArgument(0);
            created.add(saved);
            return saved;
        });
        service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request(entry(UUID_A, 501L, "처음 문장", span(0, 0, 13))));
        when(recordRepository.findByClientRequestId(UUID_A)).thenReturn(Optional.of(created.get(0)));

        assertThatThrownBy(() -> service.apply(STUDY_ID, MEMBER_ID, RECORD_ID,
                request(entry(UUID_A, 501L, "고친 문장", span(0, 0, 13)))))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.FIELD_RECORD_IDEMPOTENCY_KEY_REUSED));
    }

    @Test
    void 제안_뒤_원문이_바뀌면_이전_범위를_쓰지_않는다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, "사용자가 고친 문장");

        assertError(request(entry(UUID_A, 501L, "놀이터", span(0, 0, 3))),
                ErrorCode.FIELD_RECORD_DISTRIBUTION_SOURCE_CHANGED);
        verify(recordRepository, never()).saveAndFlush(any());
    }

    @Test
    void 원문_범위를_벗어나거나_없는_구간이면_하나도_만들지_않는다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);

        assertError(request(
                entry(UUID_A, 501L, "놀이터", span(0, 0, 13)),
                entry(UUID_B, 502L, "주차장", span(1, 0, 99))
        ), ErrorCode.FIELD_RECORD_DISTRIBUTION_SOURCE_INVALID);
        assertError(request(entry(UUID_A, 501L, "놀이터", span(7, 0, 1))),
                ErrorCode.FIELD_RECORD_DISTRIBUTION_SOURCE_INVALID);
        assertError(request(entry(UUID_A, 501L, "놀이터", span(0, 5, 5))),
                ErrorCode.FIELD_RECORD_DISTRIBUTION_SOURCE_INVALID);
        verify(recordRepository, never()).saveAndFlush(any());
    }

    @Test
    void 구간이_없는_예전_기록은_전체_문장_조각_기준으로_범위를_검사하고_시각은_비운다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of());

        service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request(
                entry(UUID_A, 501L, "놀이터", span(0, 0, TEXT.codePointCount(0, TEXT.length())))
        ));

        ArgumentCaptor<FieldRecord> saved = ArgumentCaptor.forClass(FieldRecord.class);
        verify(recordRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getSourceSpans())
                .containsExactly(new VoiceSourceSpan(0, 0, TEXT.codePointCount(0, TEXT.length()), null, null));
    }

    @Test
    void 남의_항목_남의_녹음_변환_전_기록은_거부한다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);
        assertError(request(entry(UUID_A, 999L, "남의 항목", span(0, 0, 3))), ErrorCode.CHECKLIST_ITEM_NOT_FOUND);

        givenSource(77L, FieldRecord.STT_STATUS_DONE, TEXT);
        assertError(request(entry(UUID_A, 501L, "놀이터", span(0, 0, 3))), ErrorCode.FIELD_RECORD_ACCESS_DENIED);

        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_PROCESSING, TEXT);
        assertError(request(entry(UUID_A, 501L, "놀이터", span(0, 0, 3))),
                ErrorCode.FIELD_RECORD_DISTRIBUTION_NOT_READY);
        verify(recordRepository, never()).saveAndFlush(any());
    }

    @Test
    void 한_요청_안에서_같은_키를_두_번_쓰면_거부한다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);

        assertError(request(
                entry(UUID_A, 501L, "놀이터", span(0, 0, 3)),
                entry(UUID_A.toUpperCase(), 502L, "주차장", span(1, 0, 3))
        ), ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);
    }

    @Test
    void 임장이_끝났으면_접근_검사에서_거부된다() {
        when(accessService.requireWritableParticipation(
                STUDY_ID, MEMBER_ID, ErrorCode.FIELD_RECORD_CREATE_FORBIDDEN,
                FieldVisitAccessService.FIELD_RECORD_PARTICIPANT_ENDED_MESSAGE
        )).thenThrow(new BusinessException(ErrorCode.FIELD_VISIT_ALREADY_ENDED));

        assertError(request(entry(UUID_A, 501L, "놀이터", span(0, 0, 3))), ErrorCode.FIELD_VISIT_ALREADY_ENDED);
        verify(recordRepository, never()).findByIdAndSessionIdForUpdate(any(), any());
    }

    @Test
    void 일반_기록_API가_같은_키를_먼저_썼으면_재사용으로_거부한다() {
        givenSource(MEMBER_ID, FieldRecord.STT_STATUS_DONE, TEXT);
        when(recordRepository.saveAndFlush(any(FieldRecord.class)))
                .thenThrow(new DataIntegrityViolationException("uk_field_record_client_request_id"));

        assertError(request(entry(UUID_A, 501L, "놀이터", span(0, 0, 3))),
                ErrorCode.FIELD_RECORD_IDEMPOTENCY_KEY_REUSED);
    }

    private void assertError(VoiceDistributionApplyRequest request, ErrorCode expected) {
        assertThatThrownBy(() -> service.apply(STUDY_ID, MEMBER_ID, RECORD_ID, request))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(expected));
    }

    private void givenSource(long authorId, String sttStatus, String text) {
        FieldRecord record = FieldRecord.reconstructStt(
                SESSION_ID, 501L, authorId, text, sttStatus, "stt-" + authorId, Instant.now()
        );
        ReflectionTestUtils.setField(record, "id", RECORD_ID);
        when(recordRepository.findByIdAndSessionIdForUpdate(RECORD_ID, SESSION_ID)).thenReturn(Optional.of(record));
    }

    private static VoiceDistributionApplyRequest request(VoiceDistributionApplyRequest.Entry... entries) {
        return new VoiceDistributionApplyRequest(FieldRecordFingerprint.ofSourceText(TEXT), List.of(entries));
    }

    private static VoiceDistributionApplyRequest.Entry entry(
            String clientRequestId, long itemId, String text, VoiceDistributionApplyRequest.Span... spans
    ) {
        return new VoiceDistributionApplyRequest.Entry(clientRequestId, itemId, text, List.of(spans));
    }

    private static VoiceDistributionApplyRequest.Span span(int seq, int start, int end) {
        return new VoiceDistributionApplyRequest.Span(seq, start, end);
    }

    private static ChecklistItem item(long id, String title) {
        ChecklistItem item = ChecklistItem.create(1L, "분류", title, null, 1, null);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    private static FieldRecordTranscriptSegment segment(int seq, int startMs, int endMs, String text) {
        FieldRecordTranscriptSegment segment = BeanUtils.instantiateClass(FieldRecordTranscriptSegment.class);
        ReflectionTestUtils.setField(segment, "seq", seq);
        ReflectionTestUtils.setField(segment, "startMs", startMs);
        ReflectionTestUtils.setField(segment, "endMs", endMs);
        ReflectionTestUtils.setField(segment, "textContent", text);
        return segment;
    }
}
