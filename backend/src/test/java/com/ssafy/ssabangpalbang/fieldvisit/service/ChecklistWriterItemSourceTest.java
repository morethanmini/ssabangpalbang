package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiGenerateResponse;
import com.ssafy.ssabangpalbang.fieldvisit.domain.Checklist;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItemSource;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AI-014 AC2(P11-D4): 체크리스트 항목에 출처(AI 선택 / 기본 양식)를 남긴다.
 */
class ChecklistWriterItemSourceTest {

    private final ChecklistRepository checklistRepository = mock(ChecklistRepository.class);
    private final ChecklistItemRepository checklistItemRepository = mock(ChecklistItemRepository.class);
    private final ChecklistWriter writer = new ChecklistWriter(checklistRepository, checklistItemRepository);

    private static final ChecklistAiGenerateResponse RESPONSE = new ChecklistAiGenerateResponse(List.of(
            new ChecklistAiGenerateResponse.Item("외부", "건물 외벽 상태", null, 1, null),
            new ChecklistAiGenerateResponse.Item("주차", "주차장 진입로", null, 2, null, "지하 주차장이 좁은 단지")
    ));

    @Test
    void AI가_고른_체크리스트의_항목은_AI_선택_출처다() {
        stubSave();

        ChecklistWriter.SavedChecklist saved = writer.save(3L, 4L, GeneratedChecklistContent.ai(RESPONSE));

        assertThat(saved.items()).hasSize(2)
                .allSatisfy(item -> assertThat(item.getItemSource()).isEqualTo(ChecklistItemSource.AI_SELECTED));
    }

    @Test
    void 기본_양식으로_만든_체크리스트의_항목은_기본_양식_출처다() {
        stubSave();

        ChecklistWriter.SavedChecklist saved = writer.save(3L, 4L,
                GeneratedChecklistContent.fallback(RESPONSE, ChecklistFallbackReason.values()[0]));

        assertThat(saved.items()).hasSize(2)
                .allSatisfy(item -> assertThat(item.getItemSource()).isEqualTo(ChecklistItemSource.DEFAULT_TEMPLATE));
    }

    private void stubSave() {
        when(checklistRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            Checklist checklist = invocation.getArgument(0);
            ReflectionTestUtils.setField(checklist, "id", 7L);
            return checklist;
        });
        when(checklistItemRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
    }
}
