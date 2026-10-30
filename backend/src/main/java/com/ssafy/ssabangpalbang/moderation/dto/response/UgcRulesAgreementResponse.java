package com.ssafy.ssabangpalbang.moderation.dto.response;

/** agreed는 currentVersion 규칙에 동의했는지다. 예전 버전에만 동의했으면 false다. */
public record UgcRulesAgreementResponse(
        int currentVersion,
        boolean agreed
) {
}
