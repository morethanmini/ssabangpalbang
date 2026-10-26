package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapFilter;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GroupFilter;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GroupKeyRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.RuleRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.StoredLinkRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.ActiveRule;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.LegalDong;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.LinkedApartment;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse.SourceItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse.StoredTransaction;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository.SourceRow;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 관리자 실거래 결손·원문 조회(S15P31F104-207). 데이터를 바꾸지 않고 공공데이터 API를 부르지 않는다.
 *
 * <p>결손 묶음은 PENDING 실거래 결손을 payload {@code aptSeq}로 묶는다(aptSeq가 없는 결손은 수동 규칙으로 연결할 수 없어 묶음에서
 * 빠지고, 결손 목록·제외 규칙(TRANSACTION)으로 다룬다). 묶음 정보는 결손 payload(API 원문) 기준이다.
 */
@Service
@RequiredArgsConstructor
public class AdminTransactionGapQueryService {

    private static final int MAX_NAMES = 10;

    private final AdminTransactionGapRepository repository;
    private final TransactionSourceRepository sourceRepository;

    public PageResponse<TransactionGapGroupItem> getGroups(
            String districtCode,
            String reasonCode,
            Integer page,
            Integer size
    ) {
        GroupFilter filter = new GroupFilter(
                AdminTransactionQueryParameters.districtCode(districtCode),
                AdminTransactionQueryParameters.reasonCode(reasonCode)
        );
        int pageNumber = AdminTransactionQueryParameters.page(page);
        int pageSize = AdminTransactionQueryParameters.size(size);
        long total = repository.countGroups(filter);
        List<GroupKeyRow> keys = repository.findGroupKeys(filter, pageSize, (long) pageNumber * pageSize);
        List<String> aptSeqs = keys.stream().map(GroupKeyRow::aptSeq).toList();

        Map<String, List<GapRow>> gapsByAptSeq = new LinkedHashMap<>();
        for (GapRow gap : repository.findGroupGaps(aptSeqs, filter)) {
            TransactionGapPayloads.item(gap.payloadJson()).ifPresent(item -> gapsByAptSeq
                    .computeIfAbsent(TransactionGapPayloads.trim(item.aptSeq()), key -> new ArrayList<>())
                    .add(gap));
        }
        Map<String, List<RuleRow>> rulesByAptSeq = repository.findActiveRules(aptSeqs).stream()
                .collect(Collectors.groupingBy(RuleRow::aptSeq, LinkedHashMap::new, Collectors.toList()));
        Map<String, List<StoredLinkRow>> linksByAptSeq = repository.findStoredLinks(aptSeqs).stream()
                .collect(Collectors.groupingBy(StoredLinkRow::aptSeq, LinkedHashMap::new, Collectors.toList()));

        List<TransactionGapGroupItem> content = keys.stream()
                .map(key -> group(
                        key,
                        gapsByAptSeq.getOrDefault(key.aptSeq(), List.of()),
                        rulesByAptSeq.getOrDefault(key.aptSeq(), List.of()),
                        linksByAptSeq.getOrDefault(key.aptSeq(), List.of())
                ))
                .toList();
        return new PageResponse<>(
                content, total, pageNumber, pageSize, AdminTransactionQueryParameters.totalPages(total, pageSize)
        );
    }

    public PageResponse<TransactionGapItem> getGaps(
            String aptSeq,
            String aptDong,
            String fromYm,
            String toYm,
            String reasonCode,
            Integer page,
            Integer size
    ) {
        GapFilter filter = new GapFilter(
                AdminTransactionQueryParameters.aptSeq(aptSeq),
                AdminTransactionQueryParameters.aptDong(aptDong),
                AdminTransactionQueryParameters.yearMonth("fromYm", fromYm),
                AdminTransactionQueryParameters.yearMonth("toYm", toYm),
                AdminTransactionQueryParameters.reasonCode(reasonCode)
        );
        if (filter.fromYm() != null && filter.toYm() != null && filter.fromYm().compareTo(filter.toYm()) > 0) {
            throw AdminTransactionQueryParameters.invalid("fromYm", "fromYm은 toYm보다 늦을 수 없습니다.");
        }
        int pageNumber = AdminTransactionQueryParameters.page(page);
        int pageSize = AdminTransactionQueryParameters.size(size);
        long total = repository.countGaps(filter);
        List<GapRow> rows = repository.findGaps(filter, pageSize, (long) pageNumber * pageSize);
        Map<String, List<Long>> sourceIds = sourceRepository.findIdsByGapKeys(
                rows.stream().map(GapRow::gapKey).collect(Collectors.toCollection(LinkedHashSet::new))
        );
        List<TransactionGapItem> content = rows.stream()
                .map(row -> new TransactionGapItem(
                        row.id(),
                        row.gapKey(),
                        row.reasonCode(),
                        row.reasonDetail(),
                        TransactionGapPayloads.triedKeys(row.reasonDetail()),
                        TransactionGapPayloads.candidateApartmentIds(row.reasonDetail()),
                        row.matcherVersion(),
                        row.retryCount(),
                        TransactionGapPayloads.json(row.payloadJson()),
                        sourceIds.getOrDefault(row.gapKey(), List.of()),
                        row.createdAt(),
                        row.lastSeenAt(),
                        row.lastRetriedAt()
                ))
                .toList();
        return new PageResponse<>(
                content, total, pageNumber, pageSize, AdminTransactionQueryParameters.totalPages(total, pageSize)
        );
    }

