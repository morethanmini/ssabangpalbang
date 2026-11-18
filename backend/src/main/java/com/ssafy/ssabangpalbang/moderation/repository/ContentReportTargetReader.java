package com.ssafy.ssabangpalbang.moderation.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignFeedItem;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.chat.port.StudyMembershipPort;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.listing.dto.PublicListingItem;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.partner.repository.PartnerProfileRepository;
import com.ssafy.ssabangpalbang.partner.service.PartnerReadinessService;
import com.ssafy.ssabangpalbang.review.domain.ReviewTag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 신고 대상이 신고자에게 보이는지 확인하고, 피신고자와 신고 당시 내용을 읽는다.
 *
 * <p>각 도메인의 공개 규칙과 같은 조건을 쓴다. 신고자가 볼 수 없는 대상은 없는 것과 같게
 * {@link Optional#empty()}를 돌려 대상 존재 여부가 드러나지 않게 한다.
 */
@Repository
@RequiredArgsConstructor
public class ContentReportTargetReader {

    private static final ObjectMapper RESULT_JSON = new ObjectMapper();
    private static final String CATEGORY_PART = "CATEGORY:";

    private final JdbcClient jdbc;
    private final StudyMembershipPort studyMembershipPort;
    private final CampaignAppService campaigns;
    private final ListingAppService listings;
    private final PartnerReadinessService partners;
    private final PartnerProfileRepository partnerProfiles;

    /** targetPart는 AI 리포트의 문구 위치다(없으면 빈 문자열). */
    public Optional<Target> read(
            ContentReportTargetType type,
            Long targetId,
            String targetPart,
            Long reporterId
    ) {
        return switch (type) {
            case POST -> readPost(targetId);
            case COMMENT -> readComment(targetId);
            case CHAT_MESSAGE -> readChatMessage(targetId, reporterId);
            case MEMBER_REVIEW -> readMemberReview(targetId);
            case AI_REPORT -> readAiReport(targetId, targetPart, reporterId);
            case CHATBOT_ANSWER -> readChatbotAnswer(targetId, reporterId);
            case APARTMENT_REVIEW -> readApartmentReview(targetId);
            case MESSAGE -> readMessage(targetId, reporterId);
            case PRESALE_CAMPAIGN -> readPresaleCampaign(targetId);
            case PARTNER_PROFILE -> readPartnerProfile(targetId);
            case PROPERTY_LISTING -> readPropertyListing(targetId);
        };
    }

    /**
     * BM 광고는 앱 공개 조회(노출 플래그·승인·사업자 상태)를 그대로 거친다. 사업자는 회원이 아니라 피신고자가 없다.
     * 광고주가 나중에 소재를 고쳐도 알 수 있게 신고 당시 소재 버전을 남긴다.
     */
    private Optional<Target> readPresaleCampaign(Long campaignId) {
        return visible(() -> campaigns.detail(campaignId)).map(detail -> {
            CampaignFeedItem ad = detail.advertisement();
            return new Target(null, bmSnapshot(ad.advertiserName(), ad.title(), "소재 " + ad.revision(), ad.description()));
        });
    }

    private Optional<Target> readPropertyListing(Long listingId) {
        return visible(() -> listings.detail(listingId)).map(detail -> {
            PublicListingItem item = detail.item();
            return new Target(null, bmSnapshot(item.officeName(), item.title(), "매물 " + item.revision(), item.apartmentName()));
        });
    }

    /** 문의 접수와 같은 적격 판정(CurrentInquiryRecipientAccess)을 쓴다. 앱 제휴 목록은 아직 꺼져 있다. */
    private Optional<Target> readPartnerProfile(Long profileId) {
        if (!partners.assess(profileId).candidateEligible()) {
            return Optional.empty();
        }
        return partnerProfiles.findReadiness(profileId).map(row -> new Target(null, bmSnapshot(
                row.getBusinessName(),
                row.getContent().displayName(),
                null,
                row.getContent().introduction()
        )));
    }

    /** 앱 공개 조회가 404면 신고자에게도 없는 것과 같다. */
    private static <T> Optional<T> visible(Supplier<T> publicRead) {
        try {
            return Optional.of(publicRead.get());
        } catch (BusinessException notVisible) {
            return Optional.empty();
        }
    }

    /** "사업자 · 제목 (버전)" 다음 줄에 본문. 빈 값은 뺀다. */
    private static String bmSnapshot(String business, String title, String version, String body) {
        String head = Stream.of(business, title).filter(Objects::nonNull).collect(Collectors.joining(" · "))
                + (version == null ? "" : " (" + version + ")");
        return body == null || body.isBlank() ? head : head + "\n\n" + body;
    }

    /** 받은 사람만 쪽지를 신고할 수 있다. 남의 쪽지·쪽지가 아닌 알림은 없는 것과 같게 비어 있다. */
    private Optional<Target> readMessage(Long notificationId, Long reporterId) {
        return jdbc.sql("""
                        SELECT actor_id, body
                        FROM notification
                        WHERE id = :id
                          AND type = 'MESSAGE'
                          AND recipient_id = :reporterId
                          AND actor_id IS NOT NULL
                        """)
                .param("id", notificationId)
                .param("reporterId", reporterId)
                .query((rs, row) -> new Target(
                        rs.getLong("actor_id"),
                        rs.getString("body")
                ))
                .optional();
    }

    /** 공개 리뷰만 신고할 수 있다(ApartmentReviewRepository 공개 목록과 같은 조건). */
    private Optional<Target> readApartmentReview(Long reviewId) {
        return jdbc.sql("""
                        SELECT member_id, rating, content
                        FROM apartment_review
                        WHERE id = :id AND status = 'PUBLISHED'
                        """)
                .param("id", reviewId)
                .query((rs, row) -> new Target(
                        rs.getLong("member_id"),
                        rs.getString("content") == null
                                ? "별점 " + rs.getBigDecimal("rating")
                                : "별점 " + rs.getBigDecimal("rating") + "\n\n" + rs.getString("content")
                ))
                .optional();
    }

    private Optional<Target> readPost(Long postId) {
        return jdbc.sql("""
                        SELECT author_id, title, content
                        FROM post
                        WHERE id = :id AND deleted_at IS NULL AND status = 'ACTIVE'
                        """)
                .param("id", postId)
                .query((rs, row) -> new Target(
                        (Long) rs.getObject("author_id"),
                        rs.getString("content") == null
                                ? rs.getString("title")
                                : rs.getString("title") + "\n\n" + rs.getString("content")
                ))
                .optional();
    }

    private Optional<Target> readComment(Long commentId) {
        return jdbc.sql("""
                        SELECT c.author_id, c.content
                        FROM post_comment c
                        JOIN post p ON p.id = c.post_id
                        WHERE c.id = :id
                          AND c.deleted_at IS NULL
                          AND c.hidden_at IS NULL
                          AND p.deleted_at IS NULL
                          AND p.status = 'ACTIVE'
                        """)
                .param("id", commentId)
                .query((rs, row) -> new Target(
                        (Long) rs.getObject("author_id"),
                        rs.getString("content")
                ))
                .optional();
    }

    /** 시스템 메시지(sender_id 없음)는 신고 대상이 아니다. */
    private Optional<Target> readChatMessage(Long messageId, Long reporterId) {
        return jdbc.sql("""
                        SELECT study_id, sender_id, content
                        FROM chat_message
                        WHERE id = :id
                          AND deleted_at IS NULL
                          AND sender_id IS NOT NULL
                        """)
                .param("id", messageId)
                .query((rs, row) -> new ChatRow(
                        rs.getLong("study_id"),
                        rs.getLong("sender_id"),
                        rs.getString("content")
                ))
                .optional()
                .filter(chat -> studyMembershipPort.isStudyMember(chat.studyId(), reporterId))
                .map(chat -> new Target(chat.senderId(), chat.content()));
    }

    /**
     * 평가 목록 공개 범위(공개 상태·피평가자 활성, MemberReviewQueryService)와 같다. 피신고자는 작성자다.
     * 태그·좋아요만 있는 평가도 판정 근거가 남도록 스냅샷에 태그 라벨·좋아요·본문을 함께 남긴다.
     */
    private Optional<Target> readMemberReview(Long reviewId) {
        return jdbc.sql("""
                        SELECT r.reviewer_id,
                               r.liked,
                               r.content,
                               (
                                   SELECT string_agg(t.tag_code, ',' ORDER BY t.id)
                                   FROM member_review_tag t
                                   WHERE t.review_id = r.id
                               ) AS tag_codes
                        FROM member_review r
                        JOIN member m ON m.id = r.reviewee_id
                        WHERE r.id = :id
                          AND r.status = 'PUBLISHED'
                          AND m.status = 'ACTIVE'
                          AND m.deleted_at IS NULL
                        """)
                .param("id", reviewId)
                .query((rs, row) -> new Target(
                        rs.getLong("reviewer_id"),
                        memberReviewSnapshot(
                                rs.getString("tag_codes"),
                                rs.getBoolean("liked"),
                                rs.getString("content")
                        )
                ))
                .optional();
    }

    /** "태그: 라벨1, 라벨2"(태그 없으면 생략) + "좋아요: 예|아니오" + 본문이 있으면 빈 줄 뒤 본문. */
    static String memberReviewSnapshot(String tagCodes, boolean liked, String content) {
        StringBuilder text = new StringBuilder();
        if (tagCodes != null && !tagCodes.isEmpty()) {
            text.append("태그: ")
                    .append(Arrays.stream(tagCodes.split(","))
                            .map(code -> ReviewTag.findByCode(code)
                                    .map(ReviewTag::getLabel)
                                    .orElse(code))
                            .collect(Collectors.joining(", ")))
                    .append('\n');
        }
        text.append("좋아요: ").append(liked ? "예" : "아니오");
        if (content != null && !content.isEmpty()) {
            text.append("\n\n").append(content);
        }
        return text.toString();
    }

    /**
     * ReportStatusService의 열람 규칙과 같다: 완료 리포트는 누구나, 그 전엔 스터디장·활성 멤버만.
     * 리포트가 다시 생성돼도 신고 내용을 알 수 있게 신고한 위치의 문구와 생성 정보를 함께 남긴다.
     */
    private Optional<Target> readAiReport(Long reportId, String targetPart, Long reporterId) {
        return jdbc.sql("""
                        SELECT r.result_json::text AS result_json,
                               r.generation_json::text AS generation_json
                        FROM report r
                        WHERE r.id = :id
                          AND (
                              r.status = 'DONE'
                              OR EXISTS (
                                  SELECT 1
                                  FROM study s
                                  WHERE s.id = r.study_id
                                    AND s.deleted_at IS NULL
                                    AND (
                                        s.leader_id = :memberId
                                        OR EXISTS (
                                            SELECT 1
                                            FROM study_member sm
                                            WHERE sm.study_id = s.id
                                              AND sm.member_id = :memberId
                                              AND sm.status = 'ACTIVE'
                                        )
                                    )
                              )
                          )
                        """)
                .param("id", reportId)
                .param("memberId", reporterId)
                .query((rs, row) -> new Target(
                        null,
                        aiReportPart(rs.getString("result_json"), targetPart),
                        rs.getString("generation_json")
                ))
                .optional();
    }

    /**
     * 전체(빈 위치)는 제목과 요약, SUMMARY는 요약, CATEGORY:분야는 그 분야 요약과 참여자 의견이다.
     * 결과가 없거나 위치를 찾지 못하면 null이다.
     */
    private static String aiReportPart(String resultJson, String targetPart) {
        String text = aiReportText(resultJson, targetPart);
        return text == null ? null : AI_REPORT_SNAPSHOT_LABEL + "\n" + text;
    }

    /**
     * AI-014 AC2(P11-D4): 신고 스냅샷에서 AI가 만든 문장임을 밝힌다. 참여자 의견도 원문이 아니라 AI 요약이다.
     * 사용자 원문(기록)은 스냅샷에 넣지 않는다.
     */
    static final String AI_REPORT_SNAPSHOT_LABEL = "[AI 생성 리포트]";
    static final String CHATBOT_ANSWER_SNAPSHOT_LABEL = "[AI 생성 답변]";
    private static final String OPINION_SUMMARY_SUFFIX = " 의견(AI 요약)";

    private static String aiReportText(String resultJson, String targetPart) {
        if (resultJson == null) return null;
        JsonNode result;
        try {
            result = RESULT_JSON.readTree(resultJson);
        } catch (Exception exception) {
            throw new IllegalStateException("리포트 결과를 읽지 못했습니다.", exception);
        }
        if (targetPart.isEmpty()) {
            return result.path("title").asText() + "\n\n" + result.path("summary").asText();
        }
        if (targetPart.equals("SUMMARY")) {
            return result.path("summary").asText();
        }
        if (!targetPart.startsWith(CATEGORY_PART)) return null;
        String name = targetPart.substring(CATEGORY_PART.length());
        for (JsonNode category : result.path("categories")) {
            if (!name.equals(category.path("category").asText())) continue;
            StringBuilder text = new StringBuilder(category.path("summary").asText());
            for (JsonNode opinion : category.path("participantOpinions")) {
                text.append(text.isEmpty() ? "" : "\n")
                        .append(opinion.path("participantLabel").asText())
                        .append(OPINION_SUMMARY_SUFFIX)
                        .append(": ")
                        .append(opinion.path("summary").asText());
            }
            return text.toString();
        }
        return null;
    }

    /** 내 대화방의 AI 답변만 신고할 수 있다. 답변 작성자는 사람이 아니라 피신고자가 없다. */
    private Optional<Target> readChatbotAnswer(Long messageId, Long reporterId) {
        return jdbc.sql("""
                        SELECT m.content, m.generation_json::text AS generation_json
                        FROM chatbot_message m
                        JOIN chatbot_conversation c ON c.id = m.conversation_id
                        WHERE m.id = :id
                          AND m.role = 'ASSISTANT'
                          AND m.status = 'COMPLETED'
                          AND c.member_id = :memberId
                        """)
                .param("id", messageId)
                .param("memberId", reporterId)
                .query((rs, row) -> new Target(
                        null,
                        CHATBOT_ANSWER_SNAPSHOT_LABEL + "\n" + rs.getString("content"),
                        rs.getString("generation_json")
                ))
                .optional();
    }

    /** ownerId는 피신고자 회원 ID(없으면 null), snapshot은 신고 당시 내용(없으면 null). */
    public record Target(Long ownerId, String snapshot, String generationSnapshotJson) {
        public Target(Long ownerId, String snapshot) {
            this(ownerId, snapshot, null);
        }
    }

    private record ChatRow(Long studyId, Long senderId, String content) {
    }
}
