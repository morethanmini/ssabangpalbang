package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.catalog.KaptCatalogExclusions;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.retry.support.RetryTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class KaptExclusionReaderTest {
    @Test
    void excludesEffectiveCodesBeforeEnrichmentOnEveryRunButNotNewOrUnknownCodes() {
        var client = mock(AptListClient.class);
        var items = new ArrayList<AptListItem>();
        KaptCatalogExclusions.codes().forEach(code -> items.add(item(code)));
        assertThat(items).hasSize(521);
        assertThat(KaptCatalogExclusions.codes()).contains("A10019951", "A10023604", "A10019853")
                .doesNotContain("A10019936", "A10019938", "A10023488", "A10019837");
        items.addAll(List.of(item("A10019837"), item("A10019837"), item(null)));
        when(client.findBySigunguCode("11680")).thenReturn(items);
        var reader = new ApartmentListItemReader(client, new RetryTemplate(), "11680");
        for (int run = 0; run < 2; run++) {
            reader.open(new ExecutionContext());
            assertThat(reader.read()).isEqualTo(item("A10019837"));
            assertThat(reader.read()).isEqualTo(item(null));
            assertThat(reader.read()).isNull();
            reader.close();
        }
    }

    @Test
    void readsOnlyBrightonYeouidoFromItsHistoricalNeighboursOnEverySync() {
        var client = mock(AptListClient.class);
        var brighton = item("A10022891");
        when(client.findBySigunguCode("11560")).thenReturn(List.of(
                item("A10022878"), brighton, item("A10022897"), brighton, item("A10019853")));
        var reader = new ApartmentListItemReader(client, new RetryTemplate(), "11560");
        for (int run = 0; run < 2; run++) {
            reader.open(new ExecutionContext());
            assertThat(reader.read()).isEqualTo(brighton);
            assertThat(reader.read()).isNull();
            reader.close();
        }
    }

    private AptListItem item(String code) {
        return new AptListItem(code, "동일 이름", null, null, null);
    }
}
