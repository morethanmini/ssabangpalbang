package com.ssafy.ssabangpalbang.listing;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.chat.port.StudyMembershipPort;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.ListingRequests;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.InboxItem;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportTargetReader;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService.InboxFilter;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportRateLimiter;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportService;
import com.ssafy.ssabangpalbang.partner.repository.PartnerProfileRepository;
import com.ssafy.ssabangpalbang.partner.service.PartnerReadinessService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * BE-043 허위 매물 신고(QA L-8): 앱에 보이는 매물 신고 → BM 신고함 → 기존 매물 상태 API로 중지 → 앱 노출과 재신고가 함께 막힌다.
 * 복구는 검수 대기를 거쳐 다시 검수해야 보인다. 동시 상태 변경은 PropertyListingPostgresTest가 이미 검증한다.
 */
@Tag("postgres") @Testcontainers @ActiveProfiles("listing-test")
@SpringBootTest(classes = {
        ListingTestSupport.Application.class,
        ContentReportService.class, ContentReportTargetReader.class, ContentReportRepository.class,
        AdminModerationQueryService.class, AdminModerationQueryRepository.class
}, properties = {
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "ssabangpalbang.advertising.listing.delivery-enabled=true"
})
class ListingContentReportPostgresTest extends ListingTestSupport {

    @Container static final PostgreSQLContainer<?> PG = Be033PostgresContainerFactory.create();

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", PG::getJdbcUrl);
        p.add("spring.datasource.username", PG::getUsername);
        p.add("spring.datasource.password", PG::getPassword);
        p.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired ContentReportService reports;
    @Autowired AdminModerationQueryService moderation;
    @Autowired ListingAppService app;
    @MockitoBean ContentReportRateLimiter rateLimiter;
    @MockitoBean StudyMembershipPort studyMembershipPort;
    @MockitoBean CampaignAppService campaigns;
    @MockitoBean PartnerReadinessService partners;
    @MockitoBean PartnerProfileRepository partnerProfiles;

    @BeforeEach void allowReports() {
        when(rateLimiter.tryAcquire(anyLong())).thenReturn(true);
        jdbc.update("DELETE FROM content_report");
    }

    @Test
    void 허위_매물_신고부터_중지_재검수까지_신고함과_앱_노출이_함께_움직인다() {
        var listing = approved();
        long id = listing.listingId();
        long reporter = member();
        AdminPrincipal admin = new AdminPrincipal(adminId, "bm-admin", "운영자", Set.of(AdminPermission.BM));

        var created = reports.create(reporter, report(id));
        assertThat(jdbc.queryForMap("SELECT target_owner_id, snapshot FROM content_report WHERE id = ?", created.reportId()))
                .containsEntry("target_owner_id", null)
                .containsEntry("snapshot", "가상 사무소 · 가상 매물 (매물 " + app.detail(id).item().revision() + ")\n\n가상 단지");
        assertThat(moderation.inbox(AdminPermission.BM, new InboxFilter(null, null, null, null, null, null, null), 0, 20).content())
                .extracting(InboxItem::targetType, InboxItem::targetId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(ContentReportTargetType.PROPERTY_LISTING, id));
        var before = moderation.targetDetail(admin, "127.0.0.1", AdminPermission.BM, ContentReportTargetType.PROPERTY_LISTING, id);
        assertThat(before.content().title()).isEqualTo("가상 매물");
        assertThat(before.content().parentId()).isEqualTo(businessId);
        assertThat(before.content().category()).isEqualTo("ACTIVE");
        assertThat(before.content().state()).isEqualTo(ContentState.ACTIVE);

        var suspended = service.changeStatus(id, new ListingRequests.Status(listing.version(), ListingStatus.SUSPENDED, "허위 매물 신고 확인"));
        assertThatThrownBy(() -> app.detail(id)).extracting("errorCode").isEqualTo(ErrorCode.LISTING_NOT_FOUND);
        assertThatThrownBy(() -> reports.create(member(), report(id)))
                .extracting("errorCode").isEqualTo(ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND);
        var after = moderation.targetDetail(admin, "127.0.0.1", AdminPermission.BM, ContentReportTargetType.PROPERTY_LISTING, id);
        assertThat(after.content().category()).isEqualTo("SUSPENDED");
        assertThat(after.content().state()).isEqualTo(ContentState.HIDDEN);
        assertThat(after.reports()).hasSize(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM admin_audit_log WHERE action = 'REPORT_TARGET_VIEWED' AND target_type = 'PROPERTY_LISTING' AND target_id = ?",
                Long.class, id)).isEqualTo(2);

        assertThatThrownBy(() -> service.changeStatus(id, new ListingRequests.Status(listing.version(), ListingStatus.SUSPENDED, "중복 조치")))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_VERSION_CONFLICT);
        assertThatThrownBy(() -> service.changeStatus(id, new ListingRequests.Status(suspended.version(), ListingStatus.SUSPENDED, "중복 조치")))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_STATUS_INVALID);

        var pending = service.changeStatus(id, new ListingRequests.Status(suspended.version(), ListingStatus.PENDING_REVIEW, "소명 확인 후 재검수"));
        assertThatThrownBy(() -> app.detail(id)).extracting("errorCode").isEqualTo(ErrorCode.LISTING_NOT_FOUND);
        service.review(id, review(pending));
        assertThat(app.detail(id).item().listingId()).isEqualTo(id);
    }

    private ContentReportCreateRequest report(long listingId) {
        return new ContentReportCreateRequest(ContentReportTargetType.PROPERTY_LISTING, listingId, null,
                ContentReportReason.MISINFORMATION, "가격이 실제와 달라요");
    }

    private long member() {
        return jdbc.queryForObject("INSERT INTO member (email, password_hash, nickname) VALUES (?, 'hash', ?) RETURNING id",
                Long.class, UUID.randomUUID() + "@example.com", "신고" + UUID.randomUUID().toString().substring(0, 8));
    }
}
