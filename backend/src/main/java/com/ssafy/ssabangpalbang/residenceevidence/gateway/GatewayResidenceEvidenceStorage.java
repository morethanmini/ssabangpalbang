package com.ssafy.ssabangpalbang.residenceevidence.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceConfiguration;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 기존 미디어 게이트웨이의 4개 엔드포인트를 purpose {@code RESIDENCE_EVIDENCE}와 전용 토큰으로 부른다
 * (contracts/residence-evidence-storage-v1.md). BM 사진 어댑터(GatewayBmPhotoStorage)와 같은 방식으로 응답을
 * 검증하지만, 바이트 read/store는 없다.
 *
 * <p>로그에는 위반 규칙 이름과 예외 클래스만 남긴다. URL·키·헤더 값·토큰은 남기지 않는다.
 */
@Component
public class GatewayResidenceEvidenceStorage implements ResidenceEvidenceStorage {

    public static final String PURPOSE = "RESIDENCE_EVIDENCE";
    public static final String KEY_PREFIX = "residence-evidence/";

    private static final Logger log = LoggerFactory.getLogger(GatewayResidenceEvidenceStorage.class);
    private static final int MAX_KEY_LENGTH = 500;
    private static final int MAX_HEADERS = 8;
    private static final int MAX_HEADER_VALUE_LENGTH = 500;

    private final ResidenceEvidenceProperties properties;
    private final ObjectProvider<RestClient> clients;
    private final Clock clock;

    public GatewayResidenceEvidenceStorage(
            ResidenceEvidenceProperties properties,
            @Qualifier(ResidenceEvidenceConfiguration.REST_CLIENT) ObjectProvider<RestClient> clients,
            Clock clock
    ) {
        this.properties = properties;
        this.clients = clients;
        this.clock = clock;
    }

    @Override
    public PreparedUpload prepareUpload(String contentType, long sizeBytes) {
        JsonNode node = post("/media/upload-url", Map.of(
                "fileUsage", PURPOSE,
                "contentType", contentType,
                "sizeBytes", sizeBytes
        ));
        requirePurpose(node);
        String uploadKey = node.path("uploadKey").asText(node.path("s3Key").asText());
        requireKey(uploadKey);
        if (!"PUT".equals(node.path("method").asText())) {
            throw violation("upload-method");
        }
        if (node.path("expectedSizeBytes").asLong(-1) != sizeBytes) {
            throw violation("upload-size");
        }
        String uploadUrl = node.path("uploadUrl").asText();
        requireStorageUrl(uploadUrl);
        Map<String, String> headers = requiredHeaders(node.path("requiredHeaders"), contentType);
        Instant expiresAt = expiresWithin(node.path("expiresAt").asText(), properties.uploadUrlMaxTtl());
        return new PreparedUpload(uploadKey, uploadUrl, "PUT", headers, expiresAt);
    }

    @Override
    public StoredObject verify(String uploadKey, String contentType, long sizeBytes) {
        requireKey(uploadKey);
        JsonNode node = post("/media/upload/verify", Map.of(
                "fileUsage", PURPOSE,
                "uploadKey", uploadKey,
                "s3Key", uploadKey,
                "expectedContentType", contentType,
                "expectedSizeBytes", sizeBytes
        ));
        requirePurpose(node);
        String finalKey = node.path("s3Key").asText();
        requireKey(finalKey);
        // 최종 키가 아직 서명 PUT으로 덮어쓸 수 있는 업로드 키와 같으면 안 된다.
        if (finalKey.equals(uploadKey)) {
            throw violation("final-key-equals-upload-key");
        }
        if (!node.path("verified").asBoolean(false)
                || !contentType.equals(node.path("contentType").asText())
                || node.path("sizeBytes").asLong(-1) != sizeBytes) {
            throw violation("verify-mismatch");
        }
        String etag = node.path("etag").asText();
        if (etag.isBlank() || etag.length() > 200) {
            throw violation("verify-etag");
        }
        return new StoredObject(finalKey, contentType, sizeBytes, etag);
    }

    @Override
    public ViewUrl viewUrl(String objectKey) {
        requireKey(objectKey);
        JsonNode node = post("/media/download-url", Map.of(
                "fileUsage", PURPOSE,
                "s3Key", objectKey
        ));
        requirePurpose(node);
        if (!objectKey.equals(node.path("s3Key").asText())) {
            throw violation("key-mismatch");
        }
        String url = node.path("downloadUrl").asText();
        requireStorageUrl(url);
        Instant expiresAt = expiresWithin(node.path("expiresAt").asText(), properties.viewUrlMaxTtl());
        return new ViewUrl(url, expiresAt);
    }

