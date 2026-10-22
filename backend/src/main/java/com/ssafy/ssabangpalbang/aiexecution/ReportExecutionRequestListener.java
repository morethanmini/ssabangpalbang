package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.fieldvisit.integration.ReportRequestedEvent;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Opens the report run inside the request transaction, so it commits with the request and
 * before the worker can see the report (Kafka is published after commit).
 */
@Component
@RequiredArgsConstructor
public class ReportExecutionRequestListener {

    private final EntityManager entityManager;
    private final AiExecutionRecorder recorder;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void requested(ReportRequestedEvent event) {
        // Flush outside the record savepoint: the commit would flush the same changes anyway,
        // and a flush inside the savepoint could be undone by a record rollback. After this the
        // record can read the report row (including a retry request) with plain SQL.
        entityManager.flush();
        recorder.reportRequested(event.studyId(), event.sessionId());
    }
}
