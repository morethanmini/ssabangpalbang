package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.LookupResult;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.ProviderStatus;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationCleanup;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationFlow;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationRequests.Start;
import com.ssafy.ssabangpalbang.identityverification.flow.VerifiedIdentityProvider;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.PreparedUpload;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.StoredObject;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceDestructionScheduler;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceFileService;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.AdminRevoke;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Approve;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Reject;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.ReserveUpload;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Resubmit;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Submit;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Supplement;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.DocumentType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.RejectReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.Status;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.SupplementReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminDetail;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.ApplicationView;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * BE-075(218) 거주 인증 신청·심사·배지를 실제 PostgreSQL로 확인한다. 저장소 게이트웨이·본인확인 제공자는 가짜이고
 * 회원·이름·증빙은 합성 값이다. 본인확인은 LIVE 합성 제공자로만 소비된다(TEST 소비 금지는 BE-074가 검증).
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.residence-evidence.enabled=true",
        "ssabangpalbang.residence-evidence.gateway.base-url=https://evidence-gateway.example.test",
        "ssabangpalbang.residence-evidence.gateway.token=postgres-test-evidence-token",
        "ssabangpalbang.residence-evidence.storage-hosts=evidence-bucket.example.test",
        "ssabangpalbang.residence-evidence.reviewer-admin-ids=7",
        "ssabangpalbang.residence-evidence.destruction.enabled=true",
        "ssabangpalbang.identity-verification.storage-enabled=true",
        "ssabangpalbang.identity-verification.api-enabled=true",
        "ssabangpalbang.identity-verification.mode=LIVE",
        "ssabangpalbang.identity-verification.contract-approved=true",
        "ssabangpalbang.identity-verification.privacy-approved=true",
        "ssabangpalbang.identity-verification.consent-version=identity-test-v1",
        "ssabangpalbang.identity-verification.backup-exclusion-verified=true",
        "ssabangpalbang.identity-verification.store-id=store-00000000-0000-4000-8000-000000000001",
        "ssabangpalbang.identity-verification.channel-key=channel-key-00000000-0000-4000-8000-000000000002",
        "ssabangpalbang.identity-verification.api-secret=synthetic-portone-secret",
        "ssabangpalbang.identity-verification.current-name-key-id=test",
        "ssabangpalbang.identity-verification.name-keys.test=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@ActiveProfiles("test")
