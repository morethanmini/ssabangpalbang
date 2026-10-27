package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentKaptAliasRepository.KaptAliasRow;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository.CandidateLinkRow;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository.MergeApartmentRow;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository.MergeHistoryRow;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover.MoveCounts;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request.ApartmentMergeRequest;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.AbsorbedApartmentSnapshot;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate.LinkedApartment;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeHistoryItem;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.MergeWarning;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunningException;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 분할 단지 병합(S15P31F104-238, ADMIN-BE-004). K-apt가 한 물리 단지를 단지코드 여러 개로 나눠 등록해 생긴 아파트 행들을
 * 대표 1개로 합친다. 되돌리기(분리)와 자동 병합은 없다(2026-10-22 사용자 결정).
 *
 * <ul>
 *   <li><b>조건:</b> 대표·흡수 모두 있고 서로 다르며 흡수 1~5개, 모두 같은 시군구({@code district_code}). K-apt 단지를 수동 대표에
 *       흡수하지 않는다(223 전환을 먼저). 수동 단지는 흡수할 수 없다(2026-10-26 결정 D1, 223 삭제·이관으로 정리).
 *       이름에 {@code 임대}가 들어간 단지는 병합하지 않는다.</li>
 *   <li><b>한 트랜잭션:</b> 행 잠금(id 순) → 검증 → 별칭 생성 → 참조 이전({@link ApartmentReferenceMover}) → 흡수 행 삭제 →
 *       대표 세대수·주차를 별칭 합계로 → 이력. 어느 단계든 실패하면 전체 롤백이다.</li>
 *   <li><b>별칭:</b> 대표가 K-apt 단지면 대표 자신의 코드(PRIMARY)와 흡수한 K-apt 코드(ABSORBED)를 현재 아파트 값으로 남긴다. 이미
 *       별칭이 있는 아파트(이전 병합의 대표)는 그 별칭을 그대로 쓴다. 수동 단지는 별칭을 만들지 않고, 흡수 대상이 모두 수동 단지라
 *       흡수할 K-apt 단지코드가 없으면 대표 PRIMARY 별칭도 만들지 않는다.</li>
 *   <li><b>대표 값:</b> 이름·주소·좌표·법정동·준공연월은 대표 값 그대로, 세대수·주차는 별칭 합계(값 있는 것만, 모두 없으면 NULL).
 *       별칭이 없으면(대표가 수동 단지) 대표 값을 바꾸지 않는다. {@code id}·{@code complex_code}는 바꾸지 않는다.</li>
 *   <li><b>적재 Job과 배타:</b> 162 {@link IngestJobRunner#runExclusive} 잠금 안에서 트랜잭션을 실행·커밋한다. 적재 Job이 실행
 *       중이면 409다(병합 도중 동기화가 흡수 단지코드를 새 행으로 INSERT하지 않게).</li>
 * </ul>
 *
 * <p>아파트 상세 등 아파트 id 기반 캐시는 없다(경로 POI 캐시는 대표 좌표가 그대로라 비우지 않는다).
 */
@Service
public class ApartmentMergeService {

    static final int MAX_ABSORBED = 5;
    static final String RENTAL_KEYWORD = "임대";

    private static final Logger log = LoggerFactory.getLogger(ApartmentMergeService.class);
    private static final TypeReference<List<AbsorbedApartmentSnapshot>> SNAPSHOT_LIST = new TypeReference<>() {
    };
    private static final TypeReference<LinkedHashMap<String, Integer>> COUNT_MAP = new TypeReference<>() {
    };

    private final ApartmentMergeRepository mergeRepository;
    private final ApartmentKaptAliasRepository aliasRepository;
    private final ApartmentReferenceMover referenceMover;
    private final IngestJobRunner ingestJobRunner;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public ApartmentMergeService(
            ApartmentMergeRepository mergeRepository,
            ApartmentKaptAliasRepository aliasRepository,
            ApartmentReferenceMover referenceMover,
            IngestJobRunner ingestJobRunner,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this.mergeRepository = Objects.requireNonNull(mergeRepository);
        this.aliasRepository = Objects.requireNonNull(aliasRepository);
        this.referenceMover = Objects.requireNonNull(referenceMover);
        this.ingestJobRunner = Objects.requireNonNull(ingestJobRunner);
        this.transactionTemplate = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    /**
     * 실행과 같은 검증·계산으로 이전·삭제 건수, 병합 후 합계, 경고를 돌려준다. 데이터를 바꾸지 않고 잠그지도 않는다.
     *
     * @throws BusinessException 실행과 같은 400·404
     */
    public ApartmentMergePreviewResponse preview(ApartmentMergeRequest request) {
        MergeTarget target = MergeTarget.of(request);
        Map<Long, MergeApartmentRow> apartments = validate(target, mergeRepository.findApartments(target.allIds()));
        AliasPlan plan = planAliases(target, apartments, aliasRepository.findByApartmentIds(target.allIds()));
        MoveCounts counts = referenceMover.count(target.representativeId(), target.absorbedIds());
        return new ApartmentMergePreviewResponse(
                counts.moves(),
                counts.deletions(),
                plan.householdCount(),
                plan.parkingSpaceCount(),
                warnings(target, apartments)
        );
    }

    /**
     * @param actorId 인증된 관리자의 관리자 계정(admin_account) id(BE-071). HTTP 경로에서는 항상 있다
     * @throws BusinessException 400 대상·시군구·K-apt→수동·임대, 404 아파트 없음(이미 병합된 흡수 대상 포함), 409 적재 실행 중
     */
    public ApartmentMergeResponse merge(ApartmentMergeRequest request, Long actorId) {
        MergeTarget target = MergeTarget.of(request);
        MergeOutcome outcome;
        try {
            outcome = ingestJobRunner.runExclusive(
                    () -> transactionTemplate.execute(status -> mergeInTransaction(target, actorId))
            );
        } catch (IngestJobRunningException exception) {
            log.info("[admin-apartment-merge] 적재 실행 중이라 병합 거절 · representativeId={} · absorbedIds={} · "
                            + "jobExecutionId={}",
                    target.representativeId(), target.absorbedIds(), exception.getJobExecutionId());
            throw new BusinessException(ErrorCode.APARTMENT_MERGE_INGEST_RUNNING);
        }
        if (outcome == null) {
            throw new IllegalStateException("병합 트랜잭션이 결과를 돌려주지 않았습니다.");
        }
        log.info("[admin-apartment-merge] 병합 · mergeHistoryId={} · representativeId={} · absorbedIds={} · mergedBy={} · "
                        + "moves={} · deletions={}",
                outcome.historyId(), target.representativeId(), target.absorbedIds(), actorId,
                outcome.counts().moves(), outcome.counts().deletions());
        return new ApartmentMergeResponse(
                outcome.historyId(),
                target.representativeId(),
                outcome.counts().moves(),
                outcome.counts().deletions()
        );
    }

    /** 이 아파트가 대표였거나 흡수된 병합 이력(최근순). 흡수돼 지금은 없는 id로도 조회할 수 있다. */
    public List<ApartmentMergeHistoryItem> getHistory(long apartmentId) {
        return mergeRepository.findHistory(apartmentId).stream()
                .map(this::toHistoryItem)
                .toList();
    }

    /**
     * 같은 aptSeq가 같은 시군구 아파트 2개 이상에 연결된 병합 후보(aptSeq 오름차순). 이름에 {@code 임대}가 들어간 아파트는 뺀다.
     * 매칭 오류로 묶인 다른 단지 쌍이 섞일 수 있어 병합은 관리자가 확인한 뒤에만 한다.
     *
     * @param districtCode 시군구 코드 5자리. 비면 전체
     */
    public List<ApartmentMergeCandidate> findCandidates(String districtCode) {
        String normalized = districtCode == null || districtCode.isBlank() ? null : districtCode.trim();
        if (normalized != null && !normalized.matches("[0-9]{5}")) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of(
                    "field", "districtCode",
                    "reason", "시군구 코드는 숫자 5자리여야 합니다."
            ));
        }
        Map<String, List<LinkedApartment>> groups = new LinkedHashMap<>();
        Map<String, String> aptSeqByGroup = new HashMap<>();
        for (CandidateLinkRow row : mergeRepository.findCandidateLinks(normalized)) {
            String key = row.aptSeq() + "|" + row.districtCode();
            aptSeqByGroup.putIfAbsent(key, row.aptSeq());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new LinkedApartment(row.apartmentId(), row.name(), row.transactionCount()));
        }
        return groups.entrySet().stream()
                .map(entry -> new ApartmentMergeCandidate(aptSeqByGroup.get(entry.getKey()), entry.getValue()))
                .toList();
    }

    // ---------------------------------------------------------------------
    // 병합 트랜잭션
    // ---------------------------------------------------------------------

    private MergeOutcome mergeInTransaction(MergeTarget target, Long actorId) {
        long representativeId = target.representativeId();
        List<Long> absorbedIds = target.absorbedIds();

        Map<Long, MergeApartmentRow> apartments = validate(target, mergeRepository.lockApartments(target.allIds()));
        AliasPlan plan = planAliases(target, apartments, aliasRepository.findByApartmentIds(target.allIds()));
        String snapshot = toJson(absorbedIds.stream().map(id -> snapshot(apartments.get(id))).toList());

        plan.newAliases().forEach(aliasRepository::insert);
        MoveCounts counts = referenceMover.move(representativeId, absorbedIds);
        int deleted = mergeRepository.deleteApartments(absorbedIds);
        if (deleted != absorbedIds.size()) {
            // 잠근 행이라 일어나지 않아야 한다. 일부만 지운 채 커밋하지 않는다.
            throw new IllegalStateException("흡수 아파트 삭제 건수가 맞지 않습니다: " + deleted + "/" + absorbedIds.size());
        }
        if (plan.hasAliases()) {
            aliasRepository.applyAliasTotals(representativeId);
        }
        long historyId = mergeRepository.insertHistory(
                representativeId,
                absorbedIds,
                snapshot,
                toJson(counts.moves()),
                toJson(counts.deletions()),
                actorId
        );
        return new MergeOutcome(historyId, counts);
    }

    // ---------------------------------------------------------------------
    // 검증·계획
    // ---------------------------------------------------------------------

    /** 조건을 검사하고 id → 행을 돌려준다. */
    private static Map<Long, MergeApartmentRow> validate(MergeTarget target, List<MergeApartmentRow> rows) {
        Map<Long, MergeApartmentRow> apartments = rows.stream()
                .collect(Collectors.toMap(MergeApartmentRow::id, Function.identity()));
        List<Long> missing = target.allIds().stream().filter(id -> !apartments.containsKey(id)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new BusinessException(ErrorCode.APARTMENT_NOT_FOUND, Map.of("missingApartmentIds", missing));
        }

        MergeApartmentRow representative = apartments.get(target.representativeId());
        String districtCode = representative.districtCode();
        List<Long> otherDistrict = target.absorbedIds().stream()
                .filter(id -> districtCode == null || !districtCode.equals(apartments.get(id).districtCode()))
                .toList();
        if (!otherDistrict.isEmpty()) {
            throw new BusinessException(ErrorCode.APARTMENT_MERGE_DISTRICT_MISMATCH, Map.of(
                    "mismatchedApartmentIds", otherDistrict
            ));
        }

        // 2026-10-26 결정 D1: 수동 단지를 흡수하면 매칭 키가 사라져 다음 수집이 그 단지에 붙은 거래를 떼어낸다. 수동 단지는 223 삭제·이관으로 정리한다.
        List<Long> manualAbsorbed = target.absorbedIds().stream()
                .filter(id -> apartments.get(id).source() == ApartmentSource.MANUAL)
                .toList();
        if (!manualAbsorbed.isEmpty()) {
            throw new BusinessException(ErrorCode.APARTMENT_MERGE_MANUAL_NOT_ALLOWED, Map.of(
                    "manualApartmentIds", manualAbsorbed,
                    "transferPath", AdminApartmentPaths.APARTMENTS + "/{manualId}/transfer/preview"
            ));
        }

        if (representative.source() == ApartmentSource.MANUAL) {
            List<Long> kaptAbsorbed = target.absorbedIds().stream()
                    .filter(id -> apartments.get(id).source() == ApartmentSource.KAPT)
                    .toList();
            if (!kaptAbsorbed.isEmpty()) {
                throw new BusinessException(ErrorCode.APARTMENT_MERGE_KAPT_INTO_MANUAL, Map.of(
                        "kaptApartmentIds", kaptAbsorbed
                ));
            }
        }

        List<Long> rental = target.allIds().stream()
                .filter(id -> isRental(apartments.get(id).name()))
                .toList();
        if (!rental.isEmpty()) {
            throw new BusinessException(ErrorCode.APARTMENT_MERGE_RENTAL_NOT_ALLOWED, Map.of("apartmentIds", rental));
        }
        return apartments;
    }

    static boolean isRental(String name) {
        return name != null && name.contains(RENTAL_KEYWORD);
    }

    /**
     * 병합 후 대표에 남을 별칭과 새로 만들 별칭, 세대수·주차 합계를 계산한다. 별칭이 이미 있는 아파트는 그 별칭을 쓰고, 없는 K-apt
     * 단지는 현재 아파트 값으로 새 별칭을 만든다(대표면 PRIMARY, 흡수면 ABSORBED). 수동 단지는 별칭이 없다. 흡수할 K-apt
     * 단지코드가 없으면(대표에 기존 별칭이 없고 흡수가 모두 수동 단지) 아무 별칭도 만들지 않고 대표 값을 유지한다.
     */
    private static AliasPlan planAliases(
            MergeTarget target,
            Map<Long, MergeApartmentRow> apartments,
            List<KaptAliasRow> existing
    ) {
        Map<Long, List<KaptAliasRow>> existingByApartment = existing.stream()
                .collect(Collectors.groupingBy(KaptAliasRow::apartmentId));
        long representativeId = target.representativeId();
        List<KaptAliasRow> merged = new ArrayList<>();
        List<KaptAliasRow> created = new ArrayList<>();
        // 흡수 쪽에서 K-apt 단지코드가 하나도 오지 않으면(흡수가 모두 수동 단지) 별칭을 만들지 않는다(I/O "MANUAL 흡수: 별칭 행 없음").
        boolean absorbsKaptCode = !existingByApartment.getOrDefault(representativeId, List.of()).isEmpty();
        for (Long id : target.allIds()) {
            List<KaptAliasRow> aliases = existingByApartment.getOrDefault(id, List.of());
            if (!aliases.isEmpty()) {
                merged.addAll(aliases);
                absorbsKaptCode |= id != representativeId;
                continue;
            }
            MergeApartmentRow apartment = apartments.get(id);
            if (apartment.source() != ApartmentSource.KAPT) {
                continue;
            }
            absorbsKaptCode |= id != representativeId;
            KaptAliasRow alias = new KaptAliasRow(
                    apartment.complexCode(),
                    representativeId,
                    id == representativeId ? KaptAliasRole.PRIMARY : KaptAliasRole.ABSORBED,
                    apartment.name(),
                    apartment.address(),
                    apartment.legalDongCode(),
                    apartment.dongName(),
                    apartment.householdCount(),
                    apartment.parkingSpaceCount()
            );
            created.add(alias);
            merged.add(alias);
        }
        if (!absorbsKaptCode) {
            MergeApartmentRow representative = apartments.get(representativeId);
            return new AliasPlan(List.of(), false, representative.householdCount(), representative.parkingSpaceCount());
        }
        return new AliasPlan(
                List.copyOf(created),
                true,
                sum(merged.stream().map(KaptAliasRow::householdCount).toList()),
                sum(merged.stream().map(KaptAliasRow::parkingSpaceCount).toList())
        );
    }

    /** 값이 있는 것만 더한다. 모두 없으면 null(DB {@code SUM}과 같다). */
    static Integer sum(List<Integer> values) {
        Integer total = null;
        for (Integer value : values) {
            if (value != null) {
                total = total == null ? value : total + value;
            }
        }
        return total;
    }

    /**
     * 수동 단지 흡수가 금지(2026-10-26 D1)되고 수동 대표에는 K-apt 단지도 흡수할 수 없으므로, 검증을 통과한 병합은 모두 K-apt 단지끼리다.
     * 예전 경고 {@code REPRESENTATIVE_MANUAL}·{@code ABSORBED_MANUAL}은 더 나오지 않는다.
     */
    private List<MergeWarning> warnings(MergeTarget target, Map<Long, MergeApartmentRow> apartments) {
        List<MergeWarning> warnings = new ArrayList<>();
        int reportsInProgress = mergeRepository.countReportsInProgress(target.absorbedIds());
        if (reportsInProgress > 0) {
            warnings.add(new MergeWarning(MergeWarning.REPORT_IN_PROGRESS,
                    "흡수할 아파트에 생성 대기·진행 중인 리포트가 " + reportsInProgress + "건 있습니다. 생성 요청이 흡수 아파트 id로 "
                            + "처리권을 요청하면 충돌로 끝날 수 있으니 완료된 뒤 병합하는 것을 권장합니다."));
        }
        int deletedRules = mergeRepository.countDeletedMatchRules(target.absorbedIds());
        if (deletedRules > 0) {
            warnings.add(new MergeWarning(MergeWarning.DELETED_MATCH_RULE_MOVED,
                    "흡수할 아파트를 가리키던 지운 수동 매칭 규칙 " + deletedRules + "건이 대표로 옮겨집니다. 그 aptSeq(+동) 거래는 "
                            + "대표에 자동 매칭되지 않습니다."));
        }
        int unfinishedRelinks = mergeRepository.countUnfinishedRelinks(target.absorbedIds());
        if (unfinishedRelinks > 0) {
            warnings.add(new MergeWarning(MergeWarning.UNFINISHED_RELINK,
                    "흡수할 아파트를 목표로 한 미완료 재연결(RUNNING·PARTIAL·FAILED)이 " + unfinishedRelinks + "건 있습니다. "
                            + "병합 뒤 재시도하면 없어진 아파트를 가리켜 실패할 수 있으니, 먼저 재시도해 끝내거나 대표 아파트로 "
                            + "새로 재연결해 주세요."));
        }
        if (ingestJobRunner.isIngestActive()) {
            warnings.add(new MergeWarning(MergeWarning.INGEST_RUNNING,
                    "아파트·실거래 적재가 실행 중이라 지금 병합하면 거절됩니다(409). 적재가 끝난 뒤 실행해 주세요."));
        }
        return List.copyOf(warnings);
    }

    // ---------------------------------------------------------------------
    // 변환
    // ---------------------------------------------------------------------

    private static AbsorbedApartmentSnapshot snapshot(MergeApartmentRow apartment) {
        return new AbsorbedApartmentSnapshot(
                apartment.id(),
                apartment.complexCode(),
                apartment.source(),
                apartment.name(),
                apartment.address(),
                apartment.latitude(),
                apartment.longitude(),
                apartment.householdCount(),
                apartment.parkingSpaceCount()
        );
    }

    private ApartmentMergeHistoryItem toHistoryItem(MergeHistoryRow row) {
        return new ApartmentMergeHistoryItem(
                row.id(),
                row.representativeId(),
                row.absorbedIds(),
                fromJson(row.absorbedSnapshotJson(), SNAPSHOT_LIST),
                fromJson(row.movedCountsJson(), COUNT_MAP),
                fromJson(row.deletedCountsJson(), COUNT_MAP),
                row.mergedBy(),
                row.mergedAt()
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("병합 이력을 JSON으로 바꾸지 못했습니다.", exception);
        }
    }

    private <T> T fromJson(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("병합 이력 JSON을 읽지 못했습니다.", exception);
        }
    }

    // ---------------------------------------------------------------------
    // 내부 타입
    // ---------------------------------------------------------------------

    /** 검증한 요청. {@code allIds}는 대표 먼저, 그다음 흡수 요청 순서다. */
    record MergeTarget(long representativeId, List<Long> absorbedIds) {

        static MergeTarget of(ApartmentMergeRequest request) {
            if (request == null || request.representativeId() == null || request.absorbedIds() == null) {
                throw invalid("대표 아파트와 흡수할 아파트를 입력해 주세요.");
            }
            List<Long> absorbed = request.absorbedIds();
            if (absorbed.isEmpty() || absorbed.size() > MAX_ABSORBED) {
                throw invalid("흡수할 아파트는 1개 이상 " + MAX_ABSORBED + "개 이하로 골라 주세요.");
            }
            if (request.representativeId() < 1 || absorbed.stream().anyMatch(id -> id == null || id < 1)) {
                throw invalid("아파트 ID는 1 이상이어야 합니다.");
            }
            Set<Long> distinct = new HashSet<>(absorbed);
            if (distinct.size() != absorbed.size()) {
                throw invalid("흡수할 아파트에 같은 ID가 두 번 이상 있습니다.");
            }
            if (distinct.contains(request.representativeId())) {
                throw invalid("대표 아파트는 흡수 대상에 넣을 수 없습니다.");
            }
            return new MergeTarget(request.representativeId(), List.copyOf(absorbed));
        }

        List<Long> allIds() {
            List<Long> ids = new ArrayList<>(absorbedIds.size() + 1);
            ids.add(representativeId);
            ids.addAll(absorbedIds);
            return ids;
        }

        private static BusinessException invalid(String reason) {
            return new BusinessException(ErrorCode.APARTMENT_MERGE_INVALID_TARGET, Map.of("reason", reason));
        }
    }

    /**
     * @param newAliases     병합 때 새로 만들 별칭
     * @param hasAliases     병합 후 대표에 별칭이 하나라도 있으면 true(세대수·주차를 별칭 합계로 맞춘다)
     */
    private record AliasPlan(
            List<KaptAliasRow> newAliases,
            boolean hasAliases,
            Integer householdCount,
            Integer parkingSpaceCount
    ) {
    }

    private record MergeOutcome(long historyId, MoveCounts counts) {
    }
}
