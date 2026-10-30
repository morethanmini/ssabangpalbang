package com.ssafy.ssabangpalbang.residenceevidence.service;

import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceFile;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;

/**
 * 파기 시각이 지난 증빙 원본을 저장소에서 지우고 {@code DESTROYED}로 표시한다(INF-007/221 B-16).
 *
 * <p>행마다 {@code FOR UPDATE SKIP LOCKED}로 잡고 게이트웨이 삭제가 끝날 때까지 잠금을 쥔다. 그래서 두 서버가 같은
 * 행을 동시에 처리하지 않는다. 업로드 키 → 최종 키 순으로 지우며, 없는 객체(404)는 지운 것으로 본다. 실패한 행은
 * 그대로 두고 다음 주기에 다시 고른다. 로그에는 fileId와 예외 클래스만 남긴다.
 */
@Service
public class ResidenceEvidenceDestructionService {

    private static final Logger log = LoggerFactory.getLogger(ResidenceEvidenceDestructionService.class);

    private final ResidenceEvidenceFileRepository repository;
    private final ResidenceEvidenceStorage storage;
    private final TransactionTemplate transaction;

    public ResidenceEvidenceDestructionService(
            ResidenceEvidenceFileRepository repository,
            ResidenceEvidenceStorage storage,
            PlatformTransactionManager transactionManager
    ) {
        this.repository = repository;
        this.storage = storage;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public DestructionResult runOnce(Instant now, int limit) {
        int destroyed = 0;
        int failed = 0;
        for (Long fileId : repository.findDestroyDueIds(now, limit)) {
            try {
                if (Boolean.TRUE.equals(transaction.execute(status -> destroy(fileId, now)))) {
                    destroyed++;
                }
            } catch (RuntimeException exception) {
                failed++;
                log.warn(
                        "[residence-evidence] 증빙 파기에 실패했습니다. 다음 주기에 다시 시도합니다. fileId={} type={}",
                        fileId,
                        exception.getClass().getSimpleName()
                );
            }
        }
        return new DestructionResult(destroyed, failed);
    }

    private boolean destroy(Long fileId, Instant now) {
        Optional<ResidenceEvidenceFile> due = repository.findDestroyDueByIdForUpdateSkipLocked(fileId, now);
        if (due.isEmpty()) {
            return false;
        }
        ResidenceEvidenceFile file = due.get();
        storage.delete(file.getUploadKey());
        if (file.getObjectKey() != null) {
            storage.delete(file.getObjectKey());
        }
        file.markDestroyed(now);
        return true;
    }

    public record DestructionResult(int destroyed, int failed) {
    }
}
