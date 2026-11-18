package com.ssafy.ssabangpalbang.residenceevidence.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 거주 증빙 저장·열람·파기 설정(INF-007/221). 기본값은 꺼짐이고 운영 Compose에는 키를 두지 않는다.
 *
 * <p>검증 오류 메시지에는 설정 키 이름만 넣는다. 토큰·URL·호스트 값은 출력하지 않는다.
 */
@ConfigurationProperties(prefix = "ssabangpalbang.residence-evidence")
public record ResidenceEvidenceProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue Gateway gateway,
        Set<String> storageHosts,
        Set<Long> reviewerAdminIds,
        @DefaultValue("5m") Duration viewUrlMaxTtl,
        @DefaultValue("15m") Duration uploadUrlMaxTtl,
        @DefaultValue("24h") Duration abandonedUploadGrace,
        @DefaultValue("30d") Duration retentionAfterDecision,
        @DefaultValue({"image/jpeg", "image/png"}) List<String> allowedContentTypes,
        @DefaultValue("10485760") long maxSizeBytes,
        @DefaultValue Destruction destruction
) {

    /** PM-010:39 확정 상한. 설정으로 늘릴 수 없다. */
    public static final Duration VIEW_URL_TTL_CEILING = Duration.ofMinutes(5);

    private static final String PREFIX = "ssabangpalbang.residence-evidence.";

    public ResidenceEvidenceProperties {
        storageHosts = normalizeHosts(storageHosts);
        reviewerAdminIds = reviewerAdminIds == null ? Set.of() : Set.copyOf(reviewerAdminIds);
        allowedContentTypes = allowedContentTypes == null
                ? List.of()
                : allowedContentTypes.stream()
                        .map(type -> type.trim().toLowerCase(Locale.ROOT))
                        .filter(type -> !type.isEmpty())
                        .distinct()
                        .toList();
        positive(viewUrlMaxTtl, "view-url-max-ttl");
        if (viewUrlMaxTtl.compareTo(VIEW_URL_TTL_CEILING) > 0) {
            throw new IllegalArgumentException(PREFIX + "view-url-max-ttl must not exceed 5m (PM-010)");
        }
        positive(uploadUrlMaxTtl, "upload-url-max-ttl");
        positive(abandonedUploadGrace, "abandoned-upload-grace");
        positive(retentionAfterDecision, "retention-after-decision");
        if (allowedContentTypes.isEmpty()) {
            throw new IllegalArgumentException(PREFIX + "allowed-content-types must not be empty");
        }
        if (maxSizeBytes <= 0) {
            throw new IllegalArgumentException(PREFIX + "max-size-bytes must be positive");
        }
        if (enabled) {
            if (isBlank(gateway.baseUrl())) {
                throw required("gateway.base-url");
            }
            if (isBlank(gateway.token())) {
                throw required("gateway.token");
            }
            if (storageHosts.isEmpty()) {
                throw required("storage-hosts");
            }
            // 켜져 있는데 파기가 꺼지면 30일 보존·탈퇴 파기 약속을 지킬 수 없다.
            if (!destruction.enabled()) {
                throw new IllegalArgumentException(
                        PREFIX + "destruction.enabled must be true when " + PREFIX + "enabled is true"
                );
            }
        }
    }

    public boolean isReviewer(Long adminId) {
        return adminId != null && reviewerAdminIds.contains(adminId);
    }

    public boolean allowsContentType(String contentType) {
        return contentType != null && allowedContentTypes.contains(contentType.trim().toLowerCase(Locale.ROOT));
    }

    public record Gateway(
            @DefaultValue("") String baseUrl,
            @DefaultValue("") String token,
            @DefaultValue("3s") Duration connectTimeout,
            @DefaultValue("10s") Duration readTimeout
    ) {

        public Gateway {
            positive(connectTimeout, "gateway.connect-timeout");
            positive(readTimeout, "gateway.read-timeout");
        }

        /** 토큰이 로그·예외에 섞이지 않게 값을 가린다. */
        @Override
        public String toString() {
            return "Gateway[baseUrl=" + (isBlank(baseUrl) ? "unset" : "set")
                    + ", token=" + (isBlank(token) ? "unset" : "set")
                    + ", connectTimeout=" + connectTimeout
                    + ", readTimeout=" + readTimeout + "]";
        }
    }

    public record Destruction(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("10m") Duration pollInterval,
            @DefaultValue("100") int batchSize
    ) {

        public Destruction {
            positive(pollInterval, "destruction.poll-interval");
            if (batchSize < 1 || batchSize > 100) {
                throw new IllegalArgumentException(PREFIX + "destruction.batch-size must be between 1 and 100");
            }
        }
    }

    private static Set<String> normalizeHosts(Set<String> hosts) {
        if (hosts == null) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String host : hosts) {
            if (host == null || host.isBlank()) {
                continue;
            }
            String value = host.trim().toLowerCase(Locale.ROOT);
            // 호스트 이름만 받는다. 스킴·경로·포트·사용자 정보가 섞이면 허용 판단이 흐려진다.
            if (!value.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")) {
                throw new IllegalArgumentException(PREFIX + "storage-hosts must contain host names only");
            }
            normalized.add(value);
        }
        return Set.copyOf(normalized);
    }

    private static void positive(Duration value, String key) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(PREFIX + key + " must be positive");
        }
    }

    private static IllegalArgumentException required(String key) {
        return new IllegalArgumentException(PREFIX + key + " is required when " + PREFIX + "enabled is true");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
