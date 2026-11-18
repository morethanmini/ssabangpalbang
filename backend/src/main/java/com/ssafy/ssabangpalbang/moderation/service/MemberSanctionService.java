package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionReleaseRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberSanctionResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.MyMemberSanctionsResponse;
import com.ssafy.ssabangpalbang.moderation.repository.MemberSanctionRepository;
import com.ssafy.ssabangpalbang.moderation.repository.MemberSanctionRepository.NewSanction;
import com.ssafy.ssabangpalbang.moderation.repository.MemberSanctionRepository.Row;
import com.ssafy.ssabangpalbang.moderation.repository.ModerationDecisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 회원 제재 부과·조기 해제·이력 조회(BE-022·BE-026, PM-009). COMMUNITY 관리자만 부른다(경로 규칙). 판정과 별개로 부른다.
 *
 * <p>소통 제한은 부과 시각부터 정해진 시간(기본 168시간)이고, 이미 제한 중이면 기존 종료 시각에 이어 붙인다(#5).
 * 쓰기 차단은 BE-025(110)다. 만료는 요청마다 종료 시각으로 판정해 정리 작업이 없다.
 */
@Service
@RequiredArgsConstructor
public class MemberSanctionService {

    static final String POLICY_VERSION = "PM-009 v1";
    private static final DateTimeFormatter KST = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ModerationNotifier.SEOUL);
    private static final String APPEAL_GUIDE = "이의가 있으면 알림을 받은 날부터 14일 안에 앱의 문의하기로 알려 주세요.";

    private final MemberSanctionRepository repository;
    private final ModerationDecisionRepository decisions;
    private final ModerationNotifier notifier;
    private final Clock clock;

    /** PM-009 기간. 바꾸면 POLICY_VERSION도 올린다. */
    @Value("${ssabangpalbang.moderation.restriction-hours:168}")
    private long restrictionHours;

    @Transactional
    public MemberSanctionResponse impose(AdminPrincipal admin, Long memberId, MemberSanctionRequest request) {
        if (!repository.lockActiveMember(memberId)) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        if (request.decisionId() != null && !decisions.exists(request.decisionId())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "관련 판정을 찾을 수 없습니다.");
        }
        Instant now = clock.instant();
        boolean restriction = request.type() == MemberSanctionType.COMMUNICATION_RESTRICTION;
        // 지금 이어진 제한의 끝에 붙인다. 조기 해제로 공백이 생겨 시작 전 제한만 남았으면 지금 시작한다(PM-009 #5 "제한 중 재위반").
        Instant startsAt = restriction ? repository.findRestrictedUntil(memberId, now).orElse(now) : now;
        Row row = repository.insert(new NewSanction(
                memberId,
                request.type(),
                request.reasonCode(),
                request.normalizedPublicReason(),
                request.normalizedInternalMemo(),
                request.decisionId(),
                startsAt,
                restriction ? startsAt.plus(Duration.ofHours(restrictionHours)) : null,
                admin.adminId(),
                admin.loginId(),
                POLICY_VERSION
        ));
        notifyMember(row);
        return toResponse(row, now);
    }

    /**
     * 제재 1건을 조기 해제한다(BE-026, PM-009). 경고·이미 끝난 제한도 이의 인용을 남기려고 해제할 수 있다.
     * 이어 붙은 다른 제한은 고치지 않는다(PM-009 "기존 제한을 고치지 않는다"). 앞 제한만 풀리면 뒤 제한은 원래 시작 시각까지 공백이 생긴다.
     */
    @Transactional
    public MemberSanctionResponse release(AdminPrincipal admin, Long memberId, Long sanctionId, MemberSanctionReleaseRequest request) {
        // 부과와 같은 회원 행 잠금으로 한 줄로 세운다. 안 그러면 동시 부과가 커밋 전 종료 시각에 이어 붙어 공백이 생긴다.
        repository.lockMember(memberId);
        Instant now = clock.instant();
        Row row = repository.release(memberId, sanctionId, now, admin.adminId(), request.releaseReason())
                .orElseThrow(() -> new BusinessException(repository.exists(memberId, sanctionId)
                        ? ErrorCode.MEMBER_SANCTION_ALREADY_RELEASED
                        : ErrorCode.MEMBER_SANCTION_NOT_FOUND));
        notifyRelease(row, request.appealAccepted(), now);
        return toResponse(row, now);
    }

    @Transactional(readOnly = true)
    public List<MemberSanctionResponse> list(Long memberId) {
        if (!repository.memberExists(memberId)) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        Instant now = clock.instant();
        return repository.findByMember(memberId).stream().map(row -> toResponse(row, now)).toList();
    }

    /**
     * 소통 쓰기 전에 부른다(BE-025). 정리 작업 없이 요청마다 종료 시각으로 판정해 제때 풀린다(PM-009 #2).
     * 앱은 data.restrictedUntil로 언제까지 막히는지 보여 준다.
     */
    @Transactional(readOnly = true)
    public void requireNotRestricted(Long memberId) {
        repository.findRestrictedUntil(memberId, clock.instant()).ifPresent(until -> {
            throw new BusinessException(ErrorCode.COMMUNICATION_RESTRICTED, Map.of("restrictedUntil", until));
        });
    }

    /** 내 제재 조회(BE-025, PM-009 #4). 내부 메모·관리자 정보는 빼고, 지금 제한 중이면 마지막 종료 시각을 같이 준다. */
    @Transactional(readOnly = true)
    public MyMemberSanctionsResponse listMine(Long memberId) {
        Instant now = clock.instant();
        return new MyMemberSanctionsResponse(
                repository.findRestrictedUntil(memberId, now).orElse(null),
                repository.findByMember(memberId).stream()
                        .map(row -> MyMemberSanctionsResponse.Item.from(row, isActive(row, now)))
                        .toList()
        );
    }

    private void notifyMember(Row row) {
        String reason = ModerationNotifier.reasonLine(row.reasonCode(), row.publicReason());
        String title;
        String body;
        if (row.type() == MemberSanctionType.WARNING) {
            title = "운영 정책 위반 경고 안내";
            body = reason + ". 같은 위반이 다시 확인되면 글·댓글·채팅 같은 소통 기능 쓰기가 제한될 수 있어요. " + APPEAL_GUIDE;
        } else {
            title = "소통 제한 안내";
            body = reason + ". " + KST.format(row.startsAt()) + "부터 " + KST.format(row.endsAt())
                    + "까지(한국 시간) 글·댓글·채팅·쪽지·리뷰 쓰기가 제한돼요. 조회와 신고·문의는 그대로 할 수 있어요. " + APPEAL_GUIDE;
        }
        notifier.send(row.memberId(), "MEMBER_SANCTION", title, body, "MEMBER_SANCTION:" + row.id());
    }

    /** 해제 사실과 이의 인용 여부, 남은 제한만 알린다(PM-009 통지). 해제 사유는 관리자 기록이라 넣지 않는다. */
    private void notifyRelease(Row released, boolean appealAccepted, Instant now) {
        String what = released.type() == MemberSanctionType.WARNING
                ? "경고를"
                : "소통 제한(" + KST.format(released.startsAt()) + "~" + KST.format(released.endsAt()) + ")을";
        String body = (appealAccepted ? "이의제기가 받아들여져 " : "운영 검토 결과 ") + what + " 해제했어요.";
        List<Row> remaining = repository.findByMember(released.memberId()).stream()
                .filter(row -> row.endsAt() != null && row.releasedAt() == null && now.isBefore(row.endsAt()))
                .toList();
        if (!remaining.isEmpty()) {
            // 이어진 구간 단위로 안내한다. 가운데가 풀려 공백이 생기면 지금 구간과 다음 구간을 따로 적는다.
            Optional<Instant> current = repository.findRestrictedUntil(released.memberId(), now);
            Instant after = current.orElse(now);
            Optional<Instant> next = remaining.stream().map(Row::startsAt).filter(start -> start.isAfter(after))
                    .min(Instant::compareTo);
            if (current.isPresent()) {
                body += " 다른 소통 제한은 그대로라 " + KST.format(current.get()) + "까지(한국 시간) 쓰기 제한이 이어져요.";
            }
            if (next.isPresent()) {
                Instant until = repository.findRestrictedUntil(released.memberId(), next.get()).orElseThrow();
                body += (current.isPresent() ? " 그 뒤 " : " 예정된 다른 소통 제한은 그대로라 ")
                        + KST.format(next.get()) + "부터 " + KST.format(until) + "까지(한국 시간) 쓰기가 제한돼요.";
            }
        } else if (released.type() == MemberSanctionType.COMMUNICATION_RESTRICTION) {
            body += " 지금부터 글·댓글·채팅·쪽지·리뷰를 다시 쓸 수 있어요.";
        }
        notifier.send(released.memberId(), "MEMBER_SANCTION_RELEASED", "제재 해제 안내", body,
                "MEMBER_SANCTION_RELEASED:" + released.id());
    }

    private static boolean isActive(Row row, Instant now) {
        return row.endsAt() != null
                && row.releasedAt() == null
                && !row.startsAt().isAfter(now)
                && now.isBefore(row.endsAt());
    }

    private static MemberSanctionResponse toResponse(Row row, Instant now) {
        boolean active = isActive(row, now);
        return new MemberSanctionResponse(
                row.id(),
                row.memberId(),
                row.type(),
                row.reasonCode(),
                row.publicReason(),
                row.internalMemo(),
                row.decisionId(),
                row.startsAt(),
                row.endsAt(),
                active,
                row.adminLoginId(),
                row.releasedAt(),
                row.releaseReason(),
                row.policyVersion(),
                row.createdAt()
        );
    }
}
