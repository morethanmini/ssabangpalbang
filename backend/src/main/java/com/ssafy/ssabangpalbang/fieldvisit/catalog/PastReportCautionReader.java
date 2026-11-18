package com.ssafy.ssabangpalbang.fieldvisit.catalog;

import java.util.Map;

/**
 * AI-010: 같은 단지의 열람 가능한 과거 리포트에서 주의 의견이 나온 분류를 읽는다.
 */
@FunctionalInterface
public interface PastReportCautionReader {

    /**
     * @param apartmentId    대상 단지
     * @param excludeStudyId 지금 임장 중인 스터디(자기 리포트는 빼기 위해)
     * @param catalog        분류 제목 → 코드 매핑에 쓰는 카탈로그
     * @return 카탈로그 분류 코드 → 주의 이력. 없으면 빈 맵
     */
    Map<String, PastReportCaution> read(Long apartmentId, Long excludeStudyId, ChecklistCatalog catalog);
}
