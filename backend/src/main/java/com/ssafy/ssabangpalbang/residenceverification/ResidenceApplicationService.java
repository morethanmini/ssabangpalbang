package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationFlow;
import com.ssafy.ssabangpalbang.moderation.service.ModerationNotifier;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.domain.DestroyReason;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceFileService;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceFileService.UploadGrant;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRepository.Expiring;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRepository.Row;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.AdminRevoke;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Approve;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Reject;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Resubmit;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.ReserveUpload;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Submit;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Supplement;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.EndReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.Status;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.SupplementReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminDetail;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminListItem;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.ApplicationView;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.BadgeView;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.MyView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * BE-075 거주 인증 신청·심사·배지 상태기계(PM-010 "거주 증빙 심사", PM-025 #3).
 *
 * <p>증빙 원본은 INF-007 {@link ResidenceEvidenceFileService}, 검증 이름은 BE-074 {@link IdentityVerificationFlow}가
 * 갖고 있고, 이 서비스는 같은 트랜잭션에서 그 hook을 부른다: 제출 때 {@code claimForResidence}, 승인·반려 때
 * {@code finalizeResidence}·{@code scheduleRetention}(+30일), 취소 때 {@code cancelResidence}·{@code destroySoon}.
 * 잠금 순서는 회원, 신청, 본인확인 요청이다. 게이트웨이 확인(업로드 confirm)은 DB 트랜잭션 밖에서 먼저 한다.
 * 증빙 저장소가 꺼져 있거나 본인확인 저장소가 없으면 내 상태 조회 말고는 모두 503이다.
 */
@Service
@EnableConfigurationProperties(ResidenceVerificationProperties.class)
public class ResidenceApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ResidenceApplicationService.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.M.d").withZone(SEOUL);
    private static final int BATCH = 100;

    private final ResidenceApplicationRepository repository;
    private final ResidenceEvidenceFileService files;
    private final ResidenceEvidenceProperties evidence;
    private final ObjectProvider<IdentityVerificationFlow> identity;
    private final ResidenceVerificationProperties properties;
    private final ModerationNotifier notifier;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public ResidenceApplicationService(
            ResidenceApplicationRepository repository,
            ResidenceEvidenceFileService files,
            ResidenceEvidenceProperties evidence,
            ObjectProvider<IdentityVerificationFlow> identity,
            ResidenceVerificationProperties properties,
            ModerationNotifier notifier,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.repository = repository;
        this.files = files;
        this.evidence = evidence;
        this.identity = identity;
        this.properties = properties;
        this.notifier = notifier;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // ---- 회원 ----

    public UploadGrant reserveUpload(long memberId, ReserveUpload request) {
        flow();
        return files.reserveUpload(memberId, request.contentType(), request.sizeBytes());
    }

    public ApplicationView submit(long memberId, Submit request) {
        IdentityVerificationFlow flow = flow();
        List<Long> fileIds = distinct(request.evidenceFileIds());
        fileIds.forEach(fileId -> files.confirmUpload(memberId, fileId));
        UUID id = UUID.randomUUID();
        return tx(() -> {
            Instant now = clock.instant();
            requireActive(memberId);
            if (!repository.apartmentExists(request.apartmentId())) {
                throw new BusinessException(ErrorCode.APARTMENT_NOT_FOUND);
            }
            if (repository.hasOpen(memberId)) {
                throw conflict();
            }
            requireFiles(memberId, fileIds, now);
            repository.insert(id, memberId, request.apartmentId(), request.documentType(),
                    request.identityVerificationRequestId(), now);
            repository.link(id, fileIds, 1);
            flow.claimForResidence(memberId, request.identityVerificationRequestId(), id);
            repository.event(id, "SUBMITTED", null, null, now);
            return view(repository.find(id).orElseThrow());
        });
    }

    public ApplicationView resubmit(long memberId, UUID id, Resubmit request) {
        IdentityVerificationFlow flow = flow();
        List<Long> fileIds = distinct(request.evidenceFileIds());
        fileIds.forEach(fileId -> files.confirmUpload(memberId, fileId));
        return tx(() -> {
            Instant now = clock.instant();
            requireActive(memberId);
            Row row = owned(memberId, id);
            // 보완 기한이 지났으면 취소 작업(10분 주기)이 돌기 전이라도 받지 않는다.
            if (row.status() != Status.SUPPLEMENT_REQUESTED || !now.isBefore(row.supplementDueAt())) {
                throw conflict();
            }
            requireFiles(memberId, fileIds, now);
            int round = row.round() + 1;
            repository.link(id, fileIds, round);
            UUID identityRequestId = row.identityRequestId();
            if (request.identityVerificationRequestId() != null) {
                // 기존 결과가 이 신청에 남아 있으면 BE-074가 409로 막는다(복원으로 없어진 경우에만 새로 소비된다).
                flow.claimForResidence(memberId, request.identityVerificationRequestId(), id);
                identityRequestId = request.identityVerificationRequestId();
            }
            repository.resubmit(id, round, identityRequestId, now);
            repository.event(id, "RESUBMITTED", null, null, now);
            return view(repository.find(id).orElseThrow());
        });
    }

    public ApplicationView cancel(long memberId, UUID id) {
        flow();
        return tx(() -> {
            Instant now = clock.instant();
            requireActive(memberId);
            Row row = owned(memberId, id);
            if (row.status() == Status.CANCELED) {
                return view(row);
            }
            if (!Status.OPEN.contains(row.status())) {
                throw conflict();
            }
            cancelLocked(row, now);
            return view(repository.find(id).orElseThrow());
        });
    }

    /** 이사했어요. 원본은 승인 때 이미 +30일 파기 예약이 돼 있다. */
    public ApplicationView moveOut(long memberId, UUID id) {
        flow();
        return tx(() -> {
            Instant now = clock.instant();
            requireActive(memberId);
            Row row = owned(memberId, id);
            if (row.status() == Status.REVOKED && row.endReason() == EndReason.MOVED_OUT) {
                return view(row);
            }
            // 만료 작업(10분 주기) 전이라도 기간이 지난 인증은 내릴 게 없다(me()도 배지를 안 보여 준다).
            if (row.status() != Status.APPROVED || !now.isBefore(row.validUntil())) {
                throw conflict();
            }
            repository.revoke(id, EndReason.MOVED_OUT, null, null, now);
            repository.event(id, "REVOKED", null, EndReason.MOVED_OUT.name(), now);
            return view(repository.find(id).orElseThrow());
        });
    }

    public MyView me(long memberId) {
        BadgeView badge = repository.findApproved(memberId, clock.instant())
                .map(row -> new BadgeView(row.id(), row.apartmentId(), row.apartmentName(), row.approvedAt(),
                        row.validUntil()))
                .orElse(null);
        return new MyView(badge, repository.findLatest(memberId).map(ResidenceApplicationService::view).orElse(null));
    }

    // ---- 심사자(REVIEW 경로 규칙 + 지정 심사자 allowlist) ----

    public PageResponse<AdminListItem> list(AdminPrincipal admin, Status status, int page, int size) {
        flow();
        requireReviewer(admin);
        Set<Status> statuses = status == null ? Status.OPEN : Set.of(status);
        long total = repository.count(statuses);
        return new PageResponse<>(repository.page(statuses, (long) page * size, size), total, page, size,
                (int) ((total + size - 1) / size));
    }

    public AdminDetail detail(AdminPrincipal admin, UUID id) {
        flow();
        requireReviewer(admin);
        return detail(repository.find(id).orElseThrow(ResidenceApplicationService::notFound));
    }

    public AdminDetail startReview(AdminPrincipal admin, UUID id) {
        flow();
        requireReviewer(admin);
        tx(() -> {
            Instant now = clock.instant();
            Row row = lockForAdmin(id, false);
            if (!Status.DECIDABLE.contains(row.status())) {
                throw conflict();
            }
            if (row.status() == Status.SUBMITTED || !admin.adminId().equals(row.reviewerAdminId())) {
                repository.startReview(id, admin.adminId(), now);
                repository.event(id, "REVIEW_STARTED", admin.adminId(), null, now);
            }
            return null;
        });
        return detail(repository.find(id).orElseThrow());
    }

    public AdminDetail requestSupplement(AdminPrincipal admin, UUID id, Supplement request) {
        flow();
        requireReviewer(admin);
        tx(() -> {
            Instant now = clock.instant();
            Row row = lockDecidable(id);
            // 본인확인이 아직 붙어 있으면 새 본인확인을 BE-074가 409로 막아 재제출할 길이 없다(복원으로 없어졌을 때만 쓴다).
            if (request.reasonCode() == SupplementReason.IDENTITY_REVERIFY && repository.identityClaimed(id)) {
                throw conflict();
            }
            Instant dueAt = now.plus(properties.supplementDue());
            String reason = request.reasonCode().name();
            repository.requestSupplement(id, admin.adminId(), reason, trim(request.message()), dueAt, now);
            repository.event(id, "SUPPLEMENT_REQUESTED", admin.adminId(), reason, now);
            notify(row, "RESIDENCE_SUPPLEMENT_REQUESTED", "거주 인증 보완 요청",
                    row.apartmentName() + " 거주 인증 증빙을 보완해 주세요. " + reasonLine(reason, request.message())
                            + " " + DATE.format(dueAt) + "까지 다시 내지 않으면 신청이 취소됩니다.",
                    "supplement:" + row.round());
            return null;
        });
        return detail(repository.find(id).orElseThrow());
    }

    public AdminDetail approve(AdminPrincipal admin, UUID id, Approve request) {
        IdentityVerificationFlow flow = flow();
        requireReviewer(admin);
        if (!request.nameMatched() || !request.addressMatched() || !request.recentIssued() || !request.issuerVerified()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        tx(() -> {
            Instant now = clock.instant();
            Row row = lockDecidable(id);
            if (!repository.identityClaimed(id)) {
                throw conflict();
            }
            // 회원당 유효 인증 1개(PM-025 #3): 먼저 기존 인증을 내려야 부분 UNIQUE에 걸리지 않는다.
            repository.lockApproved(row.memberId()).ifPresent(previous -> {
                repository.revoke(previous.id(), EndReason.REPLACED, null, null, now);
                repository.event(previous.id(), "REVOKED", admin.adminId(), EndReason.REPLACED.name(), now);
            });
            Instant validUntil = now.plus(properties.badgeValidity());
            repository.approve(id, admin.adminId(), validUntil, now);
            flow.finalizeResidence(id, now);
            repository.fileIds(id).forEach(fileId -> files.scheduleRetention(fileId, now));
            repository.event(id, "APPROVED", admin.adminId(), null, now);
            notify(row, "RESIDENCE_APPROVED", "거주 인증 완료",
                    row.apartmentName() + " 거주 인증이 승인됐어요. " + DATE.format(validUntil) + "까지 표시됩니다.",
                    "approved");
            return null;
        });
        return detail(repository.find(id).orElseThrow());
    }

    public AdminDetail reject(AdminPrincipal admin, UUID id, Reject request) {
        IdentityVerificationFlow flow = flow();
        requireReviewer(admin);
        tx(() -> {
            Instant now = clock.instant();
            Row row = lockDecidable(id);
            String reason = request.reasonCode().name();
            repository.reject(id, admin.adminId(), reason, trim(request.message()), request.nameMatched(),
                    request.addressMatched(), request.recentIssued(), request.issuerVerified(), now);
            if (repository.identityClaimed(id)) {
                flow.finalizeResidence(id, now);
            }
            repository.fileIds(id).forEach(fileId -> files.scheduleRetention(fileId, now));
            repository.event(id, "REJECTED", admin.adminId(), reason, now);
            notify(row, "RESIDENCE_REJECTED", "거주 인증 반려",
                    row.apartmentName() + " 거주 인증이 반려됐어요. " + reasonLine(reason, request.message()),
                    "rejected");
            return null;
        });
        return detail(repository.find(id).orElseThrow());
    }

    /** 부정 의심 등 심사자 회수. 리뷰의 "작성 당시 인증"까지 없앤다. 이미 끝난 인증에도 쓸 수 있다. */
    public AdminDetail revoke(AdminPrincipal admin, UUID id, AdminRevoke request) {
        flow();
        requireReviewer(admin);
        tx(() -> {
            Instant now = clock.instant();
            Row row = lockForAdmin(id, false);
            if (row.endReason() == EndReason.ADMIN_REVOKED) {
                return null;
            }
            if (row.approvedAt() == null) {
                throw conflict();
            }
            String reason = request.reasonCode().name();
            repository.revoke(id, EndReason.ADMIN_REVOKED, reason, trim(request.message()), now);
            repository.event(id, "REVOKED", admin.adminId(), reason, now);
            notify(row, "RESIDENCE_REVOKED", "거주 인증 회수",
                    row.apartmentName() + " 거주 인증이 회수됐어요. " + reasonLine(reason, request.message()),
                    "revoked");
            return null;
        });
        return detail(repository.find(id).orElseThrow());
    }

    // ---- 주기 작업(ResidenceApplicationLifecycleScheduler) ----

    public int expireDue() {
        return tx(() -> repository.expireDue(clock.instant()));
    }

    /** 만료 14일 전 안내. 같은 인증에는 한 번만 간다(알림 멱등 키). */
    public int notifyExpiring() {
        Instant now = clock.instant();
        List<Expiring> rows = repository.expiringBetween(now, now.plus(properties.expiryNotice()));
        rows.forEach(row -> tx(() -> {
            notifier.send(row.memberId(), "RESIDENCE_EXPIRING", "거주 인증 만료 예정",
                    "거주 인증이 " + DATE.format(row.validUntil()) + "에 만료돼요. 계속 표시하려면 다시 인증해 주세요.",
                    "residence:" + row.id() + ":expiring");
            return null;
        }));
        return rows.size();
    }

    /** 보완 기한이 지난 신청을 취소한다(원본·이름 즉시 파기). 실패한 행은 다음 주기에 다시 고른다. */
    public int cancelOverdueSupplements() {
        int canceled = 0;
        for (UUID id : repository.supplementOverdue(clock.instant(), BATCH)) {
            try {
                Boolean done = tx(() -> {
                    Instant now = clock.instant();
                    Row row = lockForAdmin(id, false);
                    if (row.status() != Status.SUPPLEMENT_REQUESTED || row.supplementDueAt().isAfter(now)) {
                        return false;
                    }
                    cancelLocked(row, now);
                    return true;
                });
                if (Boolean.TRUE.equals(done)) {
                    canceled++;
                }
            } catch (RuntimeException exception) {
                log.warn("[residence-verification] 보완 기한 초과 취소에 실패했습니다. 다음 주기에 다시 시도합니다. type={}",
                        exception.getClass().getSimpleName());
            }
        }
        return canceled;
    }

    public int scheduleUnlinkedFiles() {
        Instant now = clock.instant();
        return tx(() -> repository.scheduleUnlinkedFiles(now.minus(evidence.abandonedUploadGrace()), now));
    }

    // ---- 내부 ----

    private void cancelLocked(Row row, Instant now) {
        repository.cancel(row.id(), now);
        repository.fileIds(row.id()).forEach(fileId -> files.destroySoon(fileId, DestroyReason.CANCELED));
        if (repository.identityClaimed(row.id())) {
            flow().cancelResidence(row.id());
        }
        repository.event(row.id(), "CANCELED", null, null, now);
    }

    private AdminDetail detail(Row row) {
        return new AdminDetail(view(row), row.memberId(), row.nickname(), row.memberActive(), row.apartmentAddress(),
                row.identityRequestId(), repository.identityClaimed(row.id()), row.reviewerAdminId(),
                row.nameMatched(), row.addressMatched(), row.recentIssued(), row.issuerVerified(),
                repository.files(row.id(), clock.instant()), repository.events(row.id()));
    }

    private static ApplicationView view(Row row) {
        return new ApplicationView(row.id(), row.apartmentId(), row.apartmentName(), row.documentType(), row.status(),
                row.round(), row.reasonCode(), row.reasonMessage(), row.supplementDueAt(), row.submittedAt(),
                row.decidedAt(), row.approvedAt(), row.validUntil(), row.endedAt(), row.endReason());
    }

    private void requireActive(long memberId) {
        if (!repository.lockMember(memberId).orElse(false)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
    }

    /** 다른 회원의 신청은 없는 것과 같다(404). */
    private Row owned(long memberId, UUID id) {
        return repository.lock(id)
                .filter(row -> row.memberId() == memberId)
                .orElseThrow(ResidenceApplicationService::notFound);
    }

    /** 회원, 신청 순으로 잠근다. 결정(보완·승인·반려)은 탈퇴 유예 중인 회원이면 409다. */
    private Row lockForAdmin(UUID id, boolean requireActiveMember) {
        long memberId = repository.find(id).orElseThrow(ResidenceApplicationService::notFound).memberId();
        boolean active = repository.lockMember(memberId).orElse(false);
        if (requireActiveMember && !active) {
            throw conflict();
        }
        return repository.lock(id).orElseThrow(ResidenceApplicationService::notFound);
    }

    private Row lockDecidable(UUID id) {
        Row row = lockForAdmin(id, true);
        if (!Status.DECIDABLE.contains(row.status())) {
            throw conflict();
        }
        return row;
    }

    private void requireFiles(long memberId, List<Long> fileIds, Instant now) {
        if (repository.lockSubmittableFiles(memberId, fileIds, now) != fileIds.size()) {
            throw conflict();
        }
    }

    private void requireReviewer(AdminPrincipal admin) {
        if (admin == null || admin.adminId() == null || !evidence.isReviewer(admin.adminId())) {
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_REVIEWER_REQUIRED);
        }
    }

    private IdentityVerificationFlow flow() {
        IdentityVerificationFlow flow = identity.getIfAvailable();
        if (!evidence.enabled() || flow == null) {
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE);
        }
        return flow;
    }

    private void notify(Row row, String type, String title, String body, String keySuffix) {
        notifier.send(row.memberId(), type, title, body, "residence:" + row.id() + ":" + keySuffix);
    }

    private <T> T tx(Supplier<T> work) {
        return transaction.execute(status -> work.get());
    }

    private static List<Long> distinct(List<Long> fileIds) {
        List<Long> distinct = fileIds.stream().distinct().toList();
        if (distinct.size() != fileIds.size()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return distinct;
    }

    private static String trim(String message) {
        return message == null || message.isBlank() ? null : message.strip();
    }

    static String reasonLine(String reasonCode, String message) {
        String label = switch (reasonCode) {
            case "UNREADABLE" -> "증빙을 알아보기 어려워요";
            case "UNMASKED_SENSITIVE" -> "가려야 할 정보가 보여요";
            case "MISSING_INFO" -> "이름·주소·발급 시점·발행기관 중 보이지 않는 항목이 있어요";
            case "IDENTITY_REVERIFY" -> "본인확인을 다시 해 주세요";
            case "NAME_MISMATCH" -> "이름이 본인확인 결과와 달라요";
            case "NAME_MISSING" -> "이름이 보이지 않아요";
            case "FAMILY_NAME" -> "본인 명의가 아니에요";
            case "ADDRESS_MISMATCH" -> "주소가 단지와 달라요";
            case "OUTDATED" -> "최근 3개월 안의 자료가 아니에요";
            case "ISSUER_INVALID" -> "발행기관을 확인할 수 없어요";
            case "REUSE_SUSPECTED" -> "다른 신청에 쓰인 자료로 보여요";
            default -> "운영 기준에 맞지 않아요";
        };
        String detail = trim(message);
        return "사유: " + label + (detail == null ? "." : " - " + detail);
    }

    private static BusinessException conflict() {
        return new BusinessException(ErrorCode.RESIDENCE_APPLICATION_STATE_CONFLICT);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.RESIDENCE_APPLICATION_NOT_FOUND);
    }
}
