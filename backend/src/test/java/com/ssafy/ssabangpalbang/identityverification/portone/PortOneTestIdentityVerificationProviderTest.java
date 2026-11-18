package com.ssafy.ssabangpalbang.identityverification.portone;

import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationAttempt;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.ProviderStatus;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PortOneTestIdentityVerificationProviderTest {
    private static final String STORE = "store-00000000-0000-0000-0000-000000000001";
    private static final String CHANNEL = "channel-key-00000000-0000-0000-0000-000000000002";
    private static final String SECRET = "synthetic-not-a-real-portone-secret";
    private static final String REFERENCE = "synthetic_identity_123";
    private static final String URL = "https://api.portone.io/identity-verifications/synthetic_identity_123?storeId=" + STORE;
    private static final Instant CREATED = Instant.parse("2026-11-05T00:00:00Z");
    private static final Instant COMPLETED = Instant.parse("2026-11-05T00:01:00Z");
    private static final Instant EXPIRES = Instant.parse("2026-11-05T00:10:00Z");
    private MockRestServiceServer server;
    private PortOneTestIdentityVerificationProvider provider;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new PortOneTestIdentityVerificationProvider(builder, STORE, CHANNEL, SECRET);
    }

    @AfterEach
    void verifyExpectedRequests() { server.verify(); }

    @Test
    void verifiedTestLookupUsesAuthenticatedFixedOriginAndReturnsOnlyMetadata() {
        expectGet().andRespond(withSuccess(payload("VERIFIED"), MediaType.APPLICATION_JSON));
        var result = provider.lookup(REFERENCE);
        assertThat(result.providerCode()).isEqualTo("PORTONE_V2_TEST");
        assertThat(result.providerReference()).isEqualTo(REFERENCE);
        assertThat(result.status()).isEqualTo(ProviderStatus.SUCCEEDED);
        assertThat(result.completedAt()).isEqualTo(COMPLETED);
        assertThat(result.toString()).doesNotContain(REFERENCE, SECRET, "synthetic-private-name", "synthetic-private-ci");
        assertThat(provider.toString()).doesNotContain(SECRET, STORE, CHANNEL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"READY", "FAILED"})
    void pendingAndFailureNeverBecomeSuccessful(String status) {
        expectGet().andRespond(withSuccess(payload(status), MediaType.APPLICATION_JSON));
        var result = provider.lookup(REFERENCE);
        assertThat(result.status()).isEqualTo(status.equals("READY") ? ProviderStatus.PENDING : ProviderStatus.FAILED);
        assertThat(result.completedAt()).isNull();
    }

    @ParameterizedTest
    @MethodSource("untrustedSuccessBodies")
    void inconsistentOrAmbiguousProviderDataNeverBecomesSuccessful(String body) {
        expectGet().andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        var result = provider.lookup(REFERENCE);
        assertThat(result.status()).isEqualTo(ProviderStatus.FAILED);
        assertThat(result.completedAt()).isNull();
        assertThat(result.toString()).doesNotContain(body, SECRET);
    }

    static Stream<String> untrustedSuccessBodies() {
        String valid = payload("VERIFIED");
        return Stream.of("null", "[]", "{}", "broken-json",
                valid.replace(REFERENCE, "another_identity"),
                valid.replace("\"TEST\"", "\"LIVE\""),
                valid.replace(CHANNEL, "channel-key-00000000-0000-0000-0000-000000000003"),
                valid.replace("\"key\": \"" + CHANNEL + "\",", ""),
                valid.replace("\"V2\"", "\"V1\""),
                valid.replace("\"version\": \"V2\",", ""),
                valid.replace("\"INICIS_UNIFIED\"", "\"KCP_V2\""),
                valid.replace("\"verifiedAt\": \"2026-11-05T00:01:00Z\"", "\"verifiedAt\": null"),
                valid.replace("\"verifiedAt\": \"2026-11-05T00:01:00Z\"", "\"verifiedAt\": 123"),
                valid.replace("\"2026-11-05T00:01:00Z\"", "\"not-an-instant\""),
                valid.replace("\"requestedAt\": \"2026-11-05T00:00:00Z\"", "\"requestedAt\": \"2026-11-05T00:02:00Z\""),
                valid.replace("\"status\": \"VERIFIED\"", "\"status\": \"UNKNOWN\""),
                valid.replace("\"type\": \"TEST\"", "\"type\": true"),
                valid.replace("\"status\": \"VERIFIED\"", "\"status\":\"READY\",\"status\":\"VERIFIED\""),
                valid.replace("\"type\": \"TEST\"", "\"type\":\"LIVE\",\"type\":\"TEST\""),
                valid + " {}");
    }

    @ParameterizedTest
    @ValueSource(ints = {204, 301, 302, 400, 401, 403, 404, 429, 500, 503})
    void non200ResponsesAreNotParsedOrRetried(int status) {
        expectGet().andRespond(withStatus(HttpStatus.valueOf(status))
                .body(payload("VERIFIED")).contentType(MediaType.APPLICATION_JSON));
        assertThat(provider.lookup(REFERENCE).status()).isEqualTo(ProviderStatus.FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "text/plain", "application/problem+json"})
    void unexpectedMediaTypeCannotSmuggleSuccess(String contentType) {
        expectGet().andRespond(withSuccess(payload("VERIFIED"), MediaType.parseMediaType(contentType)));
        assertThat(provider.lookup(REFERENCE).status()).isEqualTo(ProviderStatus.FAILED);
    }

    @Test
    void missingContentTypeCannotSmuggleSuccess() {
        expectGet().andRespond(withStatus(HttpStatus.OK).body(payload("VERIFIED")));
        assertThat(provider.lookup(REFERENCE).status()).isEqualTo(ProviderStatus.FAILED);
    }

    @ParameterizedTest
    @CsvSource({"application/json,text/html", "text/html,application/json"})
    void conflictingRepeatedContentTypeFieldsCannotSmuggleSuccess(String first, String second) {
        expectGet().andRespond(withStatus(HttpStatus.OK).body(payload("VERIFIED"))
                .header(HttpHeaders.CONTENT_TYPE, first, second));
        assertThat(provider.lookup(REFERENCE).status()).isEqualTo(ProviderStatus.FAILED);
    }

    @ParameterizedTest
    // A 1MB remainder can fit entirely in Windows loopback buffers before the reset is visible.
    // Keep the declared oversized response larger than those buffers, without overrunning it.
    @CsvSource({"500,application/json,0", "200,text/html,0", "200,application/json,33554432", "200,application/json,0"})
    void rejectedResponseCancelsBodyInsteadOfDrainingStalledRemainder(int status, String type, long declaredLength) throws Exception {
        var started = new CountDownLatch(1);
        var releaseTail = new CountDownLatch(1);
        var cancellationObserved = new CountDownLatch(1);
        var origin = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        origin.createContext("/body", exchange -> {
            try {
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, type);
                exchange.sendResponseHeaders(status, declaredLength);
                var output = exchange.getResponseBody();
                started.countDown();
                try {
                    output.write(new byte[65_537]);
                    output.flush();
                    releaseTail.await(12, TimeUnit.SECONDS);
                    // Stay below a declared length: a server-side size error is not cancellation.
                    int remaining = declaredLength > 0 ? (int) declaredLength - 65_538 : 8 * 1024 * 1024;
                    byte[] chunk = new byte[8192];
                    while (remaining > 0) {
                        int count = Math.min(chunk.length, remaining);
                        output.write(chunk, 0, count);
                        output.flush();
                        remaining -= count;
                    }
                } catch (IOException cancelled) {
                    cancellationObserved.countDown();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            } catch (IOException setupFailure) {
                // A failure before a response was started must not satisfy the test.
            } finally { exchange.close(); }
        });
        origin.start();
        var executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "portone-test-body-cancellation");
            thread.setDaemon(true);
            return thread;
        });
        var realBuilder = PortOneTestIdentityVerificationProvider.httpBuilder()
                .requestInterceptor((request, body, execution) -> execution.execute(new HttpRequestWrapper(request) {
                    @Override public URI getURI() { return URI.create("http://127.0.0.1:" + origin.getAddress().getPort() + "/body"); }
                }, body));
        var realProvider = new PortOneTestIdentityVerificationProvider(realBuilder, STORE, CHANNEL, SECRET);
        var lookup = executor.submit(() -> realProvider.lookup(REFERENCE));
        try {
            assertThat(started.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(lookup.get(3, TimeUnit.SECONDS).status()).isEqualTo(ProviderStatus.FAILED);
            releaseTail.countDown();
            assertThat(cancellationObserved.await(3, TimeUnit.SECONDS)).isTrue();
        } finally {
            releaseTail.countDown();
            lookup.cancel(true);
            origin.stop(0);
            executor.shutdownNow();
        }
    }

    @Test
    void responseAtByteLimitStillParsesWithoutRetainingUnusedFields() {
        expectGet().andRespond(withSuccess(paddedPayload(65_536), MediaType.APPLICATION_JSON));
        assertThat(provider.lookup(REFERENCE).status()).isEqualTo(ProviderStatus.SUCCEEDED);
    }

    @Test
    void responseAboveLimitCannotUseMisleadingContentLength() {
        expectGet().andRespond(withSuccess(paddedPayload(65_537), MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_LENGTH, "1"));
        assertThat(provider.lookup(REFERENCE).status()).isEqualTo(ProviderStatus.FAILED);
    }

    @Test
    void networkTimeoutWithSensitiveMessageDoesNotEscapeOrRetry() {
        expectGet().andRespond(withException(new SocketTimeoutException(SECRET + REFERENCE)));
        var result = provider.lookup(REFERENCE);
        assertThat(result.status()).isEqualTo(ProviderStatus.FAILED);
        assertThat(result.toString()).doesNotContain(SECRET, REFERENCE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "https://elsewhere.example/key", "../other", "id?storeId=other", "a/b", "a%2Fb", "a\r\nInjected: yes"})
    void unsafeReferencesAreRejectedBeforeAnyNetworkRequest(String reference) {
        assertThatIllegalArgumentException().isThrownBy(() -> provider.lookup(reference))
                .withMessage("Invalid identity verification reference").withNoCause();
    }

    @Test
    void overlongReferenceIsRejectedBeforeAnyNetworkRequest() {
        assertThatIllegalArgumentException().isThrownBy(() -> provider.lookup("x".repeat(129)))
                .withMessage("Invalid identity verification reference");
    }

    @ParameterizedTest
    @MethodSource("invalidConfigurations")
    void unsafeConfigurationCannotCreateClientOrLeakSecret(String store, String channel, String secret) {
        assertThatIllegalArgumentException().isThrownBy(
                        () -> new PortOneTestIdentityVerificationProvider(RestClient.builder(), store, channel, secret))
                .withMessage("Invalid PortOne test configuration").withNoCause();
    }

    static Stream<Arguments> invalidConfigurations() {
        return Stream.of(Arguments.of(null, CHANNEL, SECRET), Arguments.of(STORE, null, SECRET),
                Arguments.of(" ", CHANNEL, SECRET), Arguments.of(STORE, CHANNEL, null),
                Arguments.of("https://elsewhere.example", CHANNEL, SECRET),
                Arguments.of(STORE, CHANNEL + "?storeId=other", SECRET),
                Arguments.of(STORE, CHANNEL, SECRET + "\r\n"), Arguments.of(STORE, CHANNEL, "short"),
                Arguments.of(STORE, CHANNEL, "x".repeat(5121)));
    }

    @Test
    void testLookupStillNeedsMatchingMemberAndUnexpiredAttemptAndCannotReplay() {
        var attempt = IdentityVerificationAttempt.pending(UUID.randomUUID(), 7, provider.code(), REFERENCE, CREATED, EXPIRES);
        assertThat(attempt.verify(8, provider, COMPLETED.plusSeconds(1))).isFalse();
        expectGet().andRespond(withSuccess(payload("VERIFIED"), MediaType.APPLICATION_JSON));
        assertThat(attempt.verify(7, provider, COMPLETED.plusSeconds(1))).isTrue();
        assertThat(attempt.verify(7, provider, COMPLETED.plusSeconds(2))).isFalse();
        assertThat(attempt.verifiedAt()).contains(COMPLETED);
    }

    @Test
    void expiredAttemptDoesNotQueryProvider() {
        var attempt = IdentityVerificationAttempt.pending(UUID.randomUUID(), 7, provider.code(), REFERENCE, CREATED, EXPIRES);
        assertThat(attempt.verify(7, provider, EXPIRES)).isFalse();
        assertThat(attempt.status()).isEqualTo(IdentityVerificationAttempt.Status.EXPIRED);
    }

    @Test
    void transportDoesNotFollowRedirectAndForwardAuthorization() throws IOException {
        var sinkHits = new AtomicInteger();
        var sink = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var origin = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        sink.createContext("/sink", exchange -> { sinkHits.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close(); });
        origin.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + sink.getAddress().getPort() + "/sink");
            exchange.sendResponseHeaders(302, -1); exchange.close();
        });
        sink.start(); origin.start();
        try {
            Integer status = PortOneTestIdentityVerificationProvider.httpBuilder().build().get()
                    .uri("http://127.0.0.1:" + origin.getAddress().getPort() + "/redirect")
                    .header(HttpHeaders.AUTHORIZATION, "PortOne " + SECRET)
                    .exchange((request, response) -> response.getStatusCode().value());
            assertThat(status).isEqualTo(302);
            assertThat(sinkHits).hasValue(0);
        } finally { origin.stop(0); sink.stop(0); }
    }

    private org.springframework.test.web.client.ResponseActions expectGet() {
        return server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "PortOne " + SECRET));
    }

    private static String paddedPayload(int byteCount) {
        String body = payload("VERIFIED").stripTrailing();
        String prefix = body.substring(0, body.length() - 1) + ",\"unused\":\"";
        String suffix = "\"}";
        return prefix + "x".repeat(byteCount - prefix.getBytes(StandardCharsets.UTF_8).length - suffix.length()) + suffix;
    }

    private static String payload(String status) {
        return """
                {
                  "status": "%s",
                  "id": "%s",
                  "channel": {"type": "TEST", "key": "%s", "pgProvider": "INICIS_UNIFIED", "pgMerchantId": "synthetic-mid"},
                  "version": "V2",
                  "requestedCustomer": {"id":"synthetic-customer","name":"synthetic-private-name","phoneNumber":"synthetic-private-phone"},
                  "verifiedCustomer": {"name":"synthetic-private-name","ci":"synthetic-private-ci","phoneNumber":"synthetic-private-phone"},
                  "requestedAt": "2026-11-05T00:00:00Z",
                  "updatedAt": "2026-11-05T00:01:00Z",
                  "statusChangedAt": "2026-11-05T00:01:00Z",
                  "verifiedAt": "2026-11-05T00:01:00Z",
                  "pgTxId": "synthetic-pg-tx",
                  "pgRawResponse": "synthetic-private-pg-response",
                  "failure": {"reason":"synthetic-failure"}
                }
                """.formatted(status, REFERENCE, CHANNEL);
    }
}
