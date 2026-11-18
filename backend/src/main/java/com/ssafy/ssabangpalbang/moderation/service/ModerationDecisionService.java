package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.chat.domain.ChatMessage;
import com.ssafy.ssabangpalbang.chat.dto.ChatMessageBroadcastResponse;
import com.ssafy.ssabangpalbang.chat.dto.ChatSenderResponse;
import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastEvent;
import com.ssafy.ssabangpalbang.chat.repository.ChatMessageRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationResult;
import com.ssafy.ssabangpalbang.moderation.dto.request.ModerationDecisionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.ModerationDecisionResponse;
import com.ssafy.ssabangpalbang.moderation.repository.ModerationDecisionRepository;
import com.ssafy.ssabangpalbang.moderation.repository.ModerationDecisionRepository.Decision;
import com.ssafy.ssabangpalbang.moderation.repository.ModerationDecisionRepository.NewDecision;
import com.ssafy.ssabangpalbang.moderation.repository.ModerationDecisionRepository.OpenReport;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction.DELETE;
import static com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction.HIDE;
import static com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction.NONE;
import static com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction.RESTORE;

/**
 * 신고 판정(BE-022). 대상 하나의 열린 신고를 한 번에 조치·기각으로 닫고, 콘텐츠 조치와 판정 기록, 안내 알림을 한 트랜잭션에서 한다.
 *
 * <p>회원 제재는 PM-009대로 콘텐츠 조치와 별개라 {@link MemberSanctionService}로 따로 부른다. 숨김 되돌리기(RESTORE)는
 * 이의제기 인용처럼 열린 신고가 없어도 할 수 있다. 댓글 숨김과 공개 리포트(공개본) 숨김은 BE-027이다. HOT·검색·별점은
 * 조회 때마다 상태로 다시 세므로 따로 갱신할 파생물이 없다.
 */
@Service
@RequiredArgsConstructor
public class ModerationDecisionService {

    /**
     * NONE은 모든 대상에 허용. 광고는 BM 상태 API(BE-043), 챗봇 답변·쪽지는 원문을 바꾸지 않는다. AI 리포트는 원본이 아니라
     * 살아 있는 공개본만 숨긴다(PM-001 D7). 채팅은 삭제가 이미 톰스톤이라 숨김을 따로 두지 않는다.
     */
    static final Map<ContentReportTargetType, Set<ModerationContentAction>> CONTENT_ACTIONS = Map.of(
            ContentReportTargetType.POST, EnumSet.of(HIDE, DELETE, RESTORE),
            ContentReportTargetType.COMMENT, EnumSet.of(HIDE, DELETE, RESTORE),
            ContentReportTargetType.AI_REPORT, EnumSet.of(HIDE, RESTORE),
            ContentReportTargetType.CHAT_MESSAGE, EnumSet.of(DELETE),
            ContentReportTargetType.APARTMENT_REVIEW, EnumSet.of(HIDE, RESTORE),
            ContentReportTargetType.MEMBER_REVIEW, EnumSet.of(HIDE, RESTORE)
    );

    private static final String APPEAL_GUIDE = "이의가 있으면 알림을 받은 날부터 14일 안에 앱의 문의하기로 알려 주세요.";

    private final ModerationDecisionRepository repository;
    private final ChatMessageRepository chatMessages;
    private final MemberRepository members;
    private final ApplicationEventPublisher events;
    private final ModerationNotifier notifier;
    private final Clock clock;

