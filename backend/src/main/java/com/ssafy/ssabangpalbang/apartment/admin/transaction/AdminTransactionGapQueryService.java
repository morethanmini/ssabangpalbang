package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeyCompare;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySets;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.CandidateApartmentRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapFilter;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GroupFilter;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GroupKeyRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.RuleRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.StoredLinkRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.CandidateWarning;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.ActiveRule;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.LegalDong;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.LinkedApartment;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse.SourceItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse.StoredTransaction;
import com.ssafy.ssabangpalbang.apartment.admin.warning.SourceWarning;
import com.ssafy.ssabangpalbang.apartment.admin.warning.SourceWarnings;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchKeys;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchKeys.Keys;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository.SourceRow;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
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
 *
 * <p>후보 경고(2026-10-26 사용자 결정 D5): 묶음·목록의 후보 아파트({@code candidateApartmentIds})마다 결손 원문과 비교한 경고를
 * 붙인다({@link SourceWarnings}, 226 검수 조회와 같은 규칙). 부분일치 보류({@code REVIEW_REQUIRED}) 결손은 저장 거래가 아니라 226
 * 검수 조회에 나오지 않으므로 여기서 주소·연도 차이를 보여 준다. 매처 스냅샷은 비교할 후보가 있을 때만 요청마다 한 번 읽는다.
 *
 * <p>기준 값 비교(S15P31F104-227 후속): 묶음마다 대표 원문의 매칭 기준 값, 같은 값의 아파트, 지금 스냅샷으로 다시 판정한 결과를
 * 붙인다({@code matchKeyCompare}). 스냅샷은 후보 경고와 같은 요청 1회 값을 쓴다.
 */
@Service
@RequiredArgsConstructor
public class AdminTransactionGapQueryService {

    private static final int MAX_NAMES = 10;

    private final AdminTransactionGapRepository repository;
    private final TransactionSourceRepository sourceRepository;
    private final ApartmentMatchSnapshotLoader snapshotLoader;

