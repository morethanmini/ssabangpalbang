package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.fieldvisit.dto.FieldRecordResponseCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/studies/{studyId}/field-visit/records")
@RequiredArgsConstructor
@Validated
@Tag(name = "현장 기록", description = "임장 현장 기록")
public class VoiceDistributionController {

    private final VoiceDistributionService voiceDistributionService;
    private final VoiceDistributionApplyService voiceDistributionApplyService;

    @GetMapping("/{recordId}/distribution")
    @Operation(
            summary = "음성 기록 체크리스트 분배 제안",
            description = "본인 STT 기록의 문장을 본인 체크리스트 항목 후보로 나눠 제안합니다. 저장하지 않으며, "
                    + "애매한 문장은 UNCLASSIFIED로 그대로 돌려줍니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "제안 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "미인증"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "권한 없음(본인 기록 아님)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "기록 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "변환이 끝난 음성 기록이 아님"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "분배 기능 일시 사용 불가")
    })
    public ResponseEntity<ApiResponse<VoiceDistributionResponse>> suggest(
            @PathVariable @Positive Long studyId,
            @Parameter(description = "field_record.id (=sourceId)")
            @PathVariable @Positive(message = "기록 ID는 1 이상이어야 합니다.") Long recordId,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        VoiceDistributionResponse body = voiceDistributionService.suggest(
                studyId, authenticatedMember.memberId(), recordId
        );
        return ResponseEntity.ok(
                ApiResponse.success(FieldRecordResponseCode.FIELD_RECORD_DISTRIBUTION_SUCCESS, body)
        );
    }

    @PostMapping("/{recordId}/distribution/apply")
    @Operation(
            summary = "음성 분배 일괄 반영",
            description = "사용자가 확인·수정한 문장을 본인 체크리스트 항목별 TEXT 기록으로 한 번에 만듭니다. "
                    + "원래 음성 기록은 그대로 남고, 새 기록에 출처 문장 범위가 저장됩니다. "
                    + "같은 clientRequestId 재전송은 기존 기록을 돌려주며(200), 하나라도 틀리면 아무것도 만들지 않습니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "새 기록 생성"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "모두 이미 반영됨"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "요청값 오류, 원문 범위 불일치, clientRequestId를 다른 내용에 재사용"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "미인증"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "권한 없음(본인 기록 아님)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "기록 또는 항목 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409",
                    description = "임장 종료, 변환 전 기록, 제안 뒤 원문이 바뀜(FIELD_RECORD_DISTRIBUTION_SOURCE_CHANGED)"
            )
    })
    public ResponseEntity<ApiResponse<VoiceDistributionApplyResponse>> apply(
            @PathVariable @Positive Long studyId,
            @Parameter(description = "출처 STT field_record.id")
            @PathVariable @Positive(message = "기록 ID는 1 이상이어야 합니다.") Long recordId,
            @Valid @RequestBody VoiceDistributionApplyRequest request,
            @AuthenticationPrincipal AuthenticatedMember authenticatedMember
    ) {
        VoiceDistributionApplyResponse body = voiceDistributionApplyService.apply(
                studyId, authenticatedMember.memberId(), recordId, request
        );
        if (body.createdCount() > 0) {
            return ResponseEntity.status(HttpStatus.CREATED).body(
                    ApiResponse.success(FieldRecordResponseCode.FIELD_RECORD_DISTRIBUTION_APPLY_SUCCESS, body)
            );
        }
        return ResponseEntity.ok(
                ApiResponse.success(FieldRecordResponseCode.FIELD_RECORD_DISTRIBUTION_ALREADY_APPLIED, body)
        );
    }
}
