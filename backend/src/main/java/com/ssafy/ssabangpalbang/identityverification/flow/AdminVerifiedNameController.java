package com.ssafy.ssabangpalbang.identityverification.flow;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.identityverification.response.IdentityVerificationResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @RequiredArgsConstructor
@ConditionalOnProperty(prefix="ssabangpalbang.identity-verification",name="storage-enabled",havingValue="true")
@RequestMapping("/api/v1/admin/review/identity-verifications")
public class AdminVerifiedNameController {
    private final IdentityVerificationFlow flow;
    @PostMapping("/{id}/verified-name") public ResponseEntity<ApiResponse<IdentityVerificationViews.VerifiedName>> name(@AuthenticationPrincipal AdminPrincipal admin,@PathVariable UUID id){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(
            IdentityVerificationResponseCode.IDENTITY_VERIFICATION_NAME_SUCCESS,flow.verifiedName(admin,id)));
    }
}
