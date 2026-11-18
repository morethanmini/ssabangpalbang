package com.ssafy.ssabangpalbang.identityverification.flow;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.identityverification.response.IdentityVerificationResponseCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationRequests.*;
import static com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationViews.*;

@RestController @RequiredArgsConstructor
@ConditionalOnProperty(prefix="ssabangpalbang.identity-verification",name="storage-enabled",havingValue="true")
@RequestMapping("/api/v1/identity-verifications/requests")
public class IdentityVerificationController {
    private final IdentityVerificationFlow flow;
    @PostMapping public ResponseEntity<ApiResponse<StartView>> start(@AuthenticationPrincipal AuthenticatedMember member,@Valid @RequestBody Start request){
        return response(IdentityVerificationResponseCode.IDENTITY_VERIFICATION_REQUEST_SUCCESS,flow.start(member.memberId(),request));
    }
    @GetMapping("/{id}") public ResponseEntity<ApiResponse<StatusView>> status(@AuthenticationPrincipal AuthenticatedMember member,@PathVariable UUID id){
        return response(IdentityVerificationResponseCode.IDENTITY_VERIFICATION_STATUS_SUCCESS,flow.status(member.memberId(),id));
    }
    @PostMapping("/{id}/complete") public ResponseEntity<ApiResponse<StatusView>> complete(@AuthenticationPrincipal AuthenticatedMember member,@PathVariable UUID id,@RequestBody(required=false) EmptyAction ignored){
        return response(IdentityVerificationResponseCode.IDENTITY_VERIFICATION_STATUS_SUCCESS,flow.complete(member.memberId(),id));
    }
    @PostMapping("/{id}/cancel") public ResponseEntity<ApiResponse<StatusView>> cancel(@AuthenticationPrincipal AuthenticatedMember member,@PathVariable UUID id,@RequestBody(required=false) EmptyAction ignored){
        return response(IdentityVerificationResponseCode.IDENTITY_VERIFICATION_STATUS_SUCCESS,flow.cancel(member.memberId(),id));
    }
    private static <T> ResponseEntity<ApiResponse<T>> response(IdentityVerificationResponseCode code,T data){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(code,data));}
}
