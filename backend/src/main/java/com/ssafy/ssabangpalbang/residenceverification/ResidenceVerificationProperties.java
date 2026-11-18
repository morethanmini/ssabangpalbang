package com.ssafy.ssabangpalbang.residenceverification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 거주 인증 기간 값(PM-010 #5 배지 1년·만료 14일 전 안내, 218 보완 기한 14일). PM-010대로 설정으로 빼 두되
 * application.yaml에는 넣지 않고 코드 기본값을 쓴다. 기능 스위치는 따로 두지 않는다(증빙 저장소·본인확인 스위치를 따른다).
 */
@ConfigurationProperties("ssabangpalbang.residence-verification")
public record ResidenceVerificationProperties(
        @DefaultValue("365d") Duration badgeValidity,
        @DefaultValue("14d") Duration expiryNotice,
        @DefaultValue("14d") Duration supplementDue,
        @DefaultValue("10m") Duration lifecycleInterval
) {

    public ResidenceVerificationProperties {
        if (!positive(badgeValidity) || !positive(expiryNotice) || !positive(supplementDue)
                || !positive(lifecycleInterval) || expiryNotice.compareTo(badgeValidity) >= 0) {
            throw new IllegalArgumentException("Invalid ssabangpalbang.residence-verification configuration");
        }
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isNegative() && !value.isZero();
    }
}
