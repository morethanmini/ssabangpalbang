package com.ssafy.ssabangpalbang.fieldvisit.stt.repository;

import com.ssafy.ssabangpalbang.fieldvisit.stt.domain.SttJob;
import com.ssafy.ssabangpalbang.fieldvisit.stt.service.SttTranscriptSegment;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;

@Repository
@RequiredArgsConstructor
public class SttResultPersistenceRepository {

    private static final int BATCH_SIZE = 500;

    private final JdbcClient jdbcClient;
    private final JdbcTemplate jdbcTemplate;

    public Long createFieldRecord(
            SttJob job,
            String textContent,
            OffsetDateTime completedAt
    ) {
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                        INSERT INTO field_record(
                            session_id,
                            checklist_item_id,
                            author_id,
                            source_type,
                            text_content,
                            stt_status,
                            client_request_id,
                            created_at,
                            updated_at
                        ) VALUES (
                            :sessionId,
                            :checklistItemId,
                            :authorId,
                            'STT',
                            :textContent,
                            'DONE',
                            :clientRequestId,
                            :completedAt,
                            :completedAt
                        )
                        """)
                .param("sessionId", job.getSessionId())
                .param("checklistItemId", job.getChecklistItemId())
                .param("authorId", job.getMemberId())
                .param("textContent", textContent)
                .param("clientRequestId", "STT:" + job.getSttId())
                .param("completedAt", completedAt)
                .update(keyHolder, "id");

        Long fieldRecordId = keyHolder.getKeyAs(Long.class);
        if (fieldRecordId == null) {
            throw new IllegalStateException(
                    "생성된 STT 현장 기록 ID를 확인할 수 없습니다."
            );
        }
        return fieldRecordId;
    }

    /** 받아쓰기 구간을 순서대로 저장한다(AI-007). 같은 기록에 다시 부르면 고유 키 위반으로 실패한다. */
    public void insertTranscriptSegments(
            Long fieldRecordId,
            List<SttTranscriptSegment> segments,
            OffsetDateTime createdAt
    ) {
        if (segments.isEmpty()) {
            return;
        }
        Timestamp createdAtValue = Timestamp.from(createdAt.toInstant());
        jdbcTemplate.batchUpdate("""
                        INSERT INTO field_record_transcript_segment(
                            field_record_id, seq, start_ms, end_ms, text_content, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?)
                        """,
                IntStream.range(0, segments.size()).boxed().toList(),
                BATCH_SIZE,
                (statement, seq) -> {
                    SttTranscriptSegment segment = segments.get(seq);
                    statement.setLong(1, fieldRecordId);
                    statement.setInt(2, seq);
                    statement.setInt(3, segment.startMs());
                    statement.setInt(4, segment.endMs());
                    statement.setString(5, segment.text());
                    statement.setTimestamp(6, createdAtValue);
                });
    }

    public String markAudioDeleted(
            Long audioFileId,
            OffsetDateTime deletedAt
    ) {
        String objectKey = jdbcClient.sql("""
                        SELECT s3_key
                        FROM file_meta
                        WHERE id = :audioFileId
                        FOR UPDATE
                        """)
                .param("audioFileId", audioFileId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException(
                        "삭제할 STT 음성 원본을 찾을 수 없습니다. audioFileId="
                                + audioFileId
                ));

        int updated = jdbcClient.sql("""
                        UPDATE file_meta
                        SET upload_status = 'DELETED',
                            deleted_at = COALESCE(deleted_at, :deletedAt)
                        WHERE id = :audioFileId
                        """)
                .param("deletedAt", deletedAt)
                .param("audioFileId", audioFileId)
                .update();
        if (updated != 1) {
            throw new IllegalStateException(
                    "STT 음성 원본 접근 차단에 실패했습니다. audioFileId="
                            + audioFileId
            );
        }
        return objectKey;
    }
}
