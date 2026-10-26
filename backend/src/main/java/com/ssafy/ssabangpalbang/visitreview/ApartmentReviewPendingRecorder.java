package com.ssafy.ssabangpalbang.visitreview;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionSavepoint;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * 임장 종료·종료 취소 서비스가 부르는 기록 창구. 리뷰 미제출·기록 실패가 참여 종료와 리포트 생성을 막지 않도록
 * 기록은 종료 트랜잭션의 JDBC savepoint 안에서 실행하고, 실패는 경고 로그만 남긴다(회원·세션 ID만, 좌표 없음).
 */
@Component
@RequiredArgsConstructor
public class ApartmentReviewPendingRecorder {

    private static final Logger log = LoggerFactory.getLogger(ApartmentReviewPendingRecorder.class);

    private final ApartmentReviewPendingService service;
    private final AiExecutionSavepoint savepoint;

    public void ended(Long apartmentId, Long studyId, Long fieldSessionId, Long memberId, Instant endedAt) {
        guarded("mark", fieldSessionId, memberId,
                () -> service.markPending(memberId, apartmentId, studyId, fieldSessionId, endedAt));
    }

    public void reopened(Long fieldSessionId, Long memberId) {
        guarded("void", fieldSessionId, memberId, () -> service.voidForReopen(fieldSessionId, memberId));
    }

    private void guarded(String action, Long fieldSessionId, Long memberId, Runnable record) {
        try {
            savepoint.run(record);
        } catch (RuntimeException exception) {
            log.warn("review pending {} failed. sessionId={}, memberId={}, cause={}",
                    action, fieldSessionId, memberId, exception.getClass().getSimpleName());
        }
    }
}
