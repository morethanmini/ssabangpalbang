package com.ssafy.ssabangpalbang.media.repository;

import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V43 file_derivative 제약과 조회 쿼리를 실제 PostgreSQL에서 검증한다(BE-009).
 * 기본 test 태스크에서는 제외되고 {@code ./gradlew postgresTest}로 실행한다.
 */
@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class FileDerivativePostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-22T03:00:00Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId).asCompatibleSubstituteFor("postgres")
        )
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @Autowired
    private FileDerivativeRepository derivativeRepository;

    @Autowired
    private FileMetaRepository fileMetaRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long sourceFileId;
    private Long copyFileId;
    private Long otherCopyFileId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT INTO member (email, nickname, age_group_public_agreed, "
                        + "service_notification_agreed, ad_notification_agreed) "
                        + "VALUES ('owner@example.com', 'owner-nick', false, true, false)"
        );
        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT id FROM member WHERE email = 'owner@example.com'", Long.class
        );
        sourceFileId = insertPhoto(ownerId, "field-photo/source.jpg", "\"source\"");
        copyFileId = insertPhoto(ownerId, "field-photo/copy-v1.jpg", "\"copy-1\"");
        otherCopyFileId = insertPhoto(ownerId, "field-photo/copy-v2.jpg", "\"copy-2\"");
    }

    private Long insertPhoto(Long ownerId, String key, String etag) {
        jdbcTemplate.update(
                "INSERT INTO file_meta (owner_id, file_usage, s3_key, content_type, "
                        + "size_bytes, upload_status, content_etag) "
                        + "VALUES (?, 'FIELD_PHOTO', ?, 'image/jpeg', 100, 'COMPLETED', ?)",
                ownerId, key, etag
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM file_meta WHERE s3_key = ?", Long.class, key
        );
    }

    @Test
    void file_meta는_content_etag를_저장하고_읽는다() {
        FileMeta source = fileMetaRepository.findById(sourceFileId).orElseThrow();

        assertThat(source.getContentEtag()).isEqualTo("\"source\"");
    }

    @Test
    void 최신_READY_사본만_조회하고_검토_필요_사본은_제외한다() {
        FileDerivative v1 = saveAttached(1, copyFileId, FileDerivativeStatus.READY);
        saveAttached(2, otherCopyFileId, FileDerivativeStatus.REVIEW_REQUIRED);

        assertThat(derivativeRepository.findMaxVersion(
                sourceFileId,
                FileDerivativeKind.PUBLIC_REDACTED
        )).isEqualTo(2);
        assertThat(derivativeRepository.findMaxVersion(
                sourceFileId,
                FileDerivativeKind.THUMBNAIL
        )).isZero();
        assertThat(derivativeRepository
                .findFirstBySourceFileIdAndKindAndStatusOrderByVersionDesc(
                        sourceFileId,
                        FileDerivativeKind.PUBLIC_REDACTED,
                        FileDerivativeStatus.READY
                )).get()
                .extracting(FileDerivative::getId)
                .isEqualTo(v1.getId());
        assertThat(derivativeRepository.existsByDerivativeFileId(copyFileId))
                .isTrue();
        assertThat(derivativeRepository.existsBySourceFileId(sourceFileId))
                .isTrue();
        assertThat(derivativeRepository.existsBySourceFileId(copyFileId))
                .isFalse();
        assertThat(derivativeRepository.isUsedAsFieldRecordPhoto(copyFileId))
                .isFalse();
        assertThat(derivativeRepository.findAllBySourceFileIdForUpdate(sourceFileId))
                .hasSize(2);
    }

    @Test
    void 같은_원본_종류_버전은_중복될_수_없다() {
        derivativeRepository.save(pending(1));

        assertThatThrownBy(() -> derivativeRepository.save(pending(1)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 사본_파일_하나는_한_번만_연결된다() {
        insertRaw(1, copyFileId, "READY");

        assertThatThrownBy(() -> insertRaw(2, copyFileId, "READY"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 원본을_자기_사본으로_연결할_수_없다() {
        assertThatThrownBy(() -> insertRaw(1, sourceFileId, "READY"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void READY_상태는_사본_파일이_있어야_한다() {
        assertThatThrownBy(() -> insertRaw(1, null, "READY"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 정의되지_않은_종류는_저장할_수_없다() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO file_derivative (source_file_id, derivative_kind, version) "
                        + "VALUES (?, 'ORIGINAL', 1)",
                sourceFileId
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 정의되지_않은_상태는_저장할_수_없다() {
        assertThatThrownBy(() -> insertRaw(1, null, "PUBLISHED"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private FileDerivative saveAttached(
            int version,
            Long fileId,
            FileDerivativeStatus status
    ) {
        FileDerivative derivative = pending(version);
        derivative.attach(fileId, status, NOW);
        return derivativeRepository.save(derivative);
    }

    private FileDerivative pending(int version) {
        return FileDerivative.pending(
                sourceFileId,
                FileDerivativeKind.PUBLIC_REDACTED,
                version,
                "\"source\"",
                "test-processor",
                NOW
        );
    }

    private void insertRaw(int version, Long derivativeFileId, String status) {
        jdbcTemplate.update(
                "INSERT INTO file_derivative (source_file_id, derivative_file_id, "
                        + "derivative_kind, version, status) "
                        + "VALUES (?, ?, 'PUBLIC_REDACTED', ?, ?)",
                sourceFileId, derivativeFileId, version, status
        );
    }
}
