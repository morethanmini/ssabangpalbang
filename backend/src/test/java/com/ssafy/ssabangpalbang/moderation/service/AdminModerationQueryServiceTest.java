package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminAuditAction;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditLog;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAuditLogRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Member;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Report;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ContentQuery;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.InboxQuery;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ReportRow;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService.InboxFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminModerationQueryServiceTest {

    private static final AdminPrincipal ADMIN =
            new AdminPrincipal(7L, "moderator", "운영자", Set.of(AdminPermission.COMMUNITY));

    @Mock AdminModerationQueryRepository repository;
    @Mock AdminAuditLogRepository auditLogRepository;
    @InjectMocks AdminModerationQueryService service;

    @Test
    void 대상_유형을_주지_않으면_경로_권한의_유형만_조회하고_전체_쪽수를_올림한다() {
        when(repository.findInbox(any(), anyInt(), anyInt())).thenReturn(List.of());
        when(repository.countInbox(any())).thenReturn(41L);

        var page = service.inbox(AdminPermission.COMMUNITY,
                new InboxFilter(Arrays.asList((ContentReportStatus) null), null, null, null, null, null, null), 0, 20);

        ArgumentCaptor<InboxQuery> query = ArgumentCaptor.forClass(InboxQuery.class);
        verify(repository).countInbox(query.capture());
        assertThat(query.getValue().targetTypes()).containsExactly(
                ContentReportTargetType.POST, ContentReportTargetType.COMMENT,
                ContentReportTargetType.CHAT_MESSAGE, ContentReportTargetType.MEMBER_REVIEW,
                ContentReportTargetType.MESSAGE);
        assertThat(query.getValue().statuses()).isEmpty();
        assertThat(page.totalPages()).isEqualTo(3);
    }

    @Test
    void 다른_권한의_대상_유형_모르는_출처_거꾸로_된_기간은_400이다() {
        OffsetDateTime now = OffsetDateTime.parse("2026-10-29T00:00:00Z");

        assertInvalid(() -> service.inbox(AdminPermission.COMMUNITY,
                new InboxFilter(null, ContentReportTargetType.APARTMENT_REVIEW, null, null, null, null, null), 0, 20));
        assertInvalid(() -> service.inbox(AdminPermission.AI_OPS,
                new InboxFilter(null, null, null, "ADMIN", null, null, null), 0, 20));
        assertInvalid(() -> service.inbox(AdminPermission.REVIEW,
                new InboxFilter(List.of(ContentReportStatus.RECEIVED), null, ContentReportReason.SPAM,
                        "MEMBER", null, now, now), 0, 20));
        verifyNoInteractions(repository);
    }

    @Test
    void BM_신고함은_광고_제휴_매물_신고만_보고_다른_경로에서는_400이다() {
        when(repository.findInbox(any(), anyInt(), anyInt())).thenReturn(List.of());
        when(repository.countInbox(any())).thenReturn(0L);

        service.inbox(AdminPermission.BM, new InboxFilter(null, null, null, null, null, null, null), 0, 20);

        ArgumentCaptor<InboxQuery> query = ArgumentCaptor.forClass(InboxQuery.class);
        verify(repository).countInbox(query.capture());
        assertThat(query.getValue().targetTypes()).containsExactly(
                ContentReportTargetType.PRESALE_CAMPAIGN, ContentReportTargetType.PARTNER_PROFILE,
                ContentReportTargetType.PROPERTY_LISTING);
        assertInvalid(() -> service.inbox(AdminPermission.COMMUNITY,
                new InboxFilter(null, ContentReportTargetType.PROPERTY_LISTING, null, null, null, null, null), 0, 20));
        assertInvalid(() -> service.targetDetail(ADMIN, "ip", AdminPermission.BM,
                ContentReportTargetType.POST, 1L));
    }

    @Test
    void 쪽지_신고는_커뮤니티_신고함에만_보이고_다른_경로에서는_400이다() {
        when(repository.findInbox(any(), anyInt(), anyInt())).thenReturn(List.of());
        when(repository.countInbox(any())).thenReturn(1L);

        service.inbox(AdminPermission.COMMUNITY,
                new InboxFilter(null, ContentReportTargetType.MESSAGE, null, null, null, null, null), 0, 20);

        ArgumentCaptor<InboxQuery> query = ArgumentCaptor.forClass(InboxQuery.class);
        verify(repository).countInbox(query.capture());
        assertThat(query.getValue().targetTypes()).containsExactly(ContentReportTargetType.MESSAGE);
        assertInvalid(() -> service.inbox(AdminPermission.REVIEW,
                new InboxFilter(null, ContentReportTargetType.MESSAGE, null, null, null, null, null), 0, 20));
        assertInvalid(() -> service.inbox(AdminPermission.AI_OPS,
                new InboxFilter(null, ContentReportTargetType.MESSAGE, null, null, null, null, null), 0, 20));
        assertInvalid(() -> service.targetDetail(ADMIN, "ip", AdminPermission.REVIEW,
                ContentReportTargetType.MESSAGE, 81L));
    }

    @Test
    void 신고_대상_상세는_감사_기록을_남기고_첫_피신고자를_쓴다() {
        Report report = new Report(1L, "MEMBER", new Member(3L, "신고자"), ContentReportReason.ABUSE,
                "설명", "스냅샷", null, ContentReportStatus.RECEIVED, Instant.EPOCH, Instant.EPOCH);
        when(repository.findReports(ContentReportTargetType.CHAT_MESSAGE, 9L)).thenReturn(List.of(
                new ReportRow(report, null), new ReportRow(report, new Member(5L, "작성자"))));
        when(repository.findContent(ContentReportTargetType.CHAT_MESSAGE, 9L)).thenReturn(Optional.empty());

        var detail = service.targetDetail(ADMIN, "10.0.0.1", AdminPermission.COMMUNITY,
                ContentReportTargetType.CHAT_MESSAGE, 9L);

        assertThat(detail.owner()).isEqualTo(new Member(5L, "작성자"));
        assertThat(detail.content()).isNull();
        assertThat(detail.reports()).containsExactly(report, report);
        ArgumentCaptor<AdminAuditLog> log = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(auditLogRepository).save(log.capture());
        assertThat(log.getValue())
                .extracting(AdminAuditLog::getAdminAccountId, AdminAuditLog::getLoginId, AdminAuditLog::getAction,
                        AdminAuditLog::getIpAddress, AdminAuditLog::getTargetType, AdminAuditLog::getTargetId)
                .containsExactly(7L, "moderator", AdminAuditAction.REPORT_TARGET_VIEWED,
                        "10.0.0.1", "CHAT_MESSAGE", 9L);
    }

    @Test
    void 신고가_없거나_다른_권한의_대상이면_감사_기록_없이_거절한다() {
        when(repository.findReports(ContentReportTargetType.POST, 9L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.targetDetail(ADMIN, "ip", AdminPermission.COMMUNITY,
                ContentReportTargetType.POST, 9L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONTENT_REPORT_NOT_FOUND);
        assertInvalid(() -> service.targetDetail(ADMIN, "ip", AdminPermission.AI_OPS,
                ContentReportTargetType.POST, 9L));
        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void 빈_키워드는_조건에서_빼고_앞뒤_공백을_지운다() {
        when(repository.searchContent(any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        service.search(ContentReportTargetType.POST, new ContentQuery("  ", null, null, null, null), 0, 20);
        service.search(ContentReportTargetType.POST, new ContentQuery(" 욕설 ", null, null, null, null), 0, 20);

        verify(repository).countContent(eq(ContentReportTargetType.POST),
                eq(new ContentQuery(null, null, null, null, null)));
        verify(repository).countContent(eq(ContentReportTargetType.POST),
                eq(new ContentQuery("욕설", null, null, null, null)));
    }

    private static void assertInvalid(Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }
}
