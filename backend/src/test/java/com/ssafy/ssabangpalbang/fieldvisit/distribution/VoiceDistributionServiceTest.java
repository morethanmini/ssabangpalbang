package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecordTranscriptSegment;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordTranscriptSegmentRepository;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitReadStatus;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoiceDistributionServiceTest {

    private static final long STUDY_ID = 7L;
    private static final long SESSION_ID = 100L;
    private static final long MEMBER_ID = 42L;
    private static final long RECORD_ID = 901L;

    private final FieldVisitAccessService accessService = mock();
    private final FieldRecordRepository recordRepository = mock();
    private final FieldRecordTranscriptSegmentRepository segmentRepository = mock();
    private final ChecklistItemRepository itemRepository = mock();
    private final VoiceDistributionAiClient aiClient = mock();
    private VoiceDistributionService service;

    @BeforeEach
    void setUp() {
        service = new VoiceDistributionService(
                accessService, recordRepository, segmentRepository, itemRepository, aiClient
        );
        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(SESSION_ID);
        when(accessService.readRecordStatus(STUDY_ID, MEMBER_ID, ErrorCode.FIELD_RECORD_ACCESS_DENIED))
                .thenReturn(new FieldVisitReadStatus(session, null, false));
        when(itemRepository.findOwnedBySession(SESSION_ID, MEMBER_ID)).thenReturn(List.of(
                item(501L, "놀이터", "놀이터 바닥", "푹신한지"),
                item(502L, "주차", "주차장 진입로", null)
        ));
    }

    @Test
    void 본인_항목만_보내고_제목을_붙여_돌려주며_미분류도_남긴다() {
        givenRecord(MEMBER_ID, FieldRecord.STT_STATUS_DONE, "놀이터 바닥이 푹신해요. 날씨가 좋아요.");
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of(
                segment(0, 0, 4000, "놀이터 바닥이 푹신해요. 날씨가 좋아요.")
        ));
        when(aiClient.distribute(any())).thenReturn(new VoiceDistributionAiResponse(List.of(
                span(0, 0, 13, "놀이터 바닥이 푹신해요.", "SUGGESTED",
                        List.of(candidate(501L, 0.91), candidate(999L, 0.95))),
                span(0, 14, 22, "날씨가 좋아요.", "UNCLASSIFIED", List.of())
        ), "e5", 0.82));

        VoiceDistributionResponse response = service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID);

        ArgumentCaptor<VoiceDistributionAiRequest> sent = ArgumentCaptor.forClass(VoiceDistributionAiRequest.class);
        verify(aiClient).distribute(sent.capture());
        assertThat(sent.getValue().items())
                .extracting(VoiceDistributionAiRequest.Item::checklistItemId)
                .containsExactly(501L, 502L);
        assertThat(sent.getValue().items().get(0).text()).isEqualTo("놀이터 놀이터 바닥 푹신한지");
        assertThat(sent.getValue().segments())
                .containsExactly(new VoiceDistributionAiRequest.Segment(0, 0, 4000, "놀이터 바닥이 푹신해요. 날씨가 좋아요."));

        assertThat(response.recordId()).isEqualTo(RECORD_ID);
        assertThat(response.segmentsAvailable()).isTrue();
        assertThat(response.spans()).hasSize(2);
        assertThat(response.spans()).allSatisfy(span -> {
            assertThat(span.segmentStartMs()).isZero();
            assertThat(span.segmentEndMs()).isEqualTo(4000);
        });
        VoiceDistributionResponse.Span suggested = response.spans().get(0);
        assertThat(suggested.status()).isEqualTo("SUGGESTED");
        // 다른 사람(또는 없는) 항목 999는 버린다.
        assertThat(suggested.candidates())
                .containsExactly(new VoiceDistributionResponse.Candidate(501L, "놀이터 바닥", 0.91));
        assertThat(response.spans().get(1).status()).isEqualTo("UNCLASSIFIED");
        assertThat(response.spans().get(1).text()).isEqualTo("날씨가 좋아요.");
    }

    @Test
    void 남은_후보가_없으면_미분류로_바꾼다() {
        givenRecord(MEMBER_ID, FieldRecord.STT_STATUS_DONE, "다른 항목 이야기");
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of());
        when(aiClient.distribute(any())).thenReturn(new VoiceDistributionAiResponse(List.of(
                span(0, 0, 9, "다른 항목 이야기", "SUGGESTED", List.of(candidate(999L, 0.99)))
        ), "e5", 0.82));

        VoiceDistributionResponse response = service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID);

        assertThat(response.spans().get(0).status()).isEqualTo("UNCLASSIFIED");
        assertThat(response.spans().get(0).candidates()).isEmpty();
    }

    @Test
    void 구간이_없는_기록은_전체_문장을_시각_없이_보낸다() {
        givenRecord(MEMBER_ID, FieldRecord.STT_STATUS_DONE, "예전 녹음 문장");
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of());
        when(aiClient.distribute(any())).thenReturn(new VoiceDistributionAiResponse(List.of(), "e5", 0.82));

        service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID);

        ArgumentCaptor<VoiceDistributionAiRequest> sent = ArgumentCaptor.forClass(VoiceDistributionAiRequest.class);
        verify(aiClient).distribute(sent.capture());
        assertThat(sent.getValue().segments())
                .containsExactly(new VoiceDistributionAiRequest.Segment(0, null, null, "예전 녹음 문장"));
    }

    @Test
    void 구간_없는_긴_문장은_AI_한도에_맞게_나눠_보낸다() {
        String text = "가".repeat(VoiceDistributionService.MAX_SEGMENT_TEXT) + "나".repeat(10);
        givenRecord(MEMBER_ID, FieldRecord.STT_STATUS_DONE, text);
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of());
        when(aiClient.distribute(any())).thenReturn(new VoiceDistributionAiResponse(List.of(), "e5", 0.6));

        VoiceDistributionResponse response = service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID);

        ArgumentCaptor<VoiceDistributionAiRequest> sent = ArgumentCaptor.forClass(VoiceDistributionAiRequest.class);
        verify(aiClient).distribute(sent.capture());
        assertThat(sent.getValue().segments())
                .extracting(VoiceDistributionAiRequest.Segment::seq, segment -> segment.text().length())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(0, VoiceDistributionService.MAX_SEGMENT_TEXT),
                        org.assertj.core.groups.Tuple.tuple(1, 10)
                );
        assertThat(response.segmentsAvailable()).isFalse();
    }

    @Test
    void 다른_사람의_녹음은_분배할_수_없다() {
        givenRecord(77L, FieldRecord.STT_STATUS_DONE, "남의 녹음");

        assertThatThrownBy(() -> service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FIELD_RECORD_ACCESS_DENIED);
        verify(aiClient, never()).distribute(any());
    }

    @Test
    void 변환이_끝나지_않은_음성_기록은_409다() {
        givenRecord(MEMBER_ID, FieldRecord.STT_STATUS_PROCESSING, null);

        assertThatThrownBy(() -> service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FIELD_RECORD_DISTRIBUTION_NOT_READY);
    }

    @Test
    void 없는_기록은_404다() {
        when(recordRepository.findByIdAndSessionId(RECORD_ID, SESSION_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FIELD_RECORD_NOT_FOUND);
    }

    @Test
    void AI_호출이_실패하면_503이다() {
        givenRecord(MEMBER_ID, FieldRecord.STT_STATUS_DONE, "놀이터");
        when(segmentRepository.findByFieldRecordIdOrderBySeq(RECORD_ID)).thenReturn(List.of());
        when(aiClient.distribute(any())).thenThrow(new VoiceDistributionUnavailableException("down"));

        assertThatThrownBy(() -> service.suggest(STUDY_ID, MEMBER_ID, RECORD_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FIELD_RECORD_DISTRIBUTION_UNAVAILABLE);
    }

    private void givenRecord(long authorId, String sttStatus, String text) {
        FieldRecord record = FieldRecord.reconstructStt(
                SESSION_ID, 501L, authorId, text, sttStatus, "STT:dist", Instant.now()
        );
        ReflectionTestUtils.setField(record, "id", RECORD_ID);
        when(recordRepository.findByIdAndSessionId(RECORD_ID, SESSION_ID)).thenReturn(Optional.of(record));
    }

    private static ChecklistItem item(long id, String category, String title, String subtitle) {
        ChecklistItem item = ChecklistItem.create(1L, category, title, subtitle, 1, null);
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

    private static VoiceDistributionAiResponse.Span span(
            int seq, int charStart, int charEnd, String text, String status,
            List<VoiceDistributionAiResponse.Candidate> candidates
    ) {
        return new VoiceDistributionAiResponse.Span(
                seq, charStart, charEnd, text, null, null, true, status, candidates
        );
    }

    private static VoiceDistributionAiResponse.Candidate candidate(long id, double score) {
        return new VoiceDistributionAiResponse.Candidate(id, score);
    }
}
