package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * BE-076 사진 초안 AI 분석(AI-004 관찰 → AI-005 항목 추천) 설정. 기본은 꺼짐이며, 꺼져 있으면 초안은 바로 READY다.
 * 켜려면 사진 작업 큐({@code ssabangpalbang.fieldvisit.photo-job.enabled})도 켜져 있어야 하고,
 * AI 서버가 schemaVersion 2 분석 단계를 받을 수 있게 먼저 배포돼 있어야 한다.
 */
@ConfigurationProperties(prefix = "ssabangpalbang.fieldvisit.photo-draft-analysis")
public record PhotoDraftAnalysisProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("200") int maxCandidates,
        // 전체 목록 추천(schemaVersion 3). AI가 3을 받게 배포된 뒤 켠다. 끄면 내 체크리스트만 추천(2)으로 돌아간다.
        @DefaultValue("false") boolean catalogSuggestionEnabled,
        @DefaultValue("300") int maxCatalogCandidates
) {

    public PhotoDraftAnalysisProperties {
        if (maxCandidates < 1) {
            throw new IllegalArgumentException("photo-draft-analysis max-candidates must be positive");
        }
        if (maxCatalogCandidates < 1) {
            throw new IllegalArgumentException("photo-draft-analysis max-catalog-candidates must be positive");
        }
    }
}
