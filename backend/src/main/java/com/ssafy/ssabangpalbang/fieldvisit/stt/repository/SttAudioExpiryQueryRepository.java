package com.ssafy.ssabangpalbang.fieldvisit.stt.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class SttAudioExpiryQueryRepository {

    private final JdbcClient jdbcClient;

    /**
     * 보관 기한(업로드 +24시간)이 지났는데 저장소에 남은 STT 음성을 고른다. 전사가 실패했거나 요청하지 않은
     * 음성이 대상이다. 대기·처리 중인 작업이 가리키는 음성은 건너뛴다. 만료 뒤에는 작업 생성·재시도가
     * 거부되므로 고른 뒤에 새 작업이 붙지 않는다.
     */
    public List<ExpiredAudio> findExpiredAudio(Instant now, int limit) {
        return jdbcClient.sql("""
                        SELECT f.id, f.owner_id
                        FROM file_meta f
                        WHERE f.file_usage = 'STT_AUDIO'
                          AND f.upload_status = 'COMPLETED'
                          AND f.deleted_at IS NULL
                          AND f.expires_at <= :now
                          AND NOT EXISTS (
                              SELECT 1
                              FROM stt_job j
                              WHERE j.audio_file_id = f.id
                                AND j.status IN ('PENDING', 'PROCESSING')
                          )
                        ORDER BY f.expires_at, f.id
                        LIMIT :limit
                        """)
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((resultSet, rowNum) -> new ExpiredAudio(
                        resultSet.getLong("id"),
                        resultSet.getLong("owner_id")
                ))
                .list();
    }

    public record ExpiredAudio(Long fileId, Long ownerId) {
    }
}
