package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalog;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogItem;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogLoader;
import com.ssafy.ssabangpalbang.fieldvisit.domain.Checklist;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItemSource;
import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.dto.response.ChecklistItemAddResponse;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistItemRepository;
import com.ssafy.ssabangpalbang.fieldvisit.repository.ChecklistRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 사진 추천에서 고른 전체 목록 항목을 진행 중 임장의 내 체크리스트에 추가한다(FE-006/BE-076).
 *
 * <p>checklist_item에는 목록 코드가 없어 같은 제목이면 이미 있는 항목으로 보고 그 항목을 돌려준다.
 * 그래서 같은 요청을 다시 보내도 항목이 두 번 생기지 않는다.</p>
 */
@Service
@RequiredArgsConstructor
public class ChecklistItemAddService {

    private final FieldVisitAccessService fieldVisitAccessService;
    private final ChecklistCatalogLoader catalogLoader;
    private final ChecklistRepository checklistRepository;
    private final ChecklistItemRepository checklistItemRepository;

    @Transactional
    public AddResult add(Long studyId, Long memberId, String itemCode) {
        FieldVisitParticipation participation = fieldVisitAccessService.requireWritableParticipation(
                studyId,
                memberId,
                ErrorCode.CHECKLIST_ACCESS_DENIED,
                FieldVisitAccessService.CHECKLIST_ITEM_ADD_PARTICIPANT_ENDED_MESSAGE
        );
        ChecklistCatalog catalog = catalogLoader.get()
                .orElseThrow(() -> new BusinessException(ErrorCode.CHECKLIST_CATALOG_UNAVAILABLE));
        ChecklistCatalogItem catalogItem = catalog.findByItemCode(itemCode.trim())
                .filter(ChecklistCatalogItem::isActiveFlag)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHECKLIST_CATALOG_ITEM_NOT_FOUND));

        // 같은 체크리스트에 동시에 추가하면 display_order UNIQUE가 깨지므로 체크리스트 행을 잠근다.
        Checklist checklist = checklistRepository
                .findBySessionIdAndMemberIdForUpdate(participation.session().getId(), memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CHECKLIST_NOT_FOUND));
        List<ChecklistItem> items = checklistItemRepository
                .findByChecklistIdOrderByDisplayOrderAsc(checklist.getId());

        String title = catalogItem.title().trim();
        for (ChecklistItem item : items) {
            if (item.getTitle().trim().equals(title)) {
                return new AddResult(HttpStatus.OK, ChecklistResponseCode.CHECKLIST_ITEM_ALREADY_EXISTS, toResponse(item, false));
            }
        }

        int nextOrder = items.stream().mapToInt(ChecklistItem::getDisplayOrder).max().orElse(0) + 1;
        ChecklistItem saved = checklistItemRepository.saveAndFlush(ChecklistItem.create(
                checklist.getId(),
                catalogItem.categoryTitle(),
                catalogItem.title(),
                catalogItem.subtitle(),
                nextOrder,
                catalogItem.example(),
                null,
                ChecklistItemSource.USER_ADDED
        ));
        return new AddResult(HttpStatus.CREATED, ChecklistResponseCode.CHECKLIST_ITEM_ADD_SUCCESS, toResponse(saved, true));
    }

    private static ChecklistItemAddResponse toResponse(ChecklistItem item, boolean added) {
        return new ChecklistItemAddResponse(
                item.getId(),
                item.getCategory(),
                item.getTitle(),
                item.getSubtitle(),
                item.getDisplayOrder(),
                item.getExample(),
                added,
                item.getItemSource()
        );
    }

    public record AddResult(
            HttpStatus httpStatus,
            ChecklistResponseCode responseCode,
            ChecklistItemAddResponse body
    ) {
    }
}
