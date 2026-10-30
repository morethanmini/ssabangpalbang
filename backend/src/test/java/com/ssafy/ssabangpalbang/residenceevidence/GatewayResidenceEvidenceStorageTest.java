package com.ssafy.ssabangpalbang.residenceevidence;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.config.MediaGatewayProperties;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceConfiguration;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties.Destruction;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties.Gateway;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.GatewayResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.PreparedUpload;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.StoredObject;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.ViewUrl;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** INF-007(221) B2 — 전용 purpose·토큰, 응답 계약 위반은 모두 UNAVAILABLE(B-9), delete 404는 정상. */
@ExtendWith(OutputCaptureExtension.class)
class GatewayResidenceEvidenceStorageTest {

    private static final String GATEWAY = "https://evidence-gateway.example.test";
    private static final String HOST = "evidence-bucket.example.test";
    private static final String EVIDENCE_TOKEN = "unit-evidence-token";
    private static final String MEDIA_TOKEN = "unit-media-token";
    private static final String UPLOAD_KEY = "residence-evidence/tmp/upload-1";
    private static final String FINAL_KEY = "residence-evidence/final/object-1";
    private static final Instant NOW = Instant.parse("2026-10-30T04:00:00Z");

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private MockRestServiceServer server;
    private GatewayResidenceEvidenceStorage storage;

    @BeforeEach
    void setUp() {
        ResidenceEvidenceProperties properties = properties(true);
        // 운영과 같은 설정 메서드로 만든 클라이언트(전용 토큰 기본 헤더)에 가짜 서버만 붙인다.
        RestClient configured = new ResidenceEvidenceConfiguration().residenceEvidenceGatewayRestClient(
                RestClient.builder(),
                properties,
                provider(MediaGatewayProperties.class, mediaProperties())
        );
        RestClient.Builder builder = configured.mutate();
        server = MockRestServiceServer.bindTo(builder).build();
        storage = new GatewayResidenceEvidenceStorage(properties, provider(RestClient.class, builder.build()), clock);
    }

    @Test
    void 업로드_URL은_전용_purpose와_전용_토큰으로_요청하고_값을_가린다() {
        server.expect(requestTo(GATEWAY + "/media/upload-url"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + EVIDENCE_TOKEN))
                .andExpect(content().json("""
                        {"fileUsage":"RESIDENCE_EVIDENCE","contentType":"image/png","sizeBytes":200000}
                        """, true))
                .andRespond(withSuccess(prepared("RESIDENCE_EVIDENCE", "https://" + HOST + "/u?X-Amz-Signature=fake-sig",
                        "\"Content-Type\":\"image/png\",\"x-amz-server-side-encryption\":\"aws:kms\"",
                        NOW.plusSeconds(900)), MediaType.APPLICATION_JSON));

        PreparedUpload upload = storage.prepareUpload("image/png", 200_000);

        assertThat(upload.uploadKey()).isEqualTo(UPLOAD_KEY);
        assertThat(upload.method()).isEqualTo("PUT");
        assertThat(upload.requiredHeaders()).containsEntry("Content-Type", "image/png");
        assertThat(upload.toString()).doesNotContain("fake-sig").doesNotContain(UPLOAD_KEY).doesNotContain(HOST);
        server.verify();
    }

    @Test
    void 업로드_URL_계약_위반은_UNAVAILABLE이다() {
        for (String body : List.of(
                prepared("FIELD_PHOTO", "https://" + HOST + "/u", "\"Content-Type\":\"image/png\"", NOW.plusSeconds(60)),
                prepared("RESIDENCE_EVIDENCE", "https://" + HOST + "/u", "\"Authorization\":\"x\",\"Content-Type\":\"image/png\"", NOW.plusSeconds(60)),
                prepared("RESIDENCE_EVIDENCE", "https://" + HOST + "/u", "\"Content-Type\":\"image/jpeg\"", NOW.plusSeconds(60)),
                prepared("RESIDENCE_EVIDENCE", "http://" + HOST + "/u", "\"Content-Type\":\"image/png\"", NOW.plusSeconds(60)),
                prepared("RESIDENCE_EVIDENCE", "https://" + HOST + "/u", "\"Content-Type\":\"image/png\"", NOW.plusSeconds(901)),
                prepared("RESIDENCE_EVIDENCE", "https://" + HOST + "/u", "\"Content-Type\":\"image/png\"", NOW),
                prepared("RESIDENCE_EVIDENCE", "https://" + HOST + "/u", "\"Content-Type\":\"image/png\"", NOW.plusSeconds(60))
                        .replace(UPLOAD_KEY, "member/" + UPLOAD_KEY)
        )) {
            server.reset();
            server.expect(requestTo(GATEWAY + "/media/upload-url"))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            unavailable(() -> storage.prepareUpload("image/png", 200_000));
        }
    }

