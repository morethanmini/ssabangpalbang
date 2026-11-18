package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalog;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogItem;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogLoader;
import com.ssafy.ssabangpalbang.fieldvisit.domain.Checklist;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItemSource;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldParticipant;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChecklistItemAddServiceTest {

    private FieldVisitAccessService accessService;
    private ChecklistCatalogLoader catalogLoader;
    private ChecklistCatalog catalog;
    private ChecklistRepository checklistRepository;
    private ChecklistItemRepository checklistItemRepository;
    private ChecklistItemAddService service;
    private Checklist checklist;

    @BeforeEach
    void setUp() {
        accessService = mock(FieldVisitAccessService.class);
        catalogLoader = mock(ChecklistCatalogLoader.class);
        catalog = mock(ChecklistCatalog.class);
        checklistRepository = mock(ChecklistRepository.class);
        checklistItemRepository = mock(ChecklistItemRepository.class);
        service = new ChecklistItemAddService(accessService, catalogLoader, checklistRepository, checklistItemRepository);

        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(100L);
        when(accessService.requireWritableParticipation(any(), any(), any(), any()))
                .thenReturn(new FieldVisitParticipation(session, mock(FieldParticipant.class)));
        when(catalogLoader.get()).thenReturn(Optional.of(catalog));
        checklist = mock(Checklist.class);
        when(checklist.getId()).thenReturn(7L);
        when(checklistRepository.findBySessionIdAndMemberIdForUpdate(100L, 42L)).thenReturn(Optional.of(checklist));
        when(checklistItemRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 없는_항목이면_마지막_순서_뒤에_추가한다() {
        when(catalog.findByItemCode("PARKING_FLOW")).thenReturn(Optional.of(catalogItem("PARKING_FLOW", "차량 출입 혼잡", true)));
        when(checklistItemRepository.findByChecklistIdOrderByDisplayOrderAsc(7L)).thenReturn(List.of(
                ChecklistItem.create(7L, "외부", "건물 외벽 상태", null, 1, null),
                ChecklistItem.create(7L, "외부", "놀이터 출입 안전", null, 5, null)
        ));

        ChecklistItemAddService.AddResult result = service.add(1L, 42L, " PARKING_FLOW ");

        ArgumentCaptor<ChecklistItem> saved = ArgumentCaptor.forClass(ChecklistItem.class);
        verify(checklistItemRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getChecklistId()).isEqualTo(7L);
        assertThat(saved.getValue().getCategory()).isEqualTo("주차");
        assertThat(saved.getValue().getDisplayOrder()).isEqualTo(6);
        assertThat(result.httpStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.responseCode()).isEqualTo(ChecklistResponseCode.CHECKLIST_ITEM_ADD_SUCCESS);
        assertThat(result.body().title()).isEqualTo("차량 출입 혼잡");
        assertThat(result.body().added()).isTrue();
        // AI-014 AC2: 참여자가 직접 추가한 항목임을 남긴다(원문/AI 구분).
        assertThat(saved.getValue().getItemSource()).isEqualTo(ChecklistItemSource.USER_ADDED);
        assertThat(result.body().itemSource()).isEqualTo(ChecklistItemSource.USER_ADDED);
    }

    @Test
    void 같은_제목이_이미_있으면_새로_만들지_않고_그_항목을_돌려준다() {
        when(catalog.findByItemCode("PARKING_FLOW")).thenReturn(Optional.of(catalogItem("PARKING_FLOW", "차량 출입 혼잡", true)));
        when(checklistItemRepository.findByChecklistIdOrderByDisplayOrderAsc(7L)).thenReturn(List.of(
                ChecklistItem.create(7L, "주차", "차량 출입 혼잡", null, 3, null)
        ));

        ChecklistItemAddService.AddResult result = service.add(1L, 42L, "PARKING_FLOW");

        verify(checklistItemRepository, never()).saveAndFlush(any());
        assertThat(result.httpStatus()).isEqualTo(HttpStatus.OK);
        assertThat(result.responseCode()).isEqualTo(ChecklistResponseCode.CHECKLIST_ITEM_ALREADY_EXISTS);
        assertThat(result.body().displayOrder()).isEqualTo(3);
        assertThat(result.body().added()).isFalse();
    }

    @Test
    void 목록에_없거나_비활성인_항목은_404() {
        when(catalog.findByItemCode("UNKNOWN")).thenReturn(Optional.empty());
        when(catalog.findByItemCode("OLD")).thenReturn(Optional.of(catalogItem("OLD", "옛 항목", false)));

        assertThatThrownBy(() -> service.add(1L, 42L, "UNKNOWN"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CHECKLIST_CATALOG_ITEM_NOT_FOUND);
        assertThatThrownBy(() -> service.add(1L, 42L, "OLD"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CHECKLIST_CATALOG_ITEM_NOT_FOUND);
        verify(checklistItemRepository, never()).saveAndFlush(any());
    }

    @Test
    void 목록을_못_불러오면_503() {
        when(catalogLoader.get()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.add(1L, 42L, "PARKING_FLOW"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CHECKLIST_CATALOG_UNAVAILABLE);
    }

    @Test
    void 내_체크리스트가_없으면_404() {
        when(catalog.findByItemCode("PARKING_FLOW")).thenReturn(Optional.of(catalogItem("PARKING_FLOW", "차량 출입 혼잡", true)));
        when(checklistRepository.findBySessionIdAndMemberIdForUpdate(100L, 42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.add(1L, 42L, "PARKING_FLOW"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CHECKLIST_NOT_FOUND);
    }

    private static ChecklistCatalogItem catalogItem(String code, String title, boolean active) {
        return new ChecklistCatalogItem(
                code, "PARKING", "주차", 1, title, "설명", null, null, null,
                null, null, null, 10, 1, active, null, null, null, false, null, null, "예시 메모"
        );
    }
}
