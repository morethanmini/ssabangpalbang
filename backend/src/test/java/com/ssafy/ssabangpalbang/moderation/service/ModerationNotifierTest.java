package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModerationNotifierTest {

    @Test
    void BM_신고_결과_알림은_광고_제휴_업체_매물을_구분해_부른다() {
        assertThat(ModerationNotifier.targetLabel(ContentReportTargetType.PRESALE_CAMPAIGN)).isEqualTo("광고");
        assertThat(ModerationNotifier.targetLabel(ContentReportTargetType.PARTNER_PROFILE)).isEqualTo("제휴 업체");
        assertThat(ModerationNotifier.targetLabel(ContentReportTargetType.PROPERTY_LISTING)).isEqualTo("매물");
    }
}
