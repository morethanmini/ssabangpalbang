package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySets;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkRepository.LinkFilter;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkRepository.LinkKey;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkRepository.LinkRow;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkRepository.LinkTransactionRow;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkRepository.SourceSampleRow;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkTransactionItem;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.TransactionLinkItem;
import com.ssafy.ssabangpalbang.apartment.admin.warning.SourceWarning;
import com.ssafy.ssabangpalbang.apartment.admin.warning.SourceWarnings;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 저장 실거래 연결 검수 조회(S15P31F104-226). 데이터를 바꾸지 않는다.
 *
 * <ul>
 *   <li>연결 목록: 필터(시군구, aptSeq, 매칭 방식·버전, 검수 상태(STALE 포함), 원문 유무)는 SQL로, 차이 경고 필터는 연결마다
 *       경고를 계산한 뒤 메모리에서 거르고 페이지를 자른다(경고 필터는 시군구·aptSeq와 함께 쓰기를 권한다).</li>
 *   <li>경고는 가장 최근 원문 1건과 아파트 정보를 비교한다({@link SourceWarnings}, 207 결손 후보 경고와 공용). 도로명 후보는 매처 스냅샷(요청마다 1회)으로 센다.
 *       경고는 확인 필요 표시이며 오매칭 확정 수치로 집계하지 않는다.</li>
 * </ul>
 */
