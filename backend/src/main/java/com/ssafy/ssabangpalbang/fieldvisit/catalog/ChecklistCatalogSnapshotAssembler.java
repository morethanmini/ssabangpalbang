package com.ssafy.ssabangpalbang.fieldvisit.catalog;

import com.ssafy.ssabangpalbang.fieldvisit.client.ChecklistAiGenerateResponse;
import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 선택된 itemCode를 기존 generate 응답 형태(category/title/subtitle/displayOrder)로 조립한다.
 */
@Component
public class ChecklistCatalogSnapshotAssembler {

    public ChecklistAiGenerateResponse toGenerateResponse(
            List<String> itemCodes,
            ChecklistCatalog catalog
    ) {
        return toGenerateResponse(itemCodes, catalog, item -> null);
    }

    /** {@code reasonFor}: 항목별 선택 이유(AI-009 단지 특성). 없으면 null. */
    public ChecklistAiGenerateResponse toGenerateResponse(
            List<String> itemCodes,
            ChecklistCatalog catalog,
            Function<ChecklistCatalogItem, String> reasonFor
    ) {
        List<ChecklistAiGenerateResponse.Item> items = new ArrayList<>();
        int order = 1;
        for (String itemCode : itemCodes) {
            ChecklistCatalogItem catalogItem = catalog.findByItemCode(itemCode)
                    .orElseThrow(() -> new ChecklistCatalogException(
                            "missing catalog item for snapshot: " + itemCode
                    ));
            String category = catalogItem.categoryTitle();
            if (category.length() > ChecklistItem.CATEGORY_MAX_LENGTH) {
                throw new ChecklistCatalogException(
                        "categoryTitle exceeds max length for " + itemCode
                );
            }
            if (catalogItem.title() == null || catalogItem.title().isBlank()) {
                throw new ChecklistCatalogException("blank title for " + itemCode);
            }
            items.add(new ChecklistAiGenerateResponse.Item(
                    category,
                    catalogItem.title(),
                    catalogItem.subtitle(),
                    order++,
                    catalogItem.example(),
                    reasonFor.apply(catalogItem)
            ));
        }
        return new ChecklistAiGenerateResponse(List.copyOf(items));
    }
}
