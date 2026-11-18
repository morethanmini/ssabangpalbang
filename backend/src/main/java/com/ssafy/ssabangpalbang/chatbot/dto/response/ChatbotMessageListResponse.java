package com.ssafy.ssabangpalbang.chatbot.dto.response;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotConversation;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessage;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageRole;
import com.ssafy.ssabangpalbang.chatbot.domain.ChatbotMessageStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public record ChatbotMessageListResponse(
        Long conversationId,
        ApartmentBody apartment,
        List<MessageBody> content,
        Long nextCursor,
        boolean hasNext,
        OffsetDateTime lastMessageAt,
        boolean hasResponseInProgress
) {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 근거 계약 버전. 응답 형식이 v1(필드 없음)과 구분되도록 assistant 메시지에만 싣는다. */
    static final String CONTRACT_VERSION = "2";

    public static ChatbotMessageListResponse from(
            ChatbotConversation conversation,
            Apartment apartment,
            List<MessageBody> content,
            Long nextCursor,
            boolean hasNext,
            boolean hasResponseInProgress
    ) {
        return new ChatbotMessageListResponse(
                conversation.getId(),
                new ApartmentBody(apartment.getId(), apartment.getName()),
                List.copyOf(content),
                nextCursor,
                hasNext,
                toSeoul(conversation.getLastMessageAt()),
                hasResponseInProgress
        );
    }

    public static MessageBody messageFrom(
            ChatbotMessage message,
            List<SourceBody> sources,
            Long apartmentId
    ) {
        return messageFrom(message, sources, apartmentId, List.of());
    }

    public static MessageBody messageFrom(
            ChatbotMessage message,
            List<SourceBody> sources,
            Long apartmentId,
            List<PhotoBody> photos
    ) {
        return messageFrom(message, sources, apartmentId, photos, null);
    }

    public static MessageBody messageFrom(
            ChatbotMessage message,
            List<SourceBody> sources,
            Long apartmentId,
            List<PhotoBody> photos,
            PlaceSearchBody placeSearch
    ) {
        return messageFrom(message, sources, apartmentId, photos, placeSearch, null);
    }

    /**
     * {@code aiGeneration}은 assistant 메시지의 AI 생성 표시(AI-014)다. 사용자 질문에는 싣지 않는다.
     */
    public static MessageBody messageFrom(
            ChatbotMessage message,
            List<SourceBody> sources,
            Long apartmentId,
            List<PhotoBody> photos,
            PlaceSearchBody placeSearch,
            AiGenerationResponse aiGeneration
    ) {
        List<SourceBody> enriched = sources.stream()
                .map(source -> source.withContext(apartmentId))
                .toList();
        return new MessageBody(
                message.getId(),
                message.getRole().name(),
                message.getContent(),
                message.getStatus().name(),
                message.getBasisType() == null
                        ? "NONE"
                        : message.getBasisType(),
                message.getBasisLabel(),
                evidenceStatusOf(message),
                message.getRole() == ChatbotMessageRole.ASSISTANT
                        ? CONTRACT_VERSION
                        : null,
                enriched,
                message.getFailReason(),
                message.getStatus() == ChatbotMessageStatus.FAILED,
                toSeoul(message.getCreatedAt()),
                toSeoul(message.getCompletedAt()),
                photos == null ? List.of() : List.copyOf(photos),
                message.getStatus() == ChatbotMessageStatus.COMPLETED ? placeSearch : null,
                message.getRole() == ChatbotMessageRole.ASSISTANT ? aiGeneration : null
        );
    }

    /**
     * 근거 상태를 저장된 상태·근거 유형에서 파생한다. 완료된 답변은 근거가 있으면 GROUNDED,
     * 없으면 NO_EVIDENCE, 실패는 UPSTREAM_ERROR다. 진행 중이면 null이다.
     */
    static String evidenceStatusOf(ChatbotMessage message) {
        if (message.getStatus() == ChatbotMessageStatus.FAILED) {
            return "UPSTREAM_ERROR";
        }
        if (message.getStatus() != ChatbotMessageStatus.COMPLETED) {
            return null;
        }
        String basisType = message.getBasisType();
        return basisType == null || "NONE".equals(basisType)
                ? "NO_EVIDENCE"
                : "GROUNDED";
    }

    private static OffsetDateTime toSeoul(Instant instant) {
        return instant == null
                ? null
                : instant.atZone(SEOUL).toOffsetDateTime();
    }

    public record ApartmentBody(Long apartmentId, String name) {
    }

    /**
     * 질문 전송 응답의 {@code ChatbotMessageCreateResponse.MessageBody}와 이름이 같아 OpenAPI에서 한쪽만
     * 남던 문제를 막으려고 스키마 이름을 따로 둔다(이력 메시지의 사진·장소·AI 생성 표시가 문서에 보이도록).
     */
    @Schema(name = "ChatbotHistoryMessage")
    public record MessageBody(
            Long messageId,
            String role,
            String content,
            String status,
            String basisType,
            String basisLabel,
            String evidenceStatus,
            String contractVersion,
            List<SourceBody> sources,
            String failReason,
            boolean retryable,
            OffsetDateTime createdAt,
            OffsetDateTime completedAt,
            List<PhotoBody> photos,
            PlaceSearchBody placeSearch,
            @Schema(description = "assistant 메시지의 AI 생성 표시(AI-014). 사용자 질문은 null. "
                    + "저장된 답변 생성 방식만으로 판정하며 기록이 없으면 UNKNOWN")
            AiGenerationResponse aiGeneration
    ) {

        /** AI 생성 표시가 없는 메시지(과거 호환)용이다. */
        public MessageBody(
                Long messageId,
                String role,
                String content,
                String status,
                String basisType,
                String basisLabel,
                String evidenceStatus,
                String contractVersion,
                List<SourceBody> sources,
                String failReason,
                boolean retryable,
                OffsetDateTime createdAt,
                OffsetDateTime completedAt,
                List<PhotoBody> photos,
                PlaceSearchBody placeSearch
        ) {
            this(messageId, role, content, status, basisType, basisLabel, evidenceStatus,
                    contractVersion, sources, failReason, retryable, createdAt, completedAt, photos,
                    placeSearch, null);
        }

        /** 장소 검색 결과가 없는 메시지(장소 질문이 아닌 답변)용이다. */
        public MessageBody(
                Long messageId,
                String role,
                String content,
                String status,
                String basisType,
                String basisLabel,
                String evidenceStatus,
                String contractVersion,
                List<SourceBody> sources,
                String failReason,
                boolean retryable,
                OffsetDateTime createdAt,
                OffsetDateTime completedAt,
                List<PhotoBody> photos
        ) {
            this(messageId, role, content, status, basisType, basisLabel, evidenceStatus,
                    contractVersion, sources, failReason, retryable, createdAt, completedAt, photos, null);
        }

        /** 사진 없는 메시지(사용자 질문·v1 호환)용이다. */
        public MessageBody(
                Long messageId,
                String role,
                String content,
                String status,
                String basisType,
                String basisLabel,
                String evidenceStatus,
                String contractVersion,
                List<SourceBody> sources,
                String failReason,
                boolean retryable,
                OffsetDateTime createdAt,
                OffsetDateTime completedAt
        ) {
            this(messageId, role, content, status, basisType, basisLabel, evidenceStatus,
                    contractVersion, sources, failReason, retryable, createdAt, completedAt, List.of());
        }
    }

    /**
     * 답변에 붙은 임장 공개 사진(AI-012). 승인된 비식별 사본의 접근 URL만 담고 원본·EXIF·개인 동선은 없다.
     * {@code caption}은 서버가 범주·방문일로 만든 고정 문구다.
     */
    public record PhotoBody(
            Long photoId,
            String url,
            Instant urlExpiresAt,
            String category,
            Long reportId,
            Long apartmentId,
            LocalDate visitedOn,
            String caption
    ) {
    }

    /**
     * 장소 질문 답변의 주변 장소 검색 결과(BE-002). {@code places_json}에 같은 키로 저장한다.
     * 장소 값은 카카오 Local 원본이며 LLM이 만든 값이 아니다. 사용자 좌표는 없다.
     * {@code status}: FOUND(결과 있음)·NO_RESULT(반경 안에 없음)·UNAVAILABLE(외부 실패·쿼터 초과, 다시 물으면
     * 될 수 있어 {@code retryable=true}). {@code reason}은 UNAVAILABLE일 때 QUOTA_EXCEEDED·PROVIDER_UNAVAILABLE.
     * {@code locationBasis}: CURRENT_LOCATION(질문 때 보낸 내 위치)·APARTMENT_CENTER(단지 좌표).
     * {@code retrievedAt}은 검색 시각(장소 데이터에 별도 기준일이 없어 기준 시점은 없다).
     * {@code distanceMeters}는 기준점에서의 <b>직선거리</b>이며 도보 거리가 아니다.
     * 내 위치 기준이면 원점을 약 500m 격자 중심으로 바꿔 검색하고 거리를 100m 단위로 반올림한다
     * ({@code distanceRoundingMeters}=100, 앱은 "약"으로 표시). 단지 중심 기준이면 null(1m 단위).
     */
    public record PlaceSearchBody(
            String status,
            String reason,
            boolean retryable,
            String facilityType,
            String facilityLabel,
            String locationBasis,
            Integer radiusMeters,
            Integer distanceRoundingMeters,
            String provider,
            String retrievedAt,
            String notice,
            List<PlaceBody> places
    ) {
        public PlaceSearchBody {
            places = places == null ? List.of() : List.copyOf(places);
        }
    }

    /**
     * 장소 한 곳. {@code placeUrl}은 카카오맵 장소 페이지(https://place.map.kakao.com/...)만 담는다.
     * {@code distanceMeters}는 직선거리다. 도보 값은 {@code walking*}에 따로 담는다(BE-003).
     * {@code walkingStatus}: OK(도보 경로 있음)·NO_ROUTE(경로 없음)·QUOTA_EXCEEDED(조회 한도 초과)·
     * ROUTE_UNAVAILABLE(일시 장애)·NOT_PROVIDED(내 위치 기준은 미제공)·NOT_REQUESTED(가까운 3곳 밖),
     * 도보 기능 이전에 저장된 결과는 null. 도보 거리·초·분은 OK일 때만 있다(분은 초 올림).
     */
    public record PlaceBody(
            String placeId,
            String name,
            String category,
            String address,
            double latitude,
            double longitude,
            int distanceMeters,
            String placeUrl,
            String walkingStatus,
            Integer walkingDistanceMeters,
            Integer walkingDurationSeconds,
            Integer walkingMinutes
    ) {
    }

    /**
     * 근거 한 건. {@code observedAt}은 근거의 <b>기준 시점</b>(거래일·게시일·데이터 기준일)이다.
     * AI 응답의 {@code sourceAt}이 {@code sources_json}에 그대로 저장되므로 그 키를 읽는다.
     * AI가 값을 주지 않았거나 이전에 저장된 행이면 {@code null}이며, ISO-8601 날짜 또는 일시 문자열을
     * 그대로 돌려준다(날짜만 오는 값이 있어 일시로 변환하지 않는다).
     * {@code retrievedAt}은 근거를 <b>조회한 시점</b>이며 {@code sources_json}에 같은 키가 있을 때만 채워진다
     * (없으면 {@code null}, 값은 변환하지 않는다). 2026-11-05부터 서버가 AI 응답을 받은 시각을 기록하고
     * ({@link com.ssafy.ssabangpalbang.chatbot.service.ChatbotSourceValidator}), 그 전에 저장된 답변은 null이다.
     * {@code transactionFilter}는 실거래 출처에만 있으며, 상세 화면 실거래 목록을 같은 조건으로 여는 데 쓴다.
     */
    public record SourceBody(
            String sourceType,
            Long sourceId,
            Long reportId,
            String title,
            String sectionLabel,
            String url,
            @JsonAlias("sourceAt") String observedAt,
            String retrievedAt,
            Long apartmentId,
            String referenceId,
            TransactionFilterBody transactionFilter
    ) {
        /** 대화의 아파트와 출처 식별자(sourceId·reportId 중 있는 값, 문자열)를 채운다. v1 필드는 그대로다. */
        SourceBody withContext(Long conversationApartmentId) {
            Long id = sourceId != null ? sourceId : reportId;
            return new SourceBody(
                    sourceType, sourceId, reportId, title, sectionLabel, url,
                    observedAt, retrievedAt, conversationApartmentId,
                    id == null ? null : String.valueOf(id),
                    transactionFilter
            );
        }
    }

    /**
     * 실거래 근거가 요약한 조건. {@code GET /apartments/{apartmentId}/transactions}의
     * {@code exclusiveArea}(㎡, ±0.05, null이면 전체 면적)·{@code fromDate}(yyyy-MM-dd, 포함)와 같은 뜻이다.
     */
    public record TransactionFilterBody(Double exclusiveArea, String fromDate) {
    }
}