    @Test
    void verify는_업로드_키와_다른_접두_있는_최종_키만_받는다() {
        server.expect(requestTo(GATEWAY + "/media/upload/verify"))
                .andExpect(content().json("""
                        {"fileUsage":"RESIDENCE_EVIDENCE","uploadKey":"%s","s3Key":"%s",
                         "expectedContentType":"image/png","expectedSizeBytes":200000}
                        """.formatted(UPLOAD_KEY, UPLOAD_KEY), true))
                .andRespond(withSuccess(verified(FINAL_KEY), MediaType.APPLICATION_JSON));
        StoredObject stored = storage.verify(UPLOAD_KEY, "image/png", 200_000);
        assertThat(stored.key()).isEqualTo(FINAL_KEY);
        assertThat(stored.etag()).isEqualTo("etag-1");
        assertThat(stored.toString()).doesNotContain(FINAL_KEY);

        for (String finalKey : List.of(UPLOAD_KEY, "bm-images/final/object-1", "residence-evidence/../x")) {
            server.reset();
            server.expect(requestTo(GATEWAY + "/media/upload/verify"))
                    .andRespond(withSuccess(verified(finalKey), MediaType.APPLICATION_JSON));
            unavailable(() -> storage.verify(UPLOAD_KEY, "image/png", 200_000));
        }
    }