    @Override
    public void delete(String key) {
        requireKey(key);
        JsonNode node = send("/media/delete", Map.of(
                "fileUsage", PURPOSE,
                "s3Key", key
        ), true);
        if (node == null) {
            // 이미 없는 객체는 지운 것으로 본다(덤프 복원 뒤 재파기 포함).
            return;
        }
        requirePurpose(node);
        if (!key.equals(node.path("s3Key").asText()) || !node.path("deleted").asBoolean(false)) {
            throw violation("delete-not-confirmed");
        }
    }

    private JsonNode post(String path, Object body) {
        return send(path, body, false);
    }

    /** {@code notFoundIsAbsent}이면 404를 null로 돌려준다(delete 전용). 그 밖의 오류는 모두 UNAVAILABLE이다. */
    private JsonNode send(String path, Object body, boolean notFoundIsAbsent) {
        if (!properties.enabled()) {
            throw unavailable();
        }
        RestClient client = clients.getIfAvailable();
        if (client == null) {
            throw unavailable();
        }
        try {
            JsonNode node = client.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            if (node == null || !node.isObject()) {
                throw violation("response-not-object");
            }
            return node;
        } catch (BusinessException exception) {
            throw exception;
        } catch (RestClientResponseException exception) {
            if (notFoundIsAbsent && exception.getStatusCode().value() == 404) {
                return null;
            }
            log.warn(
                    "[residence-evidence] 게이트웨이 요청이 실패했습니다. status={}",
                    exception.getStatusCode().value()
            );
            throw unavailable();
        } catch (RuntimeException exception) {
            log.warn(
                    "[residence-evidence] 게이트웨이 요청이 실패했습니다. type={}",
                    exception.getClass().getSimpleName()
            );
            throw unavailable();
        }
    }

    private Map<String, String> requiredHeaders(JsonNode node, String contentType) {
        if (!node.isObject() || node.size() > MAX_HEADERS) {
            throw violation("upload-headers");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        boolean hasContentType = false;
        for (Map.Entry<String, JsonNode> field : node.properties()) {
            String name = field.getKey();
            JsonNode value = field.getValue();
            if (name == null || !value.isTextual()) {
                throw violation("upload-headers");
            }
            String lower = name.toLowerCase(Locale.ROOT);
            String text = value.asText();
            if (!allowedHeader(lower)
                    || !seen.add(lower)
                    || text.length() > MAX_HEADER_VALUE_LENGTH
                    || text.indexOf('\r') >= 0
                    || text.indexOf('\n') >= 0) {
                throw violation("upload-headers");
            }
            if (lower.equals("content-type")) {
                if (!contentType.equals(text)) {
                    throw violation("upload-headers");
                }
                hasContentType = true;
            }
            headers.put(name, text);
        }
        if (!hasContentType) {
            throw violation("upload-headers");
        }
        return headers;
    }

    private static boolean allowedHeader(String lowerName) {
        return lowerName.equals("content-type")
                || lowerName.equals("content-md5")
                || lowerName.matches("x-amz-checksum-[a-z0-9-]+")
                || lowerName.matches("x-amz-server-side-encryption(-[a-z0-9-]+)?");
    }

    private Instant expiresWithin(String value, Duration maxTtl) {
        Instant expiresAt;
        try {
            expiresAt = Instant.parse(value);
        } catch (RuntimeException exception) {
            throw violation("expires-format");
        }
        Instant now = clock.instant();
        if (!expiresAt.isAfter(now)) {
            throw violation("expires-past");
        }
        if (expiresAt.isAfter(now.plus(maxTtl))) {
            throw violation("expires-too-long");
        }
        return expiresAt;
    }

    private void requireStorageUrl(String value) {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || host == null
                    || uri.getRawUserInfo() != null
                    || uri.getFragment() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || host.indexOf(':') >= 0
                    || host.matches("[0-9.]+")
                    || !properties.storageHosts().contains(host.toLowerCase(Locale.ROOT))) {
                throw violation("storage-url");
            }
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw violation("storage-url");
        }
    }

    private static void requirePurpose(JsonNode node) {
        if (!PURPOSE.equals(node.path("fileUsage").asText())) {
            throw violation("purpose-mismatch");
        }
    }

    private static void requireKey(String key) {
        if (key == null
                || !key.startsWith(KEY_PREFIX)
                || key.length() <= KEY_PREFIX.length()
                || key.length() > MAX_KEY_LENGTH
                || key.contains("..")
                || key.codePoints().anyMatch(c -> c < 32 || c == 127)) {
            throw violation("key-invalid");
        }
    }

    private static BusinessException violation(String rule) {
        log.warn("[residence-evidence] 게이트웨이 응답이 계약과 다릅니다. rule={}", rule);
        return unavailable();
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE);
    }
}