@Testcontainers
@Import(ResidenceApplicationPostgresTest.Config.class)
class ResidenceApplicationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    static final Instant NOW = Instant.parse("2026-11-07T01:00:00Z");
    static final Approve ALL_MATCHED = new Approve(true, true, true, true);
    static final AdminPrincipal REVIEWER = new AdminPrincipal(7L, "reviewer7", "심사자", Set.of(AdminPermission.REVIEW));
    static final AdminPrincipal NOT_DESIGNATED =
            new AdminPrincipal(8L, "reviewer8", "다른심사자", Set.of(AdminPermission.REVIEW));

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        MutableClock residenceClock() {
            return new MutableClock();
        }
    }

    static class MutableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(NOW);

        void set(Instant value) {
            now.set(value);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired MutableClock clock;
    @Autowired ResidenceApplicationService service;
    @Autowired ResidenceCertificationService certification;
    @Autowired IdentityVerificationFlow identity;
    @Autowired MemberDataPurgeRepository memberPurge;
    @Autowired ResidenceEvidenceFileService fileService;

    @MockitoBean ResidenceEvidenceStorage storage;
    @MockitoBean VerifiedIdentityProvider provider;
    @MockitoBean RefreshTokenStore refreshTokens;
    @MockitoBean IdentityVerificationCleanup identityCleanupTimer;
    @MockitoBean ResidenceEvidenceDestructionScheduler destructionTimer;
    @MockitoBean ResidenceApplicationLifecycleScheduler lifecycleTimer;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM residence_application");
        jdbc.update("DELETE FROM residence_evidence_file");
        jdbc.update("DELETE FROM identity_verification_request");
        jdbc.update("DELETE FROM notification WHERE type LIKE 'RESIDENCE_%'");
        jdbc.update("""
                INSERT INTO admin_account (id, login_id, password_hash, name)
                VALUES (7, 'reviewer7', 'unused', '심사자'), (8, 'reviewer8', 'unused', '다른심사자')
                ON CONFLICT (id) DO NOTHING
                """);
        clock.set(NOW);
        when(provider.code()).thenReturn("PORTONE_V2_LIVE");
        when(provider.lookupIdentity(anyString())).thenAnswer(call -> new VerifiedIdentityProvider.IdentityResult(
                new LookupResult("PORTONE_V2_LIVE", call.getArgument(0), ProviderStatus.SUCCEEDED, clock.instant()),
                "합성사용자"));
        when(storage.prepareUpload(anyString(), anyLong())).thenAnswer(call -> new PreparedUpload(
                "residence-evidence/tmp/" + UUID.randomUUID(), "https://evidence-bucket.example.test/u", "PUT",
                Map.of("Content-Type", "image/png"), clock.instant().plus(Duration.ofMinutes(15))));
        when(storage.verify(anyString(), anyString(), anyLong())).thenAnswer(call -> new StoredObject(
                "residence-evidence/final/" + UUID.randomUUID(), call.getArgument(1), call.getArgument(2), "etag"));
    }

    @Test
    void 제출_보완_재제출_승인까지_본인확인_소비와_원본_보존이_같이_움직인다() {
        long member = member();
        long apartment = apartment();
        long first = file(member);
        UUID identityRequest = verified(member);

        ApplicationView submitted = service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(first), identityRequest));
        UUID id = submitted.applicationId();
        assertThat(submitted.status()).isEqualTo(Status.SUBMITTED);
        assertThat(identityRow(identityRequest)).containsEntry("status", "CLAIMED").containsEntry("application_id", id);
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT,
                () -> service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(file(member)), verified(member))));

        service.startReview(REVIEWER, id);
        service.requestSupplement(REVIEWER, id, new Supplement(SupplementReason.UNMASKED_SENSITIVE, " 고객번호를 가려 주세요 "));
        ApplicationView waiting = service.me(member).latest();
        assertThat(waiting.status()).isEqualTo(Status.SUPPLEMENT_REQUESTED);
        assertThat(waiting.reasonCode()).isEqualTo("UNMASKED_SENSITIVE");
        assertThat(waiting.reasonMessage()).isEqualTo("고객번호를 가려 주세요");
        assertThat(waiting.supplementDueAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
        assertThat(notifications(member)).containsExactly("RESIDENCE_SUPPLEMENT_REQUESTED");
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT,
                () -> service.resubmit(member, id, new Resubmit(List.of(first), null)));

        long second = file(member);
        ApplicationView resubmitted = service.resubmit(member, id, new Resubmit(List.of(second), null));
        assertThat(resubmitted.status()).isEqualTo(Status.SUBMITTED);
        assertThat(resubmitted.round()).isEqualTo(2);
        assertThat(resubmitted.reasonCode()).isNull();

        fails(ErrorCode.INVALID_INPUT_VALUE, () -> service.approve(REVIEWER, id, new Approve(true, true, false, true)));
        clock.set(NOW.plus(Duration.ofHours(1)));
        AdminDetail approved = service.approve(REVIEWER, id, ALL_MATCHED);
        Instant decidedAt = NOW.plus(Duration.ofHours(1));

        assertThat(approved.application().status()).isEqualTo(Status.APPROVED);
        assertThat(approved.application().validUntil()).isEqualTo(decidedAt.plus(Duration.ofDays(365)));
        assertThat(approved.files()).extracting(file -> file.round()).containsExactly(1, 2);
        assertThat(approved.events()).extracting(event -> event.action())
                .containsExactly("SUBMITTED", "REVIEW_STARTED", "SUPPLEMENT_REQUESTED", "RESUBMITTED", "APPROVED");
        assertThat(identityRow(identityRequest))
                .containsEntry("decided_at", Timestamp.from(decidedAt))
                .containsEntry("destroy_after", Timestamp.from(decidedAt.plus(Duration.ofDays(30))));
        for (long fileId : List.of(first, second)) {
            assertThat(evidenceRow(fileId))
                    .containsEntry("destroy_after", Timestamp.from(decidedAt.plus(Duration.ofDays(30))))
                    .containsEntry("destroy_reason", "RETENTION_EXPIRED");
        }
        assertThat(service.me(member).badge().apartmentId()).isEqualTo(apartment);
        assertThat(notifications(member)).containsExactly("RESIDENCE_SUPPLEMENT_REQUESTED", "RESIDENCE_APPROVED");
    }

    @Test
    void 반려는_사유와_함께_30일_보존을_예약하고_다시_신청할_수_있다() {
        long member = member();
        long apartment = apartment();
        long fileId = file(member);
        UUID identityRequest = verified(member);
        UUID id = service.submit(member, new Submit(apartment, DocumentType.BILL_CAPTURE, List.of(fileId), identityRequest))
                .applicationId();

        AdminDetail rejected = service.reject(REVIEWER, id,
                new Reject(RejectReason.FAMILY_NAME, null, false, true, true, true));

        assertThat(rejected.application().status()).isEqualTo(Status.REJECTED);
        assertThat(rejected.application().reasonCode()).isEqualTo("FAMILY_NAME");
        assertThat(rejected.nameMatched()).isFalse();
        assertThat(identityRow(identityRequest)).containsEntry("destroy_after", Timestamp.from(NOW.plus(Duration.ofDays(30))));
        assertThat(evidenceRow(fileId)).containsEntry("destroy_reason", "RETENTION_EXPIRED");
        assertThat(service.me(member).badge()).isNull();
        assertThat(service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(file(member)), verified(member)))
                .status()).isEqualTo(Status.SUBMITTED);
    }

    @Test
    void 취소하면_원본과_이름을_바로_파기한다() {
        long member = member();
        long fileId = file(member);
        UUID identityRequest = verified(member);
        UUID id = service.submit(member, new Submit(apartment(), DocumentType.MAIL, List.of(fileId), identityRequest))
                .applicationId();

        assertThat(service.cancel(member, id).status()).isEqualTo(Status.CANCELED);
        assertThat(service.cancel(member, id).status()).isEqualTo(Status.CANCELED);

        assertThat(evidenceRow(fileId))
                .containsEntry("destroy_after", Timestamp.from(NOW))
                .containsEntry("destroy_reason", "CANCELED");
        assertThat(identityRow(identityRequest))
                .containsEntry("status", "CANCELLED")
                .containsEntry("name_ciphertext", null);
    }

    @Test
    void 다른_회원_파일_이미_쓴_파일_다른_회원_본인확인은_신청에_쓸_수_없고_실패하면_아무것도_남지_않는다() {
        long member = member();
        long other = member();
        long apartment = apartment();
        long othersFile = file(other);
        long mine = file(member);
        UUID mineIdentity = verified(member);

        fails(ErrorCode.RESIDENCE_EVIDENCE_NOT_FOUND,
                () -> service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(othersFile), mineIdentity)));
        fails(ErrorCode.INVALID_INPUT_VALUE,
                () -> service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(mine, mine), mineIdentity)));
        fails(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND,
                () -> service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(mine), verified(other))));
        assertThat(count("SELECT count(*) FROM residence_application WHERE member_id = ?", member)).isZero();
        assertThat(count("SELECT count(*) FROM residence_application_evidence WHERE evidence_file_id = ?", mine)).isZero();

        UUID id = service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(mine), mineIdentity)).applicationId();
        service.cancel(member, id);
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT,
                () -> service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(mine), verified(member))));
        fails(ErrorCode.IDENTITY_VERIFICATION_STATE_CONFLICT,
                () -> service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(file(member)), mineIdentity)));
    }

    @Test
    void 지정_심사자만_심사하고_다른_회원의_신청은_없는_것과_같다() {
        long member = member();
        UUID id = service.submit(member, new Submit(apartment(), DocumentType.MAIL, List.of(file(member)), verified(member)))
                .applicationId();

        fails(ErrorCode.RESIDENCE_EVIDENCE_REVIEWER_REQUIRED, () -> service.detail(NOT_DESIGNATED, id));
        fails(ErrorCode.RESIDENCE_EVIDENCE_REVIEWER_REQUIRED, () -> service.approve(NOT_DESIGNATED, id, ALL_MATCHED));
        fails(ErrorCode.RESIDENCE_APPLICATION_NOT_FOUND, () -> service.cancel(member(), id));
        assertThat(service.list(REVIEWER, null, 0, 20).content())
                .extracting(item -> item.applicationId()).containsExactly(id);
        assertThat(service.detail(REVIEWER, id).identityLinked()).isTrue();
    }

    @Test
    void 새_단지가_승인되면_이전_인증은_교체되고_작성_당시_표시는_남지만_심사자_회수는_없앤다() {
        long member = member();
        long oldApartment = apartment();
        long newApartment = apartment();
        UUID oldId = approved(member, oldApartment);
        Instant writtenDuringOld = clock.instant().plus(Duration.ofDays(1));

        clock.set(NOW.plus(Duration.ofDays(10)));
        UUID newId = approved(member, newApartment);

        assertThat(service.detail(REVIEWER, oldId).application())
                .satisfies(old -> {
                    assertThat(old.status()).isEqualTo(Status.REVOKED);
                    assertThat(old.endReason()).isEqualTo(ResidenceApplicationTypes.EndReason.REPLACED);
                });
        assertThat(certification.badgeFor(oldApartment, member, writtenDuringOld))
                .isEqualTo(new ResidenceCertificationBadge(true, false));
        assertThat(certification.badgeFor(newApartment, member, writtenDuringOld))
                .isEqualTo(new ResidenceCertificationBadge(false, true));

        service.revoke(REVIEWER, oldId, new AdminRevoke(RejectReason.REUSE_SUSPECTED, null));
        assertThat(certification.badgeFor(oldApartment, member, writtenDuringOld)).isEqualTo(ResidenceCertificationBadge.NONE);
        assertThat(service.me(member).badge().applicationId()).isEqualTo(newId);

        clock.set(NOW.plus(Duration.ofDays(20)));
        service.moveOut(member, newId);
        assertThat(certification.badgeFor(newApartment, member, clock.instant())).isEqualTo(ResidenceCertificationBadge.NONE);
        assertThat(certification.badgeFor(newApartment, member, clock.instant().minusSeconds(1)))
                .isEqualTo(new ResidenceCertificationBadge(true, false));
        assertThat(service.me(member).badge()).isNull();
    }

    @Test
    void 만료와_만료_안내_보완_기한_초과_취소_안_쓴_원본_파기_예약() {
        long resident = member();
        UUID badge = approved(resident, apartment());
        long waiting = member();
        long waitingFile = file(waiting);
        UUID supplement = service.submit(waiting, new Submit(apartment(), DocumentType.MAIL, List.of(waitingFile), verified(waiting)))
                .applicationId();
        service.requestSupplement(REVIEWER, supplement, new Supplement(SupplementReason.UNREADABLE, null));
        long looseOwner = member();
        long loose = file(looseOwner);
        fileService.confirmUpload(looseOwner, loose);

        clock.set(NOW.plus(Duration.ofDays(355)));
        assertThat(service.notifyExpiring()).isEqualTo(1);
        assertThat(service.notifyExpiring()).isEqualTo(1);
        assertThat(notifications(resident)).containsExactly("RESIDENCE_APPROVED", "RESIDENCE_EXPIRING");
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT, () -> service.resubmit(waiting, supplement,
                new Resubmit(List.of(file(waiting)), null)));
        assertThat(service.cancelOverdueSupplements()).isEqualTo(1);
        assertThat(service.me(waiting).latest().status()).isEqualTo(Status.CANCELED);
        assertThat(evidenceRow(waitingFile)).containsEntry("destroy_reason", "CANCELED");
        assertThat(service.scheduleUnlinkedFiles()).isEqualTo(1);
        assertThat(evidenceRow(loose)).containsEntry("destroy_reason", "UPLOAD_ABANDONED")
                .containsEntry("destroy_after", Timestamp.from(clock.instant()));

        clock.set(NOW.plus(Duration.ofDays(365)));
        assertThat(service.me(resident).badge()).as("만료 작업 전이라도 기간이 지나면 배지가 없다").isNull();
        assertThat(service.expireDue()).isEqualTo(1);
        assertThat(service.me(resident).badge()).isNull();
        assertThat(service.me(resident).latest())
                .satisfies(expired -> {
                    assertThat(expired.applicationId()).isEqualTo(badge);
                    assertThat(expired.status()).isEqualTo(Status.EXPIRED);
                    assertThat(expired.endedAt()).isEqualTo(expired.validUntil());
                });
    }

    @Test
    void 탈퇴_유예_중에는_표시를_내리고_결정을_막으며_파기하면_신청과_이력이_지워진다() {
        long member = member();
        long apartment = apartment();
        approved(member, apartment);
        UUID open = service.submit(member, new Submit(apartment(), DocumentType.MAIL, List.of(file(member)), verified(member)))
                .applicationId();

        jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", member);
        assertThat(certification.badgeFor(apartment, member, clock.instant())).isEqualTo(ResidenceCertificationBadge.NONE);
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT, () -> service.approve(REVIEWER, open, ALL_MATCHED));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> memberPurge.deletePersonalData(member, NOW));
        assertThat(count("SELECT count(*) FROM residence_application WHERE member_id = ?", member)).isZero();
        assertThat(count("""
                SELECT count(*) FROM residence_application_event e
                WHERE NOT EXISTS (SELECT 1 FROM residence_application a WHERE a.id = e.application_id)
                """)).isZero();
    }

    @Test
    void 본인확인_연결이_없으면_승인할_수_없고_보완_뒤_새_본인확인으로_재제출한다() {
        long member = member();
        UUID id = service.submit(member, new Submit(apartment(), DocumentType.MAIL, List.of(file(member)), verified(member)))
                .applicationId();
        // DB 복원으로 임시 본인확인 행이 사라진 경우(백업에서 데이터 제외, identity-residence-binding 계약)
        jdbc.update("DELETE FROM identity_verification_request WHERE application_id = ?", id);

        assertThat(service.detail(REVIEWER, id).identityLinked()).isFalse();
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT, () -> service.approve(REVIEWER, id, ALL_MATCHED));
        service.requestSupplement(REVIEWER, id, new Supplement(SupplementReason.IDENTITY_REVERIFY, null));
        UUID renewed = verified(member);
        service.resubmit(member, id, new Resubmit(List.of(file(member)), renewed));

        assertThat(service.approve(REVIEWER, id, ALL_MATCHED).identityVerificationRequestId()).isEqualTo(renewed);
    }

    @Test
    void 본인확인이_붙어_있으면_본인확인_재요청_보완은_409라_재제출이_막히지_않는다() {
        long member = member();
        UUID id = service.submit(member, new Submit(apartment(), DocumentType.MAIL, List.of(file(member)), verified(member)))
                .applicationId();
        assertThat(service.detail(REVIEWER, id).identityLinked()).isTrue();

        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT,
                () -> service.requestSupplement(REVIEWER, id, new Supplement(SupplementReason.IDENTITY_REVERIFY, null)));

        assertThat(service.me(member).latest().status()).isEqualTo(Status.SUBMITTED);
        assertThat(notifications(member)).isEmpty();
    }

    @Test
    void 만료_작업_전이라도_기간이_지난_인증은_이사로_내릴_수_없고_교체되면_끝_시각은_유효기간에서_멈춘다() {
        long member = member();
        UUID oldId = approved(member, apartment());
        Instant validUntil = service.detail(REVIEWER, oldId).application().validUntil();

        clock.set(validUntil.plus(Duration.ofMinutes(5)));
        fails(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT, () -> service.moveOut(member, oldId));
        approved(member, apartment());

        assertThat(service.detail(REVIEWER, oldId).application())
                .satisfies(old -> {
                    assertThat(old.endReason()).isEqualTo(ResidenceApplicationTypes.EndReason.REPLACED);
                    assertThat(old.endedAt()).isEqualTo(validUntil);
                });
    }

    @Test
    void 심사_목록은_큰_페이지_번호에도_빈_페이지를_준다() {
        assertThat(service.list(REVIEWER, null, 200_000_000, 50).content()).isEmpty();
    }

    private UUID approved(long member, long apartment) {
        UUID id = service.submit(member, new Submit(apartment, DocumentType.MAIL, List.of(file(member)), verified(member)))
                .applicationId();
        service.approve(REVIEWER, id, ALL_MATCHED);
        return id;
    }

    private UUID verified(long member) {
        UUID id = identity.start(member, new Start("RESIDENCY", true, "identity-test-v1")).requestId();
        assertThat(identity.complete(member, id).status()).isEqualTo("VERIFIED");
        return id;
    }

    private long file(long member) {
        return service.reserveUpload(member, new ReserveUpload("image/png", 1_000)).fileId();
    }

    private long member() {
        String unique = UUID.randomUUID().toString();
        return jdbc.queryForObject("INSERT INTO member (email, nickname) VALUES (?, ?) RETURNING id", Long.class,
                unique + "@test.invalid", "t218-" + unique.substring(0, 8));
    }

    private long apartment() {
        return jdbc.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude
                ) VALUES (?, '거주단지', '서울특별시 거주로 1', '11500', '테스트구', '테스트동', '1150010300', 126.85, 37.55)
                RETURNING id
                """, Long.class, "T218-" + UUID.randomUUID());
    }

    private Map<String, Object> identityRow(UUID id) {
        return jdbc.queryForMap("SELECT * FROM identity_verification_request WHERE id = ?", id);
    }

    private Map<String, Object> evidenceRow(long id) {
        return jdbc.queryForMap("SELECT * FROM residence_evidence_file WHERE id = ?", id);
    }

    private List<String> notifications(long member) {
        return jdbc.queryForList("SELECT type FROM notification WHERE recipient_id = ? ORDER BY id", String.class, member);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private static void fails(ErrorCode code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
}
