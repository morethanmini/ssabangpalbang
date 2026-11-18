package com.ssafy.ssabangpalbang.member.repository;

import java.time.Instant;

public interface PublicProfileFollowingRow {

    Long getMemberId();

    String getNickname();

    String getProfileImageUrl();

    String getSelectedCharacterId();

    String getAgeGroup();

    Boolean getAgeGroupPublicAgreed();

    String getInterestRegion();

    Boolean getInterestRegionPublicAgreed();

    Long getParticipatingStudyCount();

    Boolean getIsFollowing();

    /** 목록 회원이 뷰어를 차단했는지. 응답 필드로 내보내지 않고 canFollow·canSendMessage에만 쓴다. */
    Boolean getBlockedViewer();

    Instant getFollowedAt();
}
