package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository.ManualApartmentValues;
import com.ssafy.ssabangpalbang.apartment.admin.ManualMatchingImpactCalculator.MatchingKeys;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateVerdict;
import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptLinkDecision;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentSearchCondition;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentUpdateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentConvertRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentDuplicateCheckRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.KaptDistinctRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ManualApartmentInput;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentDetailResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentListItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentGeocodeResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptDuplicateItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptLinkDecisionResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.MatchingImpactWarning;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunningException;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 관리자 아파트 기준정보 API(S15P31F104-223, ADMIN-BE-001): 조회, 중복 확인, 지오코딩, 수동 등록·수정, K-apt 전환·별개 확정.
 *
 * <ul>
 *   <li>수동 단지: {@code complex_code = MANUAL-{UUID v4}}, {@code source = MANUAL}. 선택값은 모르면 NULL이다.</li>
 *   <li>등록은 서버가 중복 확인을 다시 한다. {@code KAPT_LOAD_FAILED}면 무조건 거부하고, {@code DUPLICATE_SUSPECTED}면
 *       {@code confirmDistinct=true}이고 확인한 후보가 지금 후보를 모두 포함할 때만 등록한다. 확인한 후보 id는
 *       {@code source_note} 끝에 기록한다. 같은 시군구 등록은 트랜잭션 advisory lock으로 한 건씩 처리한다.</li>
 *   <li>수정은 {@code MANUAL} 단지만 한다({@code KAPT}는 동기화가 값을 덮으므로 409).</li>
 *   <li>전환·별개 확정은 동기화가 보류한 PENDING {@code MANUAL_DUPLICATE_SUSPECTED} 결손이 있어야 한다. 결정 기록과 결손
 *       해결({@code ADMIN:{관리자 계정 id}})을 같은 트랜잭션에서 한다. 단지를 삭제하거나
 *       {@code apartment.id}를 바꾸지 않는다. 그 kaptCode의 행·별칭이 이미 있으면 결손 유무보다 먼저 409다.</li>
 *   <li>등록·전환·별개 확정은 162 {@link IngestJobRunner#runExclusive} 잠금 안에서 트랜잭션을 실행·커밋한다(2026-10-26 검토).
 *       적재 Job·파이프라인·다른 관리자 변경이 실행 중이면 409 {@code ADMIN_APARTMENT_INGEST_RUNNING}이다(동기화와 같은 단지를
 *       동시에 만드는 경쟁 방지). 카카오 호출은 잠금 밖에서 한다.</li>
 *   <li>수정과 {@code confirmDistinct} 등록 응답에는 다음 수집에서 매칭이 바뀔 수 있는 저장 거래 경고를 붙인다(2026-10-26 결정
 *       D1, {@link ManualMatchingImpactCalculator}). 막지 않는다.</li>
 * </ul>
 *
 * <p>카카오 주소 검색은 트랜잭션 밖에서 호출한다(외부 호출 동안 커넥션을 잡지 않는다). {@code actorId}는
 * BE-071 관리자 세션의 관리자 계정 id다(컨트롤러가 {@code AdminPrincipal}에서 넘긴다).
 */
@Service
public class AdminApartmentService {

    static final double MIN_LATITUDE = 33.0;
    static final double MAX_LATITUDE = 38.7;
    static final double MIN_LONGITUDE = 124.5;
    static final double MAX_LONGITUDE = 131.9;

    private static final Logger log = LoggerFactory.getLogger(AdminApartmentService.class);
    private static final int MAX_SOURCE_NOTE_LENGTH = 500;
    /** 중복 확인 미리보기의 매칭 영향 계산에서 "아직 없는 단지"를 뜻하는 id(아파트 id는 1부터다). */
    private static final long NO_APARTMENT_ID = 0L;
    private static final String CONFIRMATION_PREFIX = "\n[중복 확인] 별개 단지로 확인한 후보 apartmentId=";

    private final AdminApartmentRepository apartmentRepository;
    private final ApartmentKaptLinkDecisionRepository decisionRepository;
    private final ApartmentDuplicateChecker duplicateChecker;
    private final AdminGeocodingService geocodingService;
    private final IngestGapRepository gapRepository;
    private final IngestJobRunner ingestJobRunner;
    private final ManualMatchingImpactCalculator impactCalculator;
    private final TransactionTemplate transactionTemplate;

    public AdminApartmentService(
            AdminApartmentRepository apartmentRepository,
            ApartmentKaptLinkDecisionRepository decisionRepository,
            ApartmentDuplicateChecker duplicateChecker,
            AdminGeocodingService geocodingService,
            IngestGapRepository gapRepository,
            IngestJobRunner ingestJobRunner,
            ManualMatchingImpactCalculator impactCalculator,
            PlatformTransactionManager transactionManager
    ) {
        this.apartmentRepository = Objects.requireNonNull(apartmentRepository);
        this.decisionRepository = Objects.requireNonNull(decisionRepository);
        this.duplicateChecker = Objects.requireNonNull(duplicateChecker);
        this.geocodingService = Objects.requireNonNull(geocodingService);
        this.gapRepository = Objects.requireNonNull(gapRepository);
        this.ingestJobRunner = Objects.requireNonNull(ingestJobRunner);
        this.impactCalculator = Objects.requireNonNull(impactCalculator);
        this.transactionTemplate = new TransactionTemplate(Objects.requireNonNull(transactionManager));
    }

    // ---------------------------------------------------------------------
    // 조회
    // ---------------------------------------------------------------------

    public PageResponse<AdminApartmentListItem> search(AdminApartmentSearchCondition condition) {
        List<AdminApartmentListItem> items = apartmentRepository.search(condition);
        long total = apartmentRepository.count(condition);
        int totalPages = (int) ((total + condition.size() - 1) / condition.size());
        return new PageResponse<>(items, total, condition.page(), condition.size(), totalPages);
    }

    public AdminApartmentDetailResponse getDetail(long apartmentId) {
        AdminApartmentDetailResponse detail = apartmentRepository.findDetail(apartmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
        return detail.withKaptLinkDecision(
                decisionRepository.findForApartment(detail.id(), detail.complexCode()).orElse(null)
        ).withKaptAliases(apartmentRepository.findKaptAliases(detail.id()));
    }

    /**
     * 중복 확인. {@code DUPLICATE_SUSPECTED}면 이 값으로 별개 등록할 때 다음 수집에서 매칭이 바뀔 수 있는 저장 거래 경고를 붙인다
     * (2026-10-26 결정 D1, 등록 응답과 같은 계산).
     */
    public ApartmentDuplicateCheckResponse checkDuplicate(ApartmentDuplicateCheckRequest request) {
        String name = request.name().trim();
        String address = normalizeAddress(request.address());
        String legalDongCode = request.legalDongCode().trim();
        ApartmentDuplicateCheckResponse result = duplicateChecker.check(name, address, legalDongCode);
        if (result.verdict() != DuplicateVerdict.DUPLICATE_SUSPECTED) {
            return result;
        }
        MatchingKeys keys = new MatchingKeys(
                name, address, apartmentRepository.findDongName(legalDongCode).orElse(null), legalDongCode,
                legalDongCode.substring(0, 5)
        );
        return result.withMatchingWarning(impactCalculator.estimate(NO_APARTMENT_ID, null, keys));
    }

    public ApartmentGeocodeResponse geocode(String address) {
        return geocodingService.geocode(normalizeAddress(address));
    }

    public List<KaptDuplicateItem> getKaptDuplicates() {
        return apartmentRepository.findPendingManualDuplicateGaps().stream()
                .map(gap -> new KaptDuplicateItem(
                        gap.id(),
                        gap.kaptCode(),
                        gap.kaptName(),
                        gap.address(),
                        ApartmentGapReason.candidateApartmentIds(gap.reasonDetail()),
                        gap.lastSeenAt()
                ))
                .toList();
    }

    // ---------------------------------------------------------------------
    // 변경
    // ---------------------------------------------------------------------

    /**
     * @param actorId 인증된 관리자의 관리자 계정(admin_account) id(BE-071). HTTP 경로에서는 항상 있다
     * @throws BusinessException 400 좌표·법정동, 409 {@code APARTMENT_KAPT_LOAD_FAILED}·{@code APARTMENT_DUPLICATE_SUSPECTED}
     *                           (오류 {@code data}는 중복 확인 결과), 503 주소 검색 장애
     */
    public AdminApartmentDetailResponse register(AdminApartmentCreateRequest request, Long actorId) {
        ManualApartmentValues values = normalize(request);
        String sourceNote = request.sourceNote().trim();
        geocodingService.verifyLegalDong(values.address(), values.legalDongCode());

        RegisterResult result = exclusive("register", () -> transactionTemplate.execute(status -> {
            apartmentRepository.lockDistrictForRegistration(values.districtCode());
            ApartmentDuplicateCheckResponse duplicates = duplicateChecker.check(
                    values.name(), values.address(), values.legalDongCode()
            );
            if (duplicates.verdict() == DuplicateVerdict.KAPT_LOAD_FAILED) {
                throw new BusinessException(ErrorCode.APARTMENT_KAPT_LOAD_FAILED, duplicates.toErrorData());
            }
            String note = sourceNote;
            if (duplicates.verdict() == DuplicateVerdict.DUPLICATE_SUSPECTED) {
                if (!confirmedAll(request, duplicates.candidateIds())) {
                    throw new BusinessException(ErrorCode.APARTMENT_DUPLICATE_SUSPECTED, duplicates.toErrorData());
                }
                note = withConfirmation(sourceNote, duplicates.candidateIds());
            }
            String complexCode = ApartmentSource.MANUAL_CODE_PREFIX + UUID.randomUUID();
            long id = apartmentRepository.insertManual(complexCode, values, note, actorId);
            return new RegisterResult(id, complexCode, duplicates.candidateIds());
        }));
        if (result == null) {
            throw new IllegalStateException("수동 등록 트랜잭션이 결과를 돌려주지 않았습니다.");
        }

        log.info("[admin-apartment] 수동 단지 등록 · apartmentId={} · complexCode={} · districtCode={} · createdBy={} · "
                        + "confirmedCandidates={}",
                result.id(), result.complexCode(), values.districtCode(), actorId, result.confirmedCandidates());
        AdminApartmentDetailResponse detail = getDetail(result.id());
        if (result.confirmedCandidates().isEmpty()) {
            return detail;
        }
        // confirmDistinct 등록: 같은 키 후보가 생겨 매칭이 바뀔 수 있는 저장 거래를 경고한다(막지 않는다).
        return detail.withMatchingWarning(impactCalculator.estimate(result.id(), null, keysOf(values)));
    }

    /**
     * 수동 단지의 수정 가능한 값 전체를 바꾼다. 주소나 법정동코드가 바뀌면 주소 검색으로 법정동 일치를 다시 확인한다.
     * 중복 확인은 다시 하지 않는다. 매칭 키(도로명 키·법정동+단지명 키)가 바뀌면 응답에 매칭 영향 경고를 붙인다(막지 않는다).
     */
    public AdminApartmentDetailResponse update(long apartmentId, AdminApartmentUpdateRequest request, Long actorId) {
        ManualApartmentValues values = normalize(request);
        AdminApartmentDetailResponse current = apartmentRepository.findDetail(apartmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
        if (current.source() != ApartmentSource.MANUAL) {
            throw new BusinessException(ErrorCode.APARTMENT_SOURCE_READ_ONLY);
        }
        if (!Objects.equals(current.address(), values.address())
                || !Objects.equals(current.legalDongCode(), values.legalDongCode())) {
            geocodingService.verifyLegalDong(values.address(), values.legalDongCode());
        }

        transactionTemplate.executeWithoutResult(status -> {
            ApartmentSource source = apartmentRepository.lockSource(apartmentId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
            if (source != ApartmentSource.MANUAL
                    || apartmentRepository.updateManual(apartmentId, values, request.sourceNote().trim(), actorId) == 0) {
                throw new BusinessException(ErrorCode.APARTMENT_SOURCE_READ_ONLY);
            }
        });

        log.info("[admin-apartment] 수동 단지 수정 · apartmentId={} · updatedBy={}", apartmentId, actorId);
        MatchingImpactWarning warning = impactCalculator.estimate(apartmentId, keysOf(current), keysOf(values));
        return getDetail(apartmentId).withMatchingWarning(warning);
    }

    /**
     * 수동 단지를 보류된 K-apt 단지로 전환한다. 같은 {@code apartment.id}의 {@code complex_code}를 kaptCode로,
     * {@code source}를 KAPT로 바꾸므로 찜·스터디·실거래 등 참조는 그대로다. 다음 동기화가 이 행을 K-apt 값으로 갱신한다.
     *
     * @throws BusinessException 404 단지·보류 결손 없음, 409 수동 단지 아님·같은 kaptCode 행 또는 병합 별칭 있음(결손 확인보다
     *                           먼저)·적재/다른 관리자 변경 실행 중
     */
    public AdminApartmentDetailResponse convert(long manualApartmentId, ApartmentConvertRequest request, Long actorId) {
        String kaptCode = request.kaptCode().trim();
        String note = trimToNull(request.note());

        exclusive("convert", () -> transactionTemplate.execute(status -> {
            ApartmentSource source = apartmentRepository.lockSource(manualApartmentId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
            if (source != ApartmentSource.MANUAL) {
                throw new BusinessException(ErrorCode.APARTMENT_SOURCE_READ_ONLY);
            }
            // 동기화가 이미 그 kaptCode 행을 만들었으면(보류 결손은 BATCH로 해결돼 없다) 404가 아니라 충돌로 알린다(2026-10-26 검토 223 M1).
            if (apartmentRepository.existsByComplexCode(kaptCode)) {
                throw new BusinessException(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT);
            }
            long gapId = apartmentRepository.lockPendingManualDuplicateGap(kaptCode)
                    .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_KAPT_DUPLICATE_NOT_FOUND));
            try {
                if (apartmentRepository.convertToKapt(manualApartmentId, kaptCode, actorId) == 0) {
                    throw new BusinessException(ErrorCode.APARTMENT_SOURCE_READ_ONLY);
                }
            } catch (DuplicateKeyException exception) {
                throw new BusinessException(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT);
            }
            decisionRepository.upsert(kaptCode, KaptLinkDecision.CONVERTED, manualApartmentId, actorId, note);
            gapRepository.resolveById(List.of(gapId), resolvedBy(actorId));
            return null;
        }));

        log.info("[admin-apartment] 수동 단지 K-apt 전환 · apartmentId={} · kaptCode={} · decidedBy={}",
                manualApartmentId, kaptCode, actorId);
        return getDetail(manualApartmentId);
    }

    /**
     * 보류된 kaptCode를 수동 단지와 별개 단지로 확정한다. 다음 동기화가 그 kaptCode를 새 행으로 저장한다.
     *
     * @throws BusinessException 404 보류 결손 없음, 409 그 kaptCode 행·별칭이 이미 있음(결손 확인보다 먼저)·적재/다른 관리자 변경
     *                           실행 중
     */
    public KaptLinkDecisionResponse confirmDistinct(String kaptCode, KaptDistinctRequest request, Long actorId) {
        String code = kaptCode.trim();
        String note = request == null ? null : trimToNull(request.note());

        exclusive("distinct", () -> transactionTemplate.execute(status -> {
            if (apartmentRepository.existsByComplexCode(code)) {
                throw new BusinessException(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT);
            }
            long gapId = apartmentRepository.lockPendingManualDuplicateGap(code)
                    .orElseThrow(() -> new BusinessException(ErrorCode.APARTMENT_KAPT_DUPLICATE_NOT_FOUND));
            decisionRepository.upsert(code, KaptLinkDecision.DISTINCT, null, actorId, note);
            gapRepository.resolveById(List.of(gapId), resolvedBy(actorId));
            return null;
        }));

        log.info("[admin-apartment] K-apt 단지 별개 확정 · kaptCode={} · decidedBy={}", code, actorId);
        return decisionRepository.findByKaptCode(code)
                .orElseThrow(() -> new IllegalStateException("기록한 연결 결정을 찾지 못했습니다: " + code));
    }

    // ---------------------------------------------------------------------
    // 내부
    // ---------------------------------------------------------------------

    /** 162 잠금 안에서 실행한다. 적재 Job·파이프라인·다른 관리자 변경이 실행 중이면 409다(다른 관리자 409와 같은 규칙). */
    private <T> T exclusive(String operation, Supplier<T> action) {
        try {
            return ingestJobRunner.runExclusive(action);
        } catch (IngestJobRunningException exception) {
            log.info("[admin-apartment] 적재 또는 다른 관리자 변경이 실행 중이라 거절 · operation={} · jobExecutionId={}",
                    operation, exception.getJobExecutionId());
            throw new BusinessException(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING);
        }
    }

    private static MatchingKeys keysOf(ManualApartmentValues values) {
        return new MatchingKeys(
                values.name(), values.address(), values.dongName(), values.legalDongCode(), values.districtCode()
        );
    }

    private static MatchingKeys keysOf(AdminApartmentDetailResponse detail) {
        return new MatchingKeys(
                detail.name(), detail.address(), detail.dongName(), detail.legalDongCode(), detail.districtCode()
        );
    }

    private static ManualApartmentValues normalize(ManualApartmentInput input) {
        validateCoordinate(input.latitude(), input.longitude());
        String legalDongCode = input.legalDongCode().trim();
        return new ManualApartmentValues(
                input.name().trim(),
                normalizeAddress(input.address()),
                legalDongCode.substring(0, 5),
                input.districtName().trim(),
                input.dongName().trim(),
                legalDongCode,
                input.latitude(),
                input.longitude(),
                input.householdCount(),
                input.completionYearMonth(),
                input.parkingSpaceCount()
        );
    }

    // 대한민국 육지·도서를 덮는 느슨한 경계. 정밀 검증은 주소 검색 법정동 일치로 한다.
    private static void validateCoordinate(Double latitude, Double longitude) {
        if (latitude == null || !(latitude >= MIN_LATITUDE && latitude <= MAX_LATITUDE)) {
            throw new BusinessException(ErrorCode.APARTMENT_COORDINATE_INVALID, Map.of(
                    "field", "latitude",
                    "reason", "위도는 " + MIN_LATITUDE + " 이상 " + MAX_LATITUDE + " 이하여야 합니다."
            ));
        }
        if (longitude == null || !(longitude >= MIN_LONGITUDE && longitude <= MAX_LONGITUDE)) {
            throw new BusinessException(ErrorCode.APARTMENT_COORDINATE_INVALID, Map.of(
                    "field", "longitude",
                    "reason", "경도는 " + MIN_LONGITUDE + " 이상 " + MAX_LONGITUDE + " 이하여야 합니다."
            ));
        }
    }

    private static boolean confirmedAll(AdminApartmentCreateRequest request, List<Long> candidateIds) {
        return Boolean.TRUE.equals(request.confirmDistinct())
                && request.confirmedCandidateIds() != null
                && request.confirmedCandidateIds().containsAll(candidateIds);
    }

    private static String withConfirmation(String sourceNote, List<Long> candidateIds) {
        String confirmation = CONFIRMATION_PREFIX + candidateIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
        if (sourceNote.length() + confirmation.length() > MAX_SOURCE_NOTE_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of(
                    "field", "sourceNote",
                    "reason", "중복 확인 기록(" + confirmation.length() + "자)을 덧붙이면 500자를 넘습니다. 등록 근거를 줄여 주세요."
            ));
        }
        return sourceNote + confirmation;
    }

    private static String normalizeAddress(String address) {
        return address.trim().replaceAll("\\s+", " ");
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // V38 ck_ingest_gap_resolved_by 형식 ADMIN:{관리자 계정 id}. id가 없는 내부 호출만 ADMIN:0이다.
    private static String resolvedBy(Long actorId) {
        return "ADMIN:" + (actorId == null ? 0 : actorId);
    }

    private record RegisterResult(long id, String complexCode, List<Long> confirmedCandidates) {
    }
}
