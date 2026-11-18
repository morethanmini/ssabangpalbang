package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.catalog.KaptCatalogExclusions;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.retry.support.RetryTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Partition(lawd_code 1개)의 단지목록을 {@link #open}에서 한 번에 조회해 차례로 내보낸다.
 *
 * <p>상태를 저장하지 않는다(saveState=false). 실패한 Partition은 처음부터 다시 처리하며,
 * Writer의 UPSERT가 멱등이라 안전하다. 같은 kaptCode가 여러 번 오면 첫 항목만 남긴다.
 * kaptCode가 없는 항목은 거르지 않고 내보낸다(Processor가 {@code INVALID_FIELD} 결손으로 남긴다).
 */
public class ApartmentListItemReader implements ItemStreamReader<AptListItem> {

    private static final Logger log = LoggerFactory.getLogger(ApartmentListItemReader.class);

    private final AptListClient listClient;
    private final RetryTemplate retryTemplate;
    private final String lawdCode;
    private Iterator<AptListItem> iterator;

    public ApartmentListItemReader(AptListClient listClient, RetryTemplate retryTemplate, String lawdCode) {
        this.listClient = Objects.requireNonNull(listClient);
        this.retryTemplate = Objects.requireNonNull(retryTemplate);
        this.lawdCode = Objects.requireNonNull(lawdCode, "lawdCode");
    }

    @Override
    public void open(ExecutionContext executionContext) {
        List<AptListItem> fetched = retryTemplate.execute(context -> listClient.findBySigunguCode(lawdCode));
        iterator = deduplicate(fetched).iterator();
    }

    @Override
    public AptListItem read() {
        if (iterator == null || !iterator.hasNext()) {
            return null;
        }
        return iterator.next();
    }

    @Override
    public void update(ExecutionContext executionContext) {
        // saveState=false: 재시작 위치를 남기지 않는다.
    }

    @Override
    public void close() {
        iterator = null;
    }

    private List<AptListItem> deduplicate(List<AptListItem> items) {
        List<AptListItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int duplicated = 0;
        for (AptListItem item : items) {
            if (KaptCatalogExclusions.contains(item.kaptCode())) continue;
            if (item.kaptCode() != null && !seen.add(item.kaptCode())) {
                duplicated++;
                continue;
            }
            result.add(item);
        }
        if (duplicated > 0) {
            log.warn("[batch] 단지목록 중복 kaptCode 건너뜀 · lawdCode={} · {}건", lawdCode, duplicated);
        }
        return result;
    }
}
