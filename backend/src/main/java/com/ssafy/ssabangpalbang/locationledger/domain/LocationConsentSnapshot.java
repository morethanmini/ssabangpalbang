package com.ssafy.ssabangpalbang.locationledger.domain;

import java.util.Objects;

/**
 * 원장 행에 넣는 동의 상태. 동의 이벤트는 탈퇴 파기 때 지워지므로 원장에는 상태·버전·이벤트 ID를 그대로 복사한다.
 */
public record LocationConsentSnapshot(
        LocationConsentState state,
        Long eventId,
        String version
) {

    public LocationConsentSnapshot {
        Objects.requireNonNull(state, "state");
        if ((state == LocationConsentState.NONE) != (eventId == null)) {
            throw new IllegalArgumentException("consent eventId must be null only when state is NONE");
        }
    }

    public static LocationConsentSnapshot none() {
        return new LocationConsentSnapshot(LocationConsentState.NONE, null, null);
    }

    public static LocationConsentSnapshot of(LocationConsentEvent latest) {
        if (latest == null) {
            return none();
        }
        LocationConsentState state = latest.getEventType() == LocationConsentEventType.AGREED
                ? LocationConsentState.AGREED
                : LocationConsentState.WITHDRAWN;
        return new LocationConsentSnapshot(state, latest.getId(), latest.getNoticeVersion());
    }
}
