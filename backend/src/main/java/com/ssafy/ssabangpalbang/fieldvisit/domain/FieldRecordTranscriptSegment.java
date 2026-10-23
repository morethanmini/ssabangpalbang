package com.ssafy.ssabangpalbang.fieldvisit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * STT 현장 기록의 받아쓰기 구간(AI-007). 시각은 녹음 시작 기준 밀리초다.
 *
 * <p>STT 결과 처리({@code SttResultPersistenceRepository})가 JDBC로 저장한다. 기록 문장을 고치거나 기록을 지우면
 * 구간은 더 이상 그 문장과 맞지 않으므로 {@code FieldRecordService}가 함께 지운다.</p>
 */
@Entity
@Table(name = "field_record_transcript_segment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FieldRecordTranscriptSegment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "field_record_id", nullable = false)
    private Long fieldRecordId;

    @Column(name = "seq", nullable = false)
    private Integer seq;

    @Column(name = "start_ms", nullable = false)
    private Integer startMs;

    @Column(name = "end_ms", nullable = false)
    private Integer endMs;

    @Column(name = "text_content", nullable = false, length = 2000)
    private String textContent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