    public PageResponse<TransactionGapGroupItem> getGroups(
            String aptSeq,
            String districtCode,
            String reasonCode,
            Integer page,
            Integer size
    ) {
        GroupFilter filter = new GroupFilter(
                AdminTransactionQueryParameters.aptSeq(aptSeq),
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
        CandidateWarnings warnings = new CandidateWarnings(gapsByAptSeq.values().stream()
                .flatMap(List::stream)
                .flatMap(gap -> TransactionGapPayloads.candidateApartmentIds(gap.reasonDetail()).stream())
                .collect(Collectors.toSet()));

        List<TransactionGapGroupItem> content = keys.stream()
                .map(key -> group(
                        key,
                        gapsByAptSeq.getOrDefault(key.aptSeq(), List.of()),
                        rulesByAptSeq.getOrDefault(key.aptSeq(), List.of()),
                        linksByAptSeq.getOrDefault(key.aptSeq(), List.of()),
                        warnings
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
        CandidateWarnings warnings = new CandidateWarnings(rows.stream()
                .flatMap(row -> TransactionGapPayloads.candidateApartmentIds(row.reasonDetail()).stream())
                .collect(Collectors.toSet()));
        List<TransactionGapItem> content = rows.stream()
                .map(row -> new TransactionGapItem(
                        row.id(),
                        row.gapKey(),
                        row.reasonCode(),
                        row.reasonDetail(),
                        TransactionGapPayloads.triedKeys(row.reasonDetail()),
                        TransactionGapPayloads.candidateApartmentIds(row.reasonDetail()),
                        warnings.forGap(row),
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
            List<StoredLinkRow> links,
            CandidateWarnings warnings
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
        Map<Long, Set<SourceWarning>> warningsByCandidate = new HashMap<>();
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
            for (Long candidate : TransactionGapPayloads.candidateApartmentIds(gap.reasonDetail())) {
                candidates.add(candidate);
                warningsByCandidate.computeIfAbsent(candidate, id -> EnumSet.noneOf(SourceWarning.class))
                        .addAll(warnings.of(candidate, item));
            }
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
                candidates.stream()
                        .map(candidate -> warnings.item(candidate, warningsByCandidate.getOrDefault(candidate, Set.of())))
                        .toList(),
                rules.stream()
                        .map(rule -> new ActiveRule(rule.id(), rule.aptDong(), rule.apartmentId(), rule.apartmentName()))
                        .toList(),
                links.stream().mapToInt(StoredLinkRow::transactionCount).sum(),
                links.stream()
                        .map(link -> new LinkedApartment(link.apartmentId(), link.apartmentName(), link.transactionCount()))
                        .toList(),
                matchKeyCompare(gaps, warnings)
        );
    }

    /**
     * 묶음 대표 원문의 기준 값 비교(S15P31F104-227 후속). 읽을 수 있는 결손을 (도로명 키, 법정동 키, 단지명 키) 조합으로 묶어 가장
     * 많은 조합을 대표로 고른다. 동수면 가장 큰 결손 id가 속한 조합이다. 그 조합의 가장 큰 id 결손 payload로 값과 판정을 만든다.
     * 읽을 수 있는 payload가 없으면 null(스냅샷도 읽지 않는다).
     */
    private static MatchKeyCompare matchKeyCompare(List<GapRow> gaps, CandidateWarnings warnings) {
        Map<Keys, KeyVariant> variants = new HashMap<>();
        for (GapRow gap : gaps) {
            Optional<AptTradeItem> parsed = TransactionGapPayloads.item(gap.payloadJson());
            if (parsed.isEmpty()) {
                continue;
            }
            AptTradeItem item = parsed.get();
            variants.computeIfAbsent(ApartmentMatchKeys.trade(MatchKeySets.tradeInput(item)), keys -> new KeyVariant())
                    .add(gap.id(), item);
        }
        if (variants.isEmpty()) {
            return null;
        }
        KeyVariant representative = variants.values().stream()
                .max(Comparator.comparingInt(KeyVariant::count).thenComparingLong(KeyVariant::maxGapId))
                .orElseThrow();
        return MatchKeySets.compare(representative.latest(), variants.size(), warnings.snapshot());
    }

    /** 같은 기준 키 조합의 결손 수와 가장 큰 id 결손의 payload. */
    private static final class KeyVariant {

        private int count;
        private long maxGapId = Long.MIN_VALUE;
        private AptTradeItem latest;

        void add(long gapId, AptTradeItem item) {
            count++;
            if (gapId > maxGapId) {
                maxGapId = gapId;
                latest = item;
            }
        }

        int count() {
            return count;
        }

        long maxGapId() {
            return maxGapId;
        }

        AptTradeItem latest() {
            return latest;
        }
    }

    /**
     * 요청 1회의 후보 경고 계산기. 후보 아파트 정보는 만들 때 한 번에 읽고, 매처 스냅샷(도로명 키 후보)은 원문을 처음 비교할 때 한 번
     * 읽는다. 후보가 없으면 아무것도 읽지 않는다.
     */
    private final class CandidateWarnings {

        private final Map<Long, CandidateApartmentRow> apartments;
        private ApartmentMatchSnapshot snapshot;

        CandidateWarnings(Collection<Long> candidateIds) {
            this.apartments = candidateIds.isEmpty() ? Map.of() : repository.findCandidateApartments(candidateIds);
        }

        /** 후보 1개 ↔ 원문 1건. 후보 아파트가 없거나 원문을 읽지 못했으면 빈 목록. */
        List<SourceWarning> of(long candidateId, AptTradeItem source) {
            CandidateApartmentRow apartment = apartments.get(candidateId);
            if (apartment == null || source == null) {
                return List.of();
            }
            return SourceWarnings.of(
                    apartment.id(),
                    apartment.address(),
                    apartment.legalDongCode(),
                    apartment.completionYearMonth(),
                    source,
                    SourceWarnings.roadCandidateIds(snapshot(), source)
            );
        }

        /** 요청 1회의 매처 스냅샷. 후보 경고와 묶음 기준 값 비교가 함께 쓴다(처음 필요할 때 한 번 읽는다). */
        ApartmentMatchSnapshot snapshot() {
            if (snapshot == null) {
                snapshot = snapshotLoader.load();
            }
            return snapshot;
        }

        /** 결손 1건의 후보마다 그 결손 payload와 비교한 경고(후보 순서 유지). */
        List<CandidateWarning> forGap(GapRow gap) {
            List<Long> candidateIds = TransactionGapPayloads.candidateApartmentIds(gap.reasonDetail());
            if (candidateIds.isEmpty()) {
                return List.of();
            }
            AptTradeItem source = TransactionGapPayloads.item(gap.payloadJson()).orElse(null);
            return candidateIds.stream().map(candidate -> item(candidate, of(candidate, source))).toList();
        }

        CandidateWarning item(long candidateId, Collection<SourceWarning> warnings) {
            CandidateApartmentRow apartment = apartments.get(candidateId);
            if (apartment == null) {
                return new CandidateWarning(candidateId, false, null, null, null, List.of());
            }
            return new CandidateWarning(candidateId, true, apartment.name(), apartment.address(),
                    apartment.completionYearMonth(), warnings.stream().sorted().map(Enum::name).toList());
        }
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
