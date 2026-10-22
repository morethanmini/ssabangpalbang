package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptDetailInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
import com.ssafy.ssabangpalbang.apartment.dataload.support.ApartmentFieldMapper;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSnapshotRepository.ApartmentSnapshot;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import com.ssafy.ssabangpalbang.batch.support.ApartmentAddressNormalizer;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.retry.support.RetryTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 단지목록 항목 1건에 기본·상세정보와 좌표를 붙여 저장 대상 또는 결손으로 만든다. 항목을 거르지 않는다(null 반환 없음).
 *
 * <ul>
 *   <li>kaptCode 없음 → {@code INVALID_FIELD} 결손({@code RAW:} 키). kaptName 없는 신규 단지 → {@code INVALID_FIELD}
 *       결손, kaptName 없는 기존 단지 → 기존 이름 유지</li>
 *   <li>기본정보 item 없음 → {@code BASIC_INFO_NOT_FOUND} 결손</li>
 *   <li>좌표 조회는 신규 단지, 기존 좌표 없음, 정규화 주소 변경 시에만 한다. 그 외에는 기존 좌표를 유지한다.</li>
 *   <li>신규 단지가 도로명·지번 모두 좌표 없음 → {@code GEOCODING_FAILED} 결손. 기존 단지는 기존 좌표 유지</li>
 *   <li>외부 API 장애({@code ExternalApiException})는 재시도 후 그대로 던져 Partition을 실패시킨다.</li>
 * </ul>
 */
public class ApartmentSyncProcessor implements ItemProcessor<AptListItem, ApartmentSyncItem> {

    private final AptBasisInfoClient basisInfoClient;
    private final KakaoGeocodingClient geocodingClient;
    private final ApartmentSnapshotRepository snapshotRepository;
    private final RetryTemplate retryTemplate;

    public ApartmentSyncProcessor(
            AptBasisInfoClient basisInfoClient,
            KakaoGeocodingClient geocodingClient,
            ApartmentSnapshotRepository snapshotRepository,
            RetryTemplate retryTemplate
    ) {
        this.basisInfoClient = Objects.requireNonNull(basisInfoClient);
        this.geocodingClient = Objects.requireNonNull(geocodingClient);
        this.snapshotRepository = Objects.requireNonNull(snapshotRepository);
        this.retryTemplate = Objects.requireNonNull(retryTemplate);
    }

    @Override
    public ApartmentSyncItem process(AptListItem item) {
        String complexCode = item.kaptCode();
        if (complexCode == null) {
            Map<String, String> payload = payload(item, null);
            return new ApartmentSyncItem.Gap(RawGapKey.of(payload), ApartmentGapReason.INVALID_FIELD, payload);
        }
        Optional<ApartmentSnapshot> existing = snapshotRepository.findByComplexCode(complexCode);
        // name은 NOT NULL이라(제안 행 검사) 이름이 빈 기존 단지는 기존 이름을 넘기고, 신규 단지는 저장하지 않는다.
        String name = item.kaptName() != null ? item.kaptName() : existing.map(ApartmentSnapshot::name).orElse(null);
        if (name == null) {
            return new ApartmentSyncItem.Gap(complexCode, ApartmentGapReason.INVALID_FIELD, payload(item, null));
        }
        Optional<AptBasisInfo> basicResult = withRetry(() -> basisInfoClient.getBasic(complexCode));
        if (basicResult.isEmpty()) {
            return new ApartmentSyncItem.Gap(
                    complexCode, ApartmentGapReason.BASIC_INFO_NOT_FOUND, payload(item, null)
            );
        }
        AptBasisInfo basic = basicResult.get();
        AptDetailInfo detail = withRetry(() -> basisInfoClient.getDetail(complexCode))
                .orElse(new AptDetailInfo(null, null));
        String address = basic.doroJuso() != null ? basic.doroJuso() : basic.kaptAddr();

        Coordinate coordinate;
        if (existing.isEmpty()) {
            Optional<Coordinate> found = findCoordinate(basic);
            if (found.isEmpty()) {
                return new ApartmentSyncItem.Gap(
                        complexCode, ApartmentGapReason.GEOCODING_FAILED, payload(item, basic)
                );
            }
            coordinate = found.get();
        } else {
            // 좌표 컬럼은 NOT NULL이고 PostgreSQL은 ON CONFLICT 판정 전에 제안 행의 NOT NULL을 검사하므로,
            // 다시 찾지 않거나 찾지 못하면 null 대신 기존 좌표를 넘긴다.
            Coordinate kept = new Coordinate(existing.get().longitude(), existing.get().latitude());
            coordinate = needsGeocoding(existing.get(), address)
                    ? findCoordinate(basic).orElse(kept)
                    : kept;
        }

        return new ApartmentSyncItem.Upsert(
                complexCode,
                name,
                address,
                ApartmentFieldMapper.districtCode(item.bjdCode()),
                item.as2(),
                item.as3(),
                ApartmentFieldMapper.legalDongCode(item.bjdCode()),
                coordinate.longitude(),
                coordinate.latitude(),
                ApartmentFieldMapper.householdCount(basic.kaptdaCnt()),
                ApartmentFieldMapper.completionYearMonth(basic.kaptUsedate()),
                ApartmentFieldMapper.parkingSpaceCount(detail.kaptdPcnt(), detail.kaptdPcntu())
        );
    }

    private boolean needsGeocoding(ApartmentSnapshot existing, String newAddress) {
        return !existing.hasCoordinate() || ApartmentAddressNormalizer.changed(existing.address(), newAddress);
    }

    private Optional<Coordinate> findCoordinate(AptBasisInfo basic) {
        Optional<Coordinate> byRoad = withRetry(() -> geocodingClient.find(basic.doroJuso()));
        if (byRoad.isPresent()) {
            return byRoad;
        }
        if (basic.kaptAddr() == null || basic.kaptAddr().equals(basic.doroJuso())) {
            return Optional.empty();
        }
        return withRetry(() -> geocodingClient.find(basic.kaptAddr()));
    }

    private <T> T withRetry(Supplier<T> call) {
        return retryTemplate.execute(context -> call.get());
    }

    private Map<String, String> payload(AptListItem item, AptBasisInfo basic) {
        Map<String, String> payload = new LinkedHashMap<>();
        put(payload, "kaptCode", item.kaptCode());
        put(payload, "kaptName", item.kaptName());
        put(payload, "bjdCode", item.bjdCode());
        put(payload, "as2", item.as2());
        put(payload, "as3", item.as3());
        if (basic != null) {
            put(payload, "doroJuso", basic.doroJuso());
            put(payload, "kaptAddr", basic.kaptAddr());
        }
        return payload;
    }

    private void put(Map<String, String> payload, String key, String value) {
        if (value != null && !value.isBlank()) {
            payload.put(key, value.trim());
        }
    }
}
