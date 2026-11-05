package com.ssafy.ssabangpalbang.locationledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Set;

/**
 * 위치정보 이용 기록 원장 설정(BE-032).
 *
 * <p>원장 기록 자체를 끄는 설정은 두지 않는다. 보존 기간은 미정(Q9)이며 기본 180일은 144(사업자 지위) 결과 전 잠정값이다.
 * 파기 스케줄러는 기본 꺼짐이다. 검증 오류 메시지에는 키 이름만 넣고 관리자 ID 같은 값은 넣지 않는다.
 */
@ConfigurationProperties(prefix = "ssabangpalbang.location-ledger")
public record LocationLedgerProperties(
        @DefaultValue("180") int retentionDays,
        Set<Long> viewerAdminIds,
        @DefaultValue("30") int startFingerprintRetentionDays,
        @DefaultValue Purge purge
) {

    private static final String PREFIX = "ssabangpalbang.location-ledger.";

    public LocationLedgerProperties {
        if (retentionDays < 1 || retentionDays > 3650) {
            throw new IllegalArgumentException(PREFIX + "retention-days must be between 1 and 3650");
        }
        if (startFingerprintRetentionDays < 1 || startFingerprintRetentionDays > 3650) {
            throw new IllegalArgumentException(
                    PREFIX + "start-fingerprint-retention-days must be between 1 and 3650"
            );
        }
        viewerAdminIds = viewerAdminIds == null ? Set.of() : Set.copyOf(viewerAdminIds);
    }

    /** 지정 목록이 비어 있으면 아무도 열람할 수 없다. */
    public boolean isViewer(Long adminId) {
        return adminId != null && viewerAdminIds.contains(adminId);
    }

    public record Purge(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("0 30 * * * *") String cron,
            @DefaultValue("1000") int batchSize
    ) {

        public Purge {
            if (batchSize < 1 || batchSize > 5000) {
                throw new IllegalArgumentException(PREFIX + "purge.batch-size must be between 1 and 5000");
            }
        }
    }
}
