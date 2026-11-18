package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Invalid;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer.Normalized;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Partition 1개(구·월) 응답에서 같은 {@code dedup_key}로 정규화되는 거래(쌍둥이 거래)를 응답 순서와 무관하게
 * 같은 1건으로 정한다(docs/BATCH_INGEST.md 10.5).
 *
 * <p>"같은 키는 마지막 1건만 UPSERT"(160 스펙)에서 "마지막"을 API 응답 순서가 아니라 아래 안정 정렬 순서의 마지막으로 정한다.
 * 응답 순서는 보장되지 않아 응답 순서를 쓰면 재수집마다 남는 값이 바뀔 수 있다.
 * <ol>
 *   <li>해제 여부: 해제 거래가 앞, 해제되지 않은 거래가 뒤</li>
 *   <li>가격 오름차순</li>
 *   <li>해제일 오름차순(없으면 앞)</li>
 *   <li>원문 필드 전체(문자열 사전순). 여기까지 같으면 두 항목은 원문이 모두 같아 어느 쪽이어도 결과가 같다.</li>
 * </ol>
 * 즉 남는 1건은 "해제되지 않은 거래 중 가격이 가장 큰 거래"다.
 *
 * <p>쌍둥이 항목은 버리지 않고 그 자리에 남는 1건을 넣어 돌려준다. 항목 수가 그대로라 {@code fetched}·{@code matched}
 * 집계가 바뀌지 않고, 쌍둥이가 Chunk 경계에 걸려도 두 Chunk가 같은 값을 쓰므로 두 번째 쓰기는 변경없음이 된다.
 *
 * <p>숫자 해석에 실패한 항목({@code PARSE_ERROR}, {@code gap_key} = dedup_key) 중 정상 항목과 dedup_key가 같은 것도
 * 쌍둥이로 보고 남는 1건으로 바꾼다(2026-10-21, 164-A). 결손으로 두면 같은 키가 저장과 PENDING 결손에 동시에 남아
 * 불변식 5가 깨지고, Chunk 순서에 따라 RESOLVED·PENDING이 갈린다. 바뀐 항목은 정상 거래로 처리되므로 {@code matched}로
 * 세고 {@code fetched = matched + gap + excluded}(207 제외 규칙 반영)는 그대로다. 같은 키의 정상 항목이 없는 {@code PARSE_ERROR}와 키를 만들 수 없는
 * 항목({@code INVALID_FIELD}, RAW 키)은 건드리지 않는다.
 */
final class TradeDuplicateResolver {

    private static final List<Function<AptTradeItem, String>> RAW_FIELDS = List.of(
            AptTradeItem::aptName,
            AptTradeItem::aptSeq,
            AptTradeItem::dealYear,
            AptTradeItem::dealMonth,
            AptTradeItem::dealDay,
            AptTradeItem::dealAmount,
            AptTradeItem::exclusiveArea,
            AptTradeItem::floor,
            AptTradeItem::cancellationType,
            AptTradeItem::roadName,
            AptTradeItem::roadMainNumber,
            AptTradeItem::roadSubNumber,
            AptTradeItem::sigunguCode,
            AptTradeItem::legalDongCode,
            AptTradeItem::aptDong,
            AptTradeItem::cancellationDay,
            AptTradeItem::legalDongName,
            // 207 원문 필드. 앞 필드가 모두 같은 쌍둥이도 응답 순서와 무관하게 정해지도록 마지막에 비교한다.
            AptTradeItem::jibun,
            AptTradeItem::buildYear
    );

    static final Comparator<Candidate> ORDER = Comparator
            .comparing((Candidate candidate) -> !candidate.normalized().canceled())
            .thenComparingLong(candidate -> candidate.normalized().price())
            .thenComparing(
                    candidate -> candidate.normalized().canceledDate(),
                    Comparator.nullsFirst(Comparator.<LocalDate>naturalOrder())
            )
            .thenComparing(Candidate::item, TradeDuplicateResolver::compareRaw);

    private TradeDuplicateResolver() {
    }

    /**
     * 같은 순서·같은 크기의 목록을 돌려준다. 쌍둥이 자리(같은 키의 정상 항목, 그 키의 {@code PARSE_ERROR} 항목)에는
     * 정렬 순서상 마지막 정상 거래가 들어간다.
     */
    static List<AptTradeItem> resolve(List<AptTradeItem> items) {
        List<String> keys = new ArrayList<>(items.size());
        List<String> parseErrorKeys = new ArrayList<>(items.size());
        Map<String, Candidate> survivors = new HashMap<>();
        int keyed = 0;
        for (AptTradeItem item : items) {
            TradeNormalizer.Result result = TradeNormalizer.normalize(item);
            if (result instanceof Normalized normalized) {
                keyed++;
                keys.add(normalized.dedupKey());
                parseErrorKeys.add(null);
                survivors.merge(
                        normalized.dedupKey(),
                        new Candidate(item, normalized),
                        (current, next) -> ORDER.compare(current, next) >= 0 ? current : next
                );
            } else {
                keys.add(null);
                parseErrorKeys.add(result instanceof Invalid invalid && invalid.reason() == GapReasonCode.PARSE_ERROR
                        ? invalid.gapKey()
                        : null);
            }
        }
        boolean absorbsParseError = parseErrorKeys.stream().anyMatch(key -> key != null && survivors.containsKey(key));
        if (survivors.size() == keyed && !absorbsParseError) {
            return items;
        }
        List<AptTradeItem> resolved = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            String key = keys.get(index) != null ? keys.get(index) : parseErrorKeys.get(index);
            Candidate survivor = key == null ? null : survivors.get(key);
            resolved.add(survivor == null ? items.get(index) : survivor.item());
        }
        return resolved;
    }

    private static int compareRaw(AptTradeItem left, AptTradeItem right) {
        for (Function<AptTradeItem, String> field : RAW_FIELDS) {
            int compared = nullToEmpty(field.apply(left)).compareTo(nullToEmpty(field.apply(right)));
            if (compared != 0) {
                return compared;
            }
        }
        return 0;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    record Candidate(AptTradeItem item, Normalized normalized) {
    }
}