    /**
     * 원문 조회. {@code dedupKey}·{@code gapKey} 중 정확히 하나가 필요하다. dedupKey로 찾으면 같은 거래로 합쳐진 원문(정정·쌍둥이)과
     * 같은 키의 결손 원문이 함께 나온다. 원문이 없으면(207 배포 전 저장분) {@code sourceAvailable=false}다.
     */
    public TransactionSourceResponse getSources(String dedupKey, String gapKey) {
        String normalizedDedupKey = AdminTransactionQueryParameters.blankToNull(dedupKey);
        String normalizedGapKey = AdminTransactionQueryParameters.blankToNull(gapKey);
        if ((normalizedDedupKey == null) == (normalizedGapKey == null)) {
            throw AdminTransactionQueryParameters.invalid("dedupKey", "dedupKey와 gapKey 중 하나만 입력해 주세요.");
        }
        String key = normalizedDedupKey != null ? normalizedDedupKey : normalizedGapKey;
        if (key.length() > 200) {
            throw AdminTransactionQueryParameters.invalid(
                    normalizedDedupKey != null ? "dedupKey" : "gapKey", "키는 200자 이하여야 합니다."
            );
        }
        List<SourceRow> rows = normalizedDedupKey != null
                ? sourceRepository.findByDedupKey(key)
                : sourceRepository.findByGapKey(key);
        StoredTransaction stored = repository.findStoredTransaction(key)
                .map(row -> new StoredTransaction(
                        row.id(), row.apartmentId(), row.matchMethod(), row.price(), row.canceled()
                ))
                .orElse(null);
        List<SourceItem> sources = rows.stream()
                .map(row -> new SourceItem(
                        row.id(),
                        row.contentHash(),
                        row.dedupKey(),
                        row.gapKey(),
                        row.lawdCode(),
                        row.dealYm(),
                        TransactionGapPayloads.json(row.payloadJson()),
                        row.firstSeenRunKey(),
                        row.lastSeenRunKey(),
                        row.firstSeenAt(),
                        row.lastSeenAt(),
                        row.seenCount()
                ))
                .toList();
        return new TransactionSourceResponse(
                key,
                normalizedDedupKey != null ? "DEDUP_KEY" : "GAP_KEY",
                !sources.isEmpty(),
                stored,
                sources
        );
    }

    private static TransactionGapGroupItem group(
            GroupKeyRow key,
            List<GapRow> gaps,
            List<RuleRow> rules,
            List<StoredLinkRow> links
    ) {
        Map<String, Integer> names = new LinkedHashMap<>();
        Set<String> sigunguCodes = new LinkedHashSet<>();
        Map<String, String> legalDongs = new TreeMap<>();
        Set<String> roadAddresses = new LinkedHashSet<>();
        Set<String> jibuns = new LinkedHashSet<>();
        Set<String> buildYears = new TreeSet<>();
        Map<String, Integer> byDong = new TreeMap<>();
        Map<String, Integer> byMonth = new TreeMap<>();
        Map<String, Integer> byReason = new TreeMap<>();
        Set<Long> candidates = new TreeSet<>();
        for (GapRow gap : gaps) {
            Optional<AptTradeItem> parsed = TransactionGapPayloads.item(gap.payloadJson());
            if (parsed.isEmpty()) {
                continue;
            }
            AptTradeItem item = parsed.get();
            addIfPresent(names, item.aptName());
            addIfPresent(sigunguCodes, item.sigunguCode());
            String legalDongCode = TransactionGapPayloads.legalDongCode(item);
            if (legalDongCode != null) {
                legalDongs.putIfAbsent(legalDongCode, TransactionGapPayloads.trim(item.legalDongName()));
            }
            String road = TransactionGapPayloads.roadAddress(item);
            if (road != null) {
                roadAddresses.add(road);
            }
            addIfPresent(jibuns, item.jibun());
            addIfPresent(buildYears, item.buildYear());
            byDong.merge(TransactionGapPayloads.trim(item.aptDong()), 1, Integer::sum);
            String month = TransactionGapPayloads.dealYearMonth(item);
            if (month != null) {
                byMonth.merge(month, 1, Integer::sum);
            }
            byReason.merge(gap.reasonCode(), 1, Integer::sum);
            candidates.addAll(TransactionGapPayloads.candidateApartmentIds(gap.reasonDetail()));
        }
        List<String> aptNames = names.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(MAX_NAMES)
                .map(Map.Entry::getKey)
                .toList();
        return new TransactionGapGroupItem(
                key.aptSeq(),
                key.gapCount(),
                key.lastSeenAt(),
                aptNames,
                List.copyOf(sigunguCodes),
                legalDongs.entrySet().stream()
                        .map(entry -> new LegalDong(entry.getKey(), entry.getValue().isEmpty() ? null : entry.getValue()))
                        .toList(),
                List.copyOf(roadAddresses),
                List.copyOf(jibuns),
                List.copyOf(buildYears),
                byDong,
                byMonth,
                byReason,
                List.copyOf(candidates),
                rules.stream()
                        .map(rule -> new ActiveRule(rule.id(), rule.aptDong(), rule.apartmentId(), rule.apartmentName()))
                        .toList(),
                links.stream().mapToInt(StoredLinkRow::transactionCount).sum(),
                links.stream()
                        .map(link -> new LinkedApartment(link.apartmentId(), link.apartmentName(), link.transactionCount()))
                        .toList()
        );
    }

    private static void addIfPresent(Map<String, Integer> counts, String value) {
        String trimmed = TransactionGapPayloads.trim(value);
        if (!trimmed.isEmpty()) {
            counts.merge(trimmed, 1, Integer::sum);
        }
    }

    private static void addIfPresent(Set<String> values, String value) {
        String trimmed = TransactionGapPayloads.trim(value);
        if (!trimmed.isEmpty()) {
            values.add(trimmed);
        }
    }
}