    @Test
    void 열람_URL은_5분_이하_HTTPS_허용_호스트만_받는다() {
        server.expect(requestTo(GATEWAY + "/media/download-url"))
                .andExpect(header("Authorization", "Bearer " + EVIDENCE_TOKEN))
                .andExpect(content().json("""
                        {"fileUsage":"RESIDENCE_EVIDENCE","s3Key":"%s"}
                        """.formatted(FINAL_KEY), true))
                .andRespond(withSuccess(download("RESIDENCE_EVIDENCE", FINAL_KEY, "https://" + HOST + "/o?sig=fake-sig",
                        NOW.plusSeconds(300)), MediaType.APPLICATION_JSON));

        ViewUrl viewUrl = storage.viewUrl(FINAL_KEY);

        assertThat(viewUrl.url()).isEqualTo("https://" + HOST + "/o?sig=fake-sig");
        assertThat(viewUrl.expiresAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(viewUrl.toString()).doesNotContain("fake-sig").doesNotContain(HOST);
        server.verify();
    }

    @Test
    void 열람_URL_응답_위반_6종은_각각_UNAVAILABLE이다(CapturedOutput output) {
        Map<String, String> violations = Map.of(
                "purpose", download("BM_AD_IMAGE", FINAL_KEY, "https://" + HOST + "/o", NOW.plusSeconds(60)),
                "s3Key", download("RESIDENCE_EVIDENCE", "residence-evidence/final/other", "https://" + HOST + "/o", NOW.plusSeconds(60)),
                "http", download("RESIDENCE_EVIDENCE", FINAL_KEY, "http://" + HOST + "/o", NOW.plusSeconds(60)),
                "host", download("RESIDENCE_EVIDENCE", FINAL_KEY, "https://evil.example.test/o", NOW.plusSeconds(60)),
                "expired", download("RESIDENCE_EVIDENCE", FINAL_KEY, "https://" + HOST + "/o", NOW),
                "tooLong", download("RESIDENCE_EVIDENCE", FINAL_KEY, "https://" + HOST + "/o", NOW.plusSeconds(301))
        );
        violations.forEach((name, body) -> {
            server.reset();
            server.expect(requestTo(GATEWAY + "/media/download-url"))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            unavailable(() -> storage.viewUrl(FINAL_KEY));
        });
        String ownLogs = output.getAll().lines()
                .filter(line -> line.contains("[residence-evidence]"))
                .reduce("", (left, right) -> left + right + "\n");
        assertThat(ownLogs.lines().filter(line -> line.contains("rule="))).hasSizeGreaterThanOrEqualTo(6);
        assertThat(ownLogs)
                .doesNotContain("https://")
                .doesNotContain("http://")
                .doesNotContain("residence-evidence/")
                .doesNotContain(EVIDENCE_TOKEN);
    }

    @Test
    void 게이트웨이_오류는_UNAVAILABLE이고_열람_404도_UNAVAILABLE이다() {
        server.expect(requestTo(GATEWAY + "/media/download-url"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        unavailable(() -> storage.viewUrl(FINAL_KEY));
        server.reset();
        server.expect(requestTo(GATEWAY + "/media/download-url"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));
        unavailable(() -> storage.viewUrl(FINAL_KEY));
        server.reset();
        server.expect(requestTo(GATEWAY + "/media/download-url"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        unavailable(() -> storage.viewUrl(FINAL_KEY));
    }

    @Test
    void delete는_지정한_키만_지우고_404는_없음으로_본다() {
        server.expect(requestTo(GATEWAY + "/media/delete"))
                .andExpect(content().json("""
                        {"fileUsage":"RESIDENCE_EVIDENCE","s3Key":"%s"}
                        """.formatted(FINAL_KEY), true))
                .andRespond(withSuccess("""
                        {"fileUsage":"RESIDENCE_EVIDENCE","s3Key":"%s","deleted":true}
                        """.formatted(FINAL_KEY), MediaType.APPLICATION_JSON));
        assertThatCode(() -> storage.delete(FINAL_KEY)).doesNotThrowAnyException();

        server.reset();
        server.expect(requestTo(GATEWAY + "/media/delete")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatCode(() -> storage.delete(FINAL_KEY)).doesNotThrowAnyException();

        server.reset();
        server.expect(requestTo(GATEWAY + "/media/delete")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        unavailable(() -> storage.delete(FINAL_KEY));

        server.reset();
        server.expect(requestTo(GATEWAY + "/media/delete"))
                .andRespond(withSuccess("""
                        {"fileUsage":"RESIDENCE_EVIDENCE","s3Key":"%s","deleted":false}
                        """.formatted(FINAL_KEY), MediaType.APPLICATION_JSON));
        unavailable(() -> storage.delete(FINAL_KEY));
    }

    @Test
    void 접두가_다른_키는_게이트웨이를_부르지_않고_거부한다() {
        unavailable(() -> storage.delete("bm-images/x"));
        unavailable(() -> storage.viewUrl("residence-evidence/"));
        server.verify();
    }

    @Test
    void 기능이_꺼져_있거나_클라이언트가_없으면_닫힌_채로_실패한다() {
        var disabled = new GatewayResidenceEvidenceStorage(
                properties(false),
                provider(RestClient.class, RestClient.create()),
                clock
        );
        unavailable(() -> disabled.viewUrl(FINAL_KEY));
        var noClient = new GatewayResidenceEvidenceStorage(
                properties(true),
                new StaticListableBeanFactory().getBeanProvider(RestClient.class),
                clock
        );
        unavailable(() -> noClient.viewUrl(FINAL_KEY));
    }

    private static ResidenceEvidenceProperties properties(boolean enabled) {
        return new ResidenceEvidenceProperties(
                enabled,
                new Gateway(GATEWAY, EVIDENCE_TOKEN, Duration.ofSeconds(3), Duration.ofSeconds(10)),
                Set.of(HOST),
                Set.of(7L),
                Duration.ofMinutes(5),
                Duration.ofMinutes(15),
                Duration.ofHours(24),
                Duration.ofDays(30),
                List.of("image/jpeg", "image/png"),
                10_485_760L,
                new Destruction(true, Duration.ofMinutes(10), 100)
        );
    }

    private static MediaGatewayProperties mediaProperties() {
        return new MediaGatewayProperties(true, GATEWAY, MEDIA_TOKEN, Duration.ofSeconds(3),
                Duration.ofSeconds(10), Duration.ofHours(24));
    }

    private static <T> org.springframework.beans.factory.ObjectProvider<T> provider(Class<T> type, T bean) {
        return new StaticListableBeanFactory(Map.of("bean", bean)).getBeanProvider(type);
    }

    private static String prepared(String purpose, String url, String headers, Instant expiresAt) {
        return """
                {"fileUsage":"%s","uploadKey":"%s","uploadUrl":"%s","method":"PUT",
                 "requiredHeaders":{%s},"expectedSizeBytes":200000,"expiresAt":"%s"}
                """.formatted(purpose, UPLOAD_KEY, url, headers, expiresAt);
    }

    private static String verified(String finalKey) {
        return """
                {"verified":true,"fileUsage":"RESIDENCE_EVIDENCE","s3Key":"%s","contentType":"image/png",
                 "sizeBytes":200000,"etag":"etag-1"}
                """.formatted(finalKey);
    }

    private static String download(String purpose, String key, String url, Instant expiresAt) {
        return """
                {"fileUsage":"%s","s3Key":"%s","downloadUrl":"%s","expiresAt":"%s"}
                """.formatted(purpose, key, url, expiresAt);
    }

    private static void unavailable(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> assertThat(((BusinessException) exception).getErrorCode())
                        .isEqualTo(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE));
    }
}