@Service
public class TransactionReviewQueryService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final TransactionLinkRepository linkRepository;
    private final ApartmentMatchSnapshotLoader snapshotLoader;

    public TransactionReviewQueryService(
            TransactionLinkRepository linkRepository,
            ApartmentMatchSnapshotLoader snapshotLoader
    ) {
        this.linkRepository = Objects.requireNonNull(linkRepository);
        this.snapshotLoader = Objects.requireNonNull(snapshotLoader);
    }

    public PageResponse<TransactionLinkItem> getLinks(
            String districtCode,
            String aptSeq,
            String matchMethod,
            String matcherVersion,
            String reviewStatus,
            String warning,
            Boolean sourceAvailable,
            Integer page,
            Integer size
    ) {
        return getLinks(districtCode, aptSeq, null, matchMethod, matcherVersion, reviewStatus, warning, sourceAvailable,
                page, size);
    }

    /**
     * 연결 목록. {@code apartmentId}가 있으면 그 아파트에 붙은 연결만이다(다른 필터와 AND, 경고 필터 경로 포함, S15P31F104-227 후속).
     */
    public PageResponse<TransactionLinkItem> getLinks(
            String districtCode,
            String aptSeq,
            Long apartmentId,
            String matchMethod,
            String matcherVersion,
            String reviewStatus,
            String warning,
            Boolean sourceAvailable,
            Integer page,
            Integer size
    ) {
        LinkFilter filter = new LinkFilter(
                RelinkQueryParameters.districtCode(districtCode),
                RelinkQueryParameters.aptSeq(aptSeq),
                RelinkQueryParameters.apartmentId(apartmentId),
                RelinkQueryParameters.matchMethod(matchMethod),
                RelinkQueryParameters.matcherVersion(matcherVersion),
                RelinkQueryParameters.reviewStatus(reviewStatus),
                sourceAvailable,
                ApartmentMatcher.MATCHER_VERSION
        );
        SourceWarning warningFilter = RelinkQueryParameters.warning(warning);
        int pageNumber = RelinkQueryParameters.page(page);
        int pageSize = RelinkQueryParameters.size(size);
        long offset = (long) pageNumber * pageSize;
        Supplier<ApartmentMatchSnapshot> snapshot = memoized();

        if (warningFilter == null) {
            long total = linkRepository.countLinks(filter);
            List<TransactionLinkItem> content = items(linkRepository.findLinks(filter, pageSize, offset), snapshot);
            return new PageResponse<>(content, total, pageNumber, pageSize, RelinkQueryParameters.totalPages(total, pageSize));
        }
        List<TransactionLinkItem> matching = items(linkRepository.findLinks(filter, null, 0), snapshot).stream()
                .filter(item -> item.warnings().contains(warningFilter.name()))
                .toList();
        long total = matching.size();
        List<TransactionLinkItem> content = matching.stream().skip(offset).limit(pageSize).toList();
        return new PageResponse<>(content, total, pageNumber, pageSize, RelinkQueryParameters.totalPages(total, pageSize));
    }

    /** 연결의 저장 거래와 최근 원문. {@code aptDong}이 비면 모든 동, {@code apartmentId}가 없으면 모든 아파트. */
    public PageResponse<LinkTransactionItem> getLinkTransactions(
            String aptSeq,
            String aptDong,
            Long apartmentId,
            Integer page,
            Integer size
    ) {
        String normalizedAptSeq = RelinkQueryParameters.requiredAptSeq(aptSeq);
        String normalizedAptDong = RelinkQueryParameters.aptDong(aptDong);
        RelinkQueryParameters.apartmentId(apartmentId);
        int pageNumber = RelinkQueryParameters.page(page);
        int pageSize = RelinkQueryParameters.size(size);
        long total = linkRepository.countLinkTransactions(normalizedAptSeq, normalizedAptDong, apartmentId);
        List<LinkTransactionItem> content = linkRepository.findLinkTransactions(
                        normalizedAptSeq, normalizedAptDong, apartmentId, pageSize, (long) pageNumber * pageSize
                ).stream()
                .map(TransactionReviewQueryService::transactionItem)
                .toList();
        return new PageResponse<>(content, total, pageNumber, pageSize, RelinkQueryParameters.totalPages(total, pageSize));
    }

    private List<TransactionLinkItem> items(List<LinkRow> rows, Supplier<ApartmentMatchSnapshot> snapshot) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<String> aptSeqs = new LinkedHashSet<>();
        rows.forEach(row -> aptSeqs.add(row.aptSeq()));
        Map<LinkKey, SourceSampleRow> samples = linkRepository.findSourceSamples(aptSeqs);
        return rows.stream().map(row -> item(row, samples.get(row.key()), snapshot)).toList();
    }

    private static TransactionLinkItem item(LinkRow row, SourceSampleRow sample, Supplier<ApartmentMatchSnapshot> snapshot) {
        AptTradeItem source = sample == null ? null : readOrNull(sample.payloadJson());
        List<Long> roadCandidates = source == null
                ? List.of()
                : SourceWarnings.roadCandidateIds(snapshot.get(), source);
        List<String> warnings = SourceWarnings.of(
                        row.apartmentId(),
                        row.address(),
                        row.legalDongCode(),
                        row.completionYearMonth(),
                        source,
                        roadCandidates
                ).stream()
                .map(Enum::name)
                .toList();
        return new TransactionLinkItem(
                row.aptSeq(),
                row.aptDong(),
                new TransactionLinkItem.Apartment(
                        row.apartmentId(),
                        row.apartmentName(),
                        row.address(),
                        row.completionYearMonth(),
                        row.legalDongCode(),
                        MatchKeySets.ofApartment(
                                row.apartmentName(), row.address(), row.dongName(), row.legalDongCode(), row.districtCode()
                        )
                ),
                row.transactionCount(),
                row.matchMethods(),
                row.matcherVersions(),
                row.sourceMissingCount() == 0,
                row.sourceMissingCount(),
                source == null ? null : new TransactionLinkItem.SourceSample(
                        sample.sourceId(),
                        sample.dedupKey(),
                        source.aptName(),
                        source.legalDongName(),
                        SourceWarnings.legalDongCode(source),
                        SourceWarnings.roadAddress(source),
                        source.jibun(),
                        source.buildYear(),
                        MatchKeySets.ofTrade(source)
                ),
                warnings,
                roadCandidates,
                row.reviewStatus().name(),
                row.reviewedBy(),
                row.reviewedAt(),
                row.reviewNote(),
                row.activeRuleId()
        );
    }

    private static LinkTransactionItem transactionItem(LinkTransactionRow row) {
        return new LinkTransactionItem(
                row.id(),
                row.dedupKey(),
                row.apartmentId(),
                row.dealDate(),
                row.exclusiveArea(),
                row.price(),
                row.floor(),
                row.aptDong(),
                row.canceled(),
                row.canceledDate(),
                row.matchMethod(),
                row.matcherVersion(),
                row.sourceId() != null,
                row.sourceId(),
                row.sourcePayloadJson() == null ? null : json(row.sourcePayloadJson())
        );
    }

    private Supplier<ApartmentMatchSnapshot> memoized() {
        return new Supplier<>() {
            private ApartmentMatchSnapshot value;

            @Override
            public ApartmentMatchSnapshot get() {
                if (value == null) {
                    value = snapshotLoader.load();
                }
                return value;
            }
        };
    }

    private static AptTradeItem readOrNull(String payloadJson) {
        try {
            return TradePayloadReader.read(payloadJson);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static JsonNode json(String payloadJson) {
        try {
            return OBJECT_MAPPER.readTree(payloadJson);
        } catch (JsonProcessingException exception) {
            return OBJECT_MAPPER.createObjectNode();
        }
    }
}
