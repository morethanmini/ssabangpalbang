package com.ssafy.ssabangpalbang.community.dto.response;

import java.time.OffsetDateTime;

/**
 * 모집글(RECRUIT)이 가리키는 스터디 요약(MENTOR-06). 글에 복사해 두지 않고 조회 때 스터디에서 읽는다.
 * recruiting은 지금 신청을 받는지(모집 중이고 자리가 남음). 내가 신청할 수 있는지는
 * 스터디 상세(GET /api/v1/studies/{studyId})의 canApply를 본다.
 */
public record PostRecruitStudyResponse(
        Long studyId,
        String title,
        String status,
        int capacity,
        long currentMemberCount,
        OffsetDateTime scheduleStartAt,
        boolean recruiting
) {
}
