package com.ssafy.ssabangpalbang.residenceevidence;

import com.ssafy.ssabangpalbang.media.config.MediaGatewayConfiguration;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceConfiguration;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceDestructionScheduler;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceDestructionService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.FileSystemResource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** INF-007(221) B2·B-17 — 기본 꺼짐, 켜면 필수값·전용 토큰·파기 스위치를 기동 시 검사한다. 메시지에 값이 없다. */
class ResidenceEvidencePropertiesTest {

    private static final String EVIDENCE_TOKEN = "unit-evidence-token-value";
    private static final String MEDIA_TOKEN = "unit-media-token-value";
    private static final String BASE_URL = "https://evidence-gateway.example.test";
    private static final String HOST = "evidence-bucket.example.test";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(
                    MediaGatewayConfiguration.class,
                    ResidenceEvidenceConfiguration.class,
                    ResidenceEvidenceDestructionScheduler.class
            )
            .withBean(RestClient.Builder.class, RestClient::builder)
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(ResidenceEvidenceDestructionService.class, () -> mock(ResidenceEvidenceDestructionService.class));

    @Test
    void 기본값은_꺼짐이고_게이트웨이_클라이언트와_파기_스케줄러가_없다() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(ResidenceEvidenceConfiguration.REST_CLIENT);
            assertThat(context).doesNotHaveBean(ResidenceEvidenceDestructionScheduler.class);
            ResidenceEvidenceProperties properties = context.getBean(ResidenceEvidenceProperties.class);
            assertThat(properties.enabled()).isFalse();
            assertThat(properties.destruction().enabled()).isFalse();
            assertThat(properties.viewUrlMaxTtl()).isEqualTo(Duration.ofMinutes(5));
            assertThat(properties.uploadUrlMaxTtl()).isEqualTo(Duration.ofMinutes(15));
            assertThat(properties.abandonedUploadGrace()).isEqualTo(Duration.ofHours(24));
            assertThat(properties.retentionAfterDecision()).isEqualTo(Duration.ofDays(30));
            assertThat(properties.allowedContentTypes()).containsExactly("image/jpeg", "image/png");
            assertThat(properties.maxSizeBytes()).isEqualTo(10_485_760L);
            assertThat(properties.reviewerAdminIds()).isEmpty();
            assertThat(properties.storageHosts()).isEmpty();
        });
    }

    /** 테스트 클래스패스의 application.yaml이 main 설정을 가리므로, 운영이 읽는 main 파일을 직접 올려 빈 env 기본값을 확인한다. */
    @Test
    void main_application_yaml의_빈_env_기본값으로_기동한다() {
        runner.withInitializer(context -> {
                    try {
                        new YamlPropertySourceLoader()
                                .load("main-application", new FileSystemResource("src/main/resources/application.yaml"))
                                .forEach(context.getEnvironment().getPropertySources()::addLast);
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                })
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(ResidenceEvidenceConfiguration.REST_CLIENT);
                    assertThat(context).doesNotHaveBean(ResidenceEvidenceDestructionScheduler.class);
                    ResidenceEvidenceProperties properties = context.getBean(ResidenceEvidenceProperties.class);
                    assertThat(properties.enabled()).isFalse();
                    assertThat(properties.reviewerAdminIds()).isEmpty();
                    assertThat(properties.storageHosts()).isEmpty();
                    assertThat(properties.allowedContentTypes()).containsExactly("image/jpeg", "image/png");
                    assertThat(properties.viewUrlMaxTtl()).isEqualTo(Duration.ofMinutes(5));
                    assertThat(properties.retentionAfterDecision()).isEqualTo(Duration.ofDays(30));
                    assertThat(properties.destruction().pollInterval()).isEqualTo(Duration.ofMinutes(10));
                    assertThat(properties.destruction().batchSize()).isEqualTo(100);
                });
    }

    @Test
    void 파기만_켜고_기능이_꺼져_있으면_스케줄러가_없다() {
        runner.withPropertyValues("ssabangpalbang.residence-evidence.destruction.enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(ResidenceEvidenceDestructionScheduler.class);
                });
    }

    @Test
    void 켜면_전용_클라이언트와_파기_스케줄러가_생기고_쉼표_목록을_읽는다() {
        runner.withPropertyValues(enabled(
                        "ssabangpalbang.residence-evidence.reviewer-admin-ids=7, 8",
                        "ssabangpalbang.residence-evidence.storage-hosts=" + HOST + ", Second.Example.Test"
                ))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean(ResidenceEvidenceConfiguration.REST_CLIENT);
                    assertThat(context).hasSingleBean(ResidenceEvidenceDestructionScheduler.class);
                    ResidenceEvidenceProperties properties = context.getBean(ResidenceEvidenceProperties.class);
                    assertThat(properties.reviewerAdminIds()).containsExactlyInAnyOrder(7L, 8L);
                    assertThat(properties.storageHosts()).containsExactlyInAnyOrder(HOST, "second.example.test");
                    assertThat(properties.isReviewer(7L)).isTrue();
                    assertThat(properties.isReviewer(9L)).isFalse();
                    assertThat(properties.toString()).doesNotContain(EVIDENCE_TOKEN).doesNotContain(BASE_URL);
                });
    }

    @Test
    void 켰는데_전용_토큰이_없으면_기동하지_않는다() {
        failsWithKeyOnly("ssabangpalbang.residence-evidence.gateway.token",
                "ssabangpalbang.residence-evidence.gateway.token=");
    }

    @Test
    void 전용_토큰이_미디어_게이트웨이_토큰과_같으면_기동하지_않는다() {
        runner.withPropertyValues(enabled(
                        "ssabangpalbang.media.gateway.enabled=true",
                        "ssabangpalbang.media.gateway.base-url=" + BASE_URL,
                        "ssabangpalbang.media.gateway.internal-token=" + EVIDENCE_TOKEN
                ))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("ssabangpalbang.media.gateway.internal-token")
                            .hasStackTraceContaining("ssabangpalbang.residence-evidence.gateway.token");
                    assertThat(stackTrace(context.getStartupFailure())).doesNotContain(EVIDENCE_TOKEN);
                });
        runner.withPropertyValues(enabled(
                        "ssabangpalbang.media.gateway.enabled=true",
                        "ssabangpalbang.media.gateway.base-url=" + BASE_URL,
                        "ssabangpalbang.media.gateway.internal-token=" + MEDIA_TOKEN
                ))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void 켰는데_저장소_호스트가_비어_있으면_기동하지_않는다() {
        failsWithKeyOnly("ssabangpalbang.residence-evidence.storage-hosts",
                "ssabangpalbang.residence-evidence.storage-hosts=");
    }

    @Test
    void 켰는데_파기가_꺼져_있으면_기동하지_않는다() {
        failsWithKeyOnly("ssabangpalbang.residence-evidence.destruction.enabled",
                "ssabangpalbang.residence-evidence.destruction.enabled=false");
    }

    @Test
    void 열람_URL_만료_상한은_5분을_넘길_수_없다() {
        runner.withPropertyValues("ssabangpalbang.residence-evidence.view-url-max-ttl=301s")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("ssabangpalbang.residence-evidence.view-url-max-ttl");
                });
        runner.withPropertyValues("ssabangpalbang.residence-evidence.retention-after-decision=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void 저장소_호스트에는_호스트_이름만_받는다() {
        runner.withPropertyValues(enabled(
                        "ssabangpalbang.residence-evidence.storage-hosts=https://" + HOST + "/path"
                ))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(stackTrace(context.getStartupFailure())).doesNotContain(HOST);
                });
    }

    private void failsWithKeyOnly(String key, String override) {
        runner.withPropertyValues(enabled(override))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining(key);
                    String trace = stackTrace(context.getStartupFailure());
                    assertThat(trace).doesNotContain(EVIDENCE_TOKEN);
                    assertThat(trace).doesNotContain(HOST);
                });
    }

    private static String[] enabled(String... overrides) {
        List<String> values = new ArrayList<>(List.of(
                "ssabangpalbang.residence-evidence.enabled=true",
                "ssabangpalbang.residence-evidence.gateway.base-url=" + BASE_URL,
                "ssabangpalbang.residence-evidence.gateway.token=" + EVIDENCE_TOKEN,
                "ssabangpalbang.residence-evidence.storage-hosts=" + HOST,
                "ssabangpalbang.residence-evidence.reviewer-admin-ids=7",
                "ssabangpalbang.residence-evidence.destruction.enabled=true"
        ));
        values.addAll(List.of(overrides));
        return values.toArray(String[]::new);
    }

    private static String stackTrace(Throwable failure) {
        StringWriter writer = new StringWriter();
        failure.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }
}
