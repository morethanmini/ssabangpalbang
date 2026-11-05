package com.ssafy.ssabangpalbang.moderation.repository;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** BE-036 스터디원 평가 신고 스냅샷 형식(태그 라벨·좋아요·본문). DB 조회 조건은 ContentReportPostgresTest가 본다. */
class ContentReportTargetReaderSnapshotTest {

    @Test
    void 태그_좋아요_본문을_순서대로_남긴다() {
        assertThat(ContentReportTargetReader.memberReviewSnapshot("PUNCTUAL,SHARES_INFO", true, "본문"))
                .isEqualTo("태그: 시간 약속을 잘 지켜요, 정보 공유를 잘해요\n좋아요: 예\n\n본문");
    }

    @Test
    void 본문이_없으면_태그와_좋아요만_남긴다() {
        assertThat(ContentReportTargetReader.memberReviewSnapshot("PUNCTUAL", false, null))
                .isEqualTo("태그: 시간 약속을 잘 지켜요\n좋아요: 아니오");
    }

    @Test
    void 태그가_없으면_태그_줄을_생략하고_모르는_코드는_코드_그대로_남긴다() {
        assertThat(ContentReportTargetReader.memberReviewSnapshot(null, true, "본문"))
                .isEqualTo("좋아요: 예\n\n본문");
        assertThat(ContentReportTargetReader.memberReviewSnapshot("RETIRED_TAG", false, null))
                .isEqualTo("태그: RETIRED_TAG\n좋아요: 아니오");
    }
}
