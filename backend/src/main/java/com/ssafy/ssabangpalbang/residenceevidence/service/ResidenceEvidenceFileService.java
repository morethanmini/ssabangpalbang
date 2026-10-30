package com.ssafy.ssabangpalbang.residenceevidence.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.domain.DestroyReason;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceFile;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceStatus;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.PreparedUpload;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.StoredObject;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 218(거주 인증 제출·심사)이 부르는 증빙 파일 API(INF-007/221 Contracts B-5). 앱 REST·상태기계는 218이 만든다.
 *
 * <p>게이트웨이 호출은 DB 트랜잭션 밖에서 하고, 행 변경만 짧은 트랜잭션으로 묶는다. 기능이 꺼져 있으면 모든 메서드가
 * {@code RESIDENCE_EVIDENCE_UNAVAILABLE}(503)이다.
 */
@Service
public class ResidenceEvidenceFileService {

    private static final Logger log = LoggerFactory.getLogger(ResidenceEvidenceFileService.class);

    private final ResidenceEvidenceProperties properties;
    private final ResidenceEvidenceStorage storage;
    private final ResidenceEvidenceFileRepository repository;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public ResidenceEvidenceFileService(
            ResidenceEvidenceProperties properties,
            ResidenceEvidenceStorage storage,
            ResidenceEvidenceFileRepository repository,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.properties = properties;
        this.storage = storage;
        this.repository = repository;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** B-11. 업로드 예약: PENDING 행과 서명 PUT. 확인되지 않으면 업로드 만료 + 유예 뒤 파기된다. */
    public UploadGrant reserveUpload(long memberId, String contentType, long sizeBytes) {
        requireEnabled();
        if (!properties.allowsContentType(contentType) || sizeBytes <= 0 || sizeBytes > properties.maxSizeBytes()) {
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_FILE_INVALID);
        }
        String normalizedType = contentType.trim().toLowerCase(Locale.ROOT);
        PreparedUpload upload = storage.prepareUpload(normalizedType, sizeBytes);
        ResidenceEvidenceFile saved = transaction.execute(status -> repository.save(ResidenceEvidenceFile.reserve(
                memberId,
                upload.uploadKey(),
                normalizedType,
                sizeBytes,
                upload.expiresAt(),
                upload.expiresAt().plus(properties.abandonedUploadGrace())
        )));
        return new UploadGrant(
                saved.getId(),
                upload.uploadUrl(),
                upload.method(),
                upload.requiredHeaders(),
                upload.expiresAt()
        );
    }

    /** B-12. 업로드 확인. 이미 STORED면 그대로 돌려준다(멱등). */
    public long confirmUpload(long memberId, long fileId) {
        requireEnabled();
        Instant now = clock.instant();
        ResidenceEvidenceFile file = repository.findById(fileId)
                .filter(found -> found.isOwnedBy(memberId))
                .orElseThrow(ResidenceEvidenceFileService::notFound);
        if (file.isStored()) {
            return file.getId();
        }
        if (file.isDestroyed()) {
            throw notFound();
        }
        if (!file.getUploadExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UPLOAD_EXPIRED);
        }
        if (file.isDestroyDue(now)) {
            throw notFound();
        }
        StoredObject stored = storage.verify(file.getUploadKey(), file.getContentType(), file.getSizeBytes());
        Boolean kept = transaction.execute(status -> {
            ResidenceEvidenceFile locked = repository.findByIdForUpdate(fileId).orElseThrow(
                    ResidenceEvidenceFileService::notFound);
            if (locked.isDestroyed()) {
                return false;
            }
            locked.markStored(stored.key(), stored.etag());
            return true;
        });
        if (!Boolean.TRUE.equals(kept)) {
            // verify와 파기 작업이 겹쳤다. 방금 만든 최종 객체를 남기지 않는다.
            deleteQuietly(fileId, stored.key());
            throw notFound();
        }
        return fileId;
    }

    /**
     * B-13. 심사 확정: 파기 시각을 {@code min(기존, decidedAt + 30일)}로 당긴다. STORED 뒤에만 부를 수 있다
     * (PENDING이면 {@link IllegalStateException}). DESTROYED면 변화 없음.
     */
    public void scheduleRetention(long fileId, Instant decidedAt) {
        Objects.requireNonNull(decidedAt);
        requireEnabled();
        Instant destroyAfter = decidedAt.plus(properties.retentionAfterDecision());
        transaction.executeWithoutResult(status -> {
            ResidenceEvidenceFile file = repository.findByIdForUpdate(fileId)
                    .orElseThrow(ResidenceEvidenceFileService::notFound);
            // 심사 확정은 업로드 확인(STORED) 뒤에만 온다. PENDING에서 받으면 확인 때 업로드 방치 예약과 함께
            // 보존 예약이 지워져 원본이 기한 없이 남으므로 거부한다(218 호출 순서 계약).
            if (file.getStatus() == ResidenceEvidenceStatus.PENDING) {
                throw new IllegalStateException("scheduleRetention requires a STORED residence evidence file");
            }
            file.scheduleDestroy(destroyAfter, DestroyReason.RETENTION_EXPIRED);
        });
    }

    /** B-14. 신청 취소 등: 파기 시각을 {@code min(기존, 지금)}으로 당긴다. */
    public void destroySoon(long fileId, DestroyReason reason) {
        Objects.requireNonNull(reason);
        requireEnabled();
        schedule(fileId, clock.instant(), reason);
    }

    private void schedule(long fileId, Instant destroyAfter, DestroyReason reason) {
        transaction.executeWithoutResult(status -> repository.findByIdForUpdate(fileId)
                .orElseThrow(ResidenceEvidenceFileService::notFound)
                .scheduleDestroy(destroyAfter, reason));
    }

    private void deleteQuietly(long fileId, String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException exception) {
            log.warn(
                    "[residence-evidence] 확인 중 파기된 증빙의 최종 객체를 지우지 못했습니다. fileId={} type={}",
                    fileId,
                    exception.getClass().getSimpleName()
            );
        }
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE);
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_NOT_FOUND);
    }

    /** 앱이 원본을 직접 PUT할 정보. {@code toString()}은 URL·헤더 값을 가린다. */
    public record UploadGrant(
            long fileId,
            String uploadUrl,
            String method,
            Map<String, String> requiredHeaders,
            Instant expiresAt
    ) {

        public UploadGrant {
            requiredHeaders = Map.copyOf(requiredHeaders);
        }

        @Override
        public String toString() {
            return "UploadGrant[fileId=" + fileId + ", redacted, expiresAt=" + expiresAt + "]";
        }
    }
}
