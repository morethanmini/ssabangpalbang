package com.ssafy.ssabangpalbang.identityverification.portone;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Metadata-only TEST channel lookup. Deliberately not a Spring bean or an HTTP authentication flow.
 * A successful lookup is not a verified member, verified name, residency badge or reusable token.
 * No identity details, raw provider body, reference or credentials are logged or included in errors.
 */
public final class PortOneTestIdentityVerificationProvider implements IdentityVerificationProvider {
    private static final String CODE = "PORTONE_V2_TEST";
    private static final String ORIGIN = "https://api.portone.io";
    private static final int MAX_BODY_BYTES = 65_536;
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,127}");
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final RestClient client;
    private final String storeId;
    private final String channelKey;

    public PortOneTestIdentityVerificationProvider(String storeId, String channelKey, String apiSecret) {
        this(httpBuilder(), storeId, channelKey, apiSecret);
    }

    PortOneTestIdentityVerificationProvider(RestClient.Builder builder, String storeId,
                                           String channelKey, String apiSecret) {
        if (builder == null || !identifier(storeId, "store-") || !identifier(channelKey, "channel-key-")
                || apiSecret == null || !apiSecret.matches("[\\x21-\\x7E]{20,5120}")) {
            throw new IllegalArgumentException("Invalid PortOne test configuration");
        }
        this.storeId = storeId;
        this.channelKey = channelKey;
        this.client = builder.clone().baseUrl(ORIGIN)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "PortOne " + apiSecret).build();
    }

    static RestClient.Builder httpBuilder() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory);
    }

    @Override
    public String code() { return CODE; }

    @Override
    public LookupResult lookup(String providerReference) {
        if (providerReference == null || !REFERENCE.matcher(providerReference).matches()) {
            throw new IllegalArgumentException("Invalid identity verification reference");
        }
        try {
            return client.get().uri("/identity-verifications/{id}?storeId={store}", providerReference, storeId)
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((request, response) -> {
                        // Spring's response.close() drains remaining bytes before closing. Close the
                        // stream FIRST on every branch so rejection cancels instead of draining.
                        try (var stream = response.getBody()) {
                            var contentTypes = response.getHeaders().get(HttpHeaders.CONTENT_TYPE);
                            if (response.getStatusCode().value() != 200 || contentTypes == null
                                    || contentTypes.size() != 1) return failed(providerReference);
                            MediaType contentType = response.getHeaders().getContentType();
                            if (contentType == null || !"application".equalsIgnoreCase(contentType.getType())
                                    || !"json".equalsIgnoreCase(contentType.getSubtype())
                                    || response.getHeaders().getContentLength() > MAX_BODY_BYTES) {
                                return failed(providerReference);
                            }
                            byte[] body = stream.readNBytes(MAX_BODY_BYTES + 1);
                            if (body.length > MAX_BODY_BYTES) return failed(providerReference);
                            return mapped(providerReference, JSON.readValue(body, Payload.class));
                        }
                    });
        } catch (RuntimeException ignored) {
            // Neither message nor cause escapes: both can contain headers, identity data or raw body.
            return failed(providerReference);
        }
    }

    private LookupResult mapped(String reference, Payload payload) {
        if (payload == null || !reference.equals(text(payload.id())) || !"V2".equals(text(payload.version()))
                || payload.channel() == null || !"TEST".equals(text(payload.channel().type()))
                || !channelKey.equals(text(payload.channel().key()))
                || !"INICIS_UNIFIED".equals(text(payload.channel().pgProvider()))) return failed(reference);
        String status = text(payload.status());
        if ("READY".equals(status)) return new LookupResult(CODE, reference, ProviderStatus.PENDING, null);
        if (!"VERIFIED".equals(status)) return failed(reference);
        String verified = text(payload.verifiedAt());
        String requested = text(payload.requestedAt());
        if (verified == null || requested == null) return failed(reference);
        Instant completedAt = Instant.parse(verified);
        if (completedAt.isBefore(Instant.parse(requested))) return failed(reference);
        return new LookupResult(CODE, reference, ProviderStatus.SUCCEEDED, completedAt);
    }

    private static boolean identifier(String value, String prefix) {
        return value != null && value.startsWith(prefix) && UUID.matcher(value.substring(prefix.length())).matches();
    }

    private static String text(JsonNode value) { return value != null && value.isTextual() ? value.textValue() : null; }

    private static LookupResult failed(String reference) { return new LookupResult(CODE, reference, ProviderStatus.FAILED, null); }

    @Override
    public String toString() { return "PortOneTestIdentityVerificationProvider{mode=TEST}"; }

    // Unknown customer/PG data is skipped, not materialized into the metadata model.
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Payload(JsonNode status, JsonNode id, Channel channel, JsonNode version,
                           JsonNode verifiedAt, JsonNode requestedAt) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Channel(JsonNode type, JsonNode key, JsonNode pgProvider) { }
}
