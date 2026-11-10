package com.ssafy.ssabangpalbang.tts.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.tts.service.TtsScriptService;
import com.ssafy.ssabangpalbang.tts.service.TtsSpeechService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI-019 팔방이 음성. 앱은 READY(재생 주소)가 올 때까지 같은 요청을 몇 초 간격으로 다시 보낸다.
 * DISABLED면 문장만 보여 주고, NONE이면 아무것도 하지 않는다.
 */
@Validated
@RestController
@RequiredArgsConstructor
@Tag(name = "팔방이 음성", description = "서비스가 만든 안내 문장을 팔방이 목소리로 들려준다(AI-019)")
public class TtsSpeechController {

    private final TtsScriptService scriptService;

    @PostMapping("/api/v1/reports/{reportId}/speech/summary")
    @Operation(summary = "리포트 요약 듣기", description = "리포트를 볼 수 있는 사람만. 같은 요약이면 같은 음성을 쓴다.")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<TtsSpeechService.Speech> reportSummary(
            @PathVariable @Positive Long reportId,
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ApiResponse.success(Code.TTS_SPEECH_SUCCESS, scriptService.reportSummary(member.memberId(), reportId));
    }

    @PostMapping("/api/v1/reports/{reportId}/speech/wrap-up")
    @Operation(summary = "임장 마무리 요약 듣기", description = "이 리포트의 임장 참여자만. 내 체크리스트·사진·녹음 개수로 만든다.")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<TtsSpeechService.Speech> visitWrapUp(
            @PathVariable @Positive Long reportId,
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ApiResponse.success(Code.TTS_SPEECH_SUCCESS, scriptService.visitWrapUp(member.memberId(), reportId));
    }

    @PostMapping("/api/v1/studies/{studyId}/field-visit/photo-drafts/{draftId}/speech")
    @Operation(summary = "사진 분석 결과 듣기",
            description = "분석이 성공한 내 사진 초안만. 실패·대체 결과는 NONE, 추천이 없으면 '추천 없음' 문장.")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<TtsSpeechService.Speech> photoSuggestions(
            @PathVariable @Positive Long studyId,
            @PathVariable @Positive Long draftId,
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ApiResponse.success(Code.TTS_SPEECH_SUCCESS,
                scriptService.photoSuggestions(member.memberId(), studyId, draftId));
    }

    enum Code implements ResponseCode {
        TTS_SPEECH_SUCCESS;

        @Override
        public String getCode() {
            return name();
        }

        @Override
        public String getMessage() {
            return "팔방이 음성 상태를 조회했습니다.";
        }
    }
}