    @Transactional
    public ModerationDecisionResponse decide(
            AdminPrincipal admin,
            AdminPermission scope,
            ContentReportTargetType type,
            Long targetId,
            ModerationDecisionRequest request
    ) {
        AdminModerationQueryService.requireInScope(scope, type);
        ModerationContentAction action = request.contentAction();
        if (action != NONE && !CONTENT_ACTIONS.getOrDefault(type, Set.of()).contains(action)) {
            throw new BusinessException(ErrorCode.MODERATION_ACTION_NOT_ALLOWED);
        }

        // 복구는 숨김을 되돌리는 판정이라 그 사이 들어온 열린 신고를 "조치함"으로 닫지 않는다. 그 신고는 다음 판정이 처리한다.
        List<OpenReport> open = action == RESTORE ? List.of() : repository.lockOpenReports(type, targetId);
        if (open.isEmpty()) {
            if (!repository.hasReport(type, targetId)) {
                throw new BusinessException(ErrorCode.CONTENT_REPORT_NOT_FOUND);
            }
            if (action != RESTORE) {
                throw new BusinessException(ErrorCode.CONTENT_REPORT_ALREADY_DECIDED);
            }
        }
        if (action != NONE && !applyContentAction(type, targetId, action)) {
            throw new BusinessException(ErrorCode.MODERATION_CONTENT_STATE_CONFLICT);
        }

        Decision decision = repository.insert(new NewDecision(
                type,
                targetId,
                request.result(),
                action,
                request.reasonCode(),
                request.normalizedPublicReason(),
                request.normalizedInternalMemo(),
                open.size(),
                admin.adminId(),
                admin.loginId()
        ));
        repository.closeReports(open.stream().map(OpenReport::id).toList(), request.result(), decision.id());

        if (action != RESTORE) {
            notifyReporters(open, decision.id(), type, request.result());
        }
        if (action != NONE) {
            open.stream().map(OpenReport::ownerId).filter(Objects::nonNull).findFirst()
                    .or(() -> repository.findOwnerId(type, targetId))
                    .ifPresent(ownerId -> notifyOwner(ownerId, decision.id(), type, request));
        }
        return new ModerationDecisionResponse(
                decision.id(), type, targetId, request.result(), action, open.size(), decision.createdAt());
    }

    private boolean applyContentAction(ContentReportTargetType type, Long targetId, ModerationContentAction action) {
        if (type == ContentReportTargetType.CHAT_MESSAGE) {
            return deleteChatMessage(targetId);
        }
        return repository.applyContentAction(type, targetId, action);
    }

    /** 본인 삭제(ChatRestService.deleteMessage)와 같이 톰스톤으로 남기고 커밋 뒤 열린 채팅방에 삭제를 전파한다. */
    private boolean deleteChatMessage(Long messageId) {
        Optional<ChatMessage> found = chatMessages.findById(messageId).filter(message -> !message.isDeleted());
        found.ifPresent(message -> {
            message.markDeleted(clock.instant());
            ChatSenderResponse sender = message.getSenderId() == null
                    ? null
                    : members.findById(message.getSenderId()).map(ChatSenderResponse::from).orElse(null);
            events.publishEvent(new ChatMessageBroadcastEvent(ChatMessageBroadcastResponse.deleted(message, sender)));
        });
        return found.isPresent();
    }

    /** 신고자에게는 결과만 알린다(PM-010). 자동 점검 신고·탈퇴 신고자는 받는 사람이 없다. */
    private void notifyReporters(List<OpenReport> open, Long decisionId, ContentReportTargetType type, ModerationResult result) {
        String label = ModerationNotifier.targetLabel(type);
        String title = result == ModerationResult.ACTIONED ? "신고한 내용을 조치했어요" : "신고 검토 결과를 알려드려요";
        String body = result == ModerationResult.ACTIONED
                ? "신고해 주신 " + label + "에 운영 정책에 따른 조치를 했어요. 알려 주셔서 고마워요."
                : "신고해 주신 " + label + "은(는) 운영 정책 위반으로 보기 어려워 그대로 두었어요.";
        open.stream().map(OpenReport::reporterId).filter(Objects::nonNull).distinct().forEach(reporterId ->
                notifier.send(reporterId, "REPORT_RESULT", title, body, "REPORT_RESULT:" + decisionId + ":" + reporterId));
    }

    /** 작성자에게 조치 내용·사유·이의제기 경로를 알린다. 신고자 정보는 넣지 않는다. */
    private void notifyOwner(Long ownerId, Long decisionId, ContentReportTargetType type, ModerationDecisionRequest request) {
        String label = ModerationNotifier.targetLabel(type);
        // AI 리포트는 작성자가 없고 공개를 요청한 스터디장이 받는다.
        String what = type == ContentReportTargetType.AI_REPORT
                ? "공개하신 AI 리포트 공개본 1건"
                : "작성하신 " + label + " 1건";
        String title;
        String body;
        if (request.contentAction() == RESTORE) {
            title = label + " 다시 공개 안내";
            body = what + "을 다시 공개했어요.";
        } else {
            title = label + " 운영 조치 안내";
            body = "운영 정책에 따라 " + what + "을 "
                    + (request.contentAction() == HIDE ? "숨겼어요. " : "삭제했어요. ")
                    + ModerationNotifier.reasonLine(request.reasonCode(), request.normalizedPublicReason()) + ". "
                    + APPEAL_GUIDE;
        }
        notifier.send(ownerId, "CONTENT_ACTION", title, body, "CONTENT_ACTION:" + decisionId);
    }
}
