package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.catalog.KaptCatalogExclusions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestDataType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestTaskType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.PendingGap;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Chunk 1개를 한 트랜잭션(Step의 Chunk 트랜잭션)에서 기록한다.
 *
 * <ol>
 *   <li>{@code apartment} 다중 VALUES UPSERT. 키는 {@code complex_code}, {@code id}는 바꾸지 않는다.
 *       {@code name} 외의 값은 새 값이 null이면 기존 값을 유지하고, 실제로 바뀐 행만 UPDATE한다.
 *       {@code RETURNING (xmax = 0)}으로 INSERT/UPDATE를 구분하고, 반환되지 않은 행은 변경없음이다.
 *       {@code source = 'MANUAL'} 행(관리자 수동 등록, S15P31F104-223)은 UPDATE하지 않는다. 수동 단지 키는
 *       {@code MANUAL-…}이라 K-apt 목록과 겹치지 않지만 명시적으로 보장한다.</li>
 *   <li>병합 별칭(V70, S15P31F104-238): 별칭에 있는 단지코드는 그 별칭 행을 같은 null 유지·변경 시에만 UPDATE 규칙으로 갱신한다.
 *       흡수 단지코드(ABSORBED)는 {@code apartment}에 INSERT하지 않는다. 대표 단지코드(PRIMARY)는 아파트 UPSERT도 하되 세대수·주차는
 *       넘기지 않고(기존 합계 유지), Chunk 끝에 그 Chunk에서 건드린 병합 아파트의 세대수·주차를 별칭 합계로 다시 맞춘다.</li>
 *   <li>저장에 성공한 단지(별칭 갱신 포함)의 PENDING 결손을 {@code RESOLVED}({@code resolved_by='BATCH'})로 닫는다.</li>
 *   <li>결손 단지를 PENDING으로 기록(또는 {@code last_seen_at} 갱신)한다.</li>
 *   <li>원장 카운터를 누적한다.</li>
 * </ol>
 */
public class ApartmentSyncWriter implements ItemWriter<ApartmentSyncItem> {

    private static final String UPSERT_PREFIX = """
            INSERT INTO apartment AS a (
                complex_code, name, address, district_code, district_name, dong_name,
                legal_dong_code, longitude, latitude, household_count,
                completion_year_month, parking_space_count, created_at, updated_at
            ) VALUES
            """;
    private static final String UPSERT_ROW = "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())";
    private static final String UPSERT_SUFFIX = """

            ON CONFLICT (complex_code) DO UPDATE SET
                name = EXCLUDED.name,
                address = COALESCE(EXCLUDED.address, a.address),
                district_code = COALESCE(EXCLUDED.district_code, a.district_code),
                district_name = COALESCE(EXCLUDED.district_name, a.district_name),
                dong_name = COALESCE(EXCLUDED.dong_name, a.dong_name),
                legal_dong_code = COALESCE(EXCLUDED.legal_dong_code, a.legal_dong_code),
                longitude = COALESCE(EXCLUDED.longitude, a.longitude),
                latitude = COALESCE(EXCLUDED.latitude, a.latitude),
                household_count = COALESCE(EXCLUDED.household_count, a.household_count),
                completion_year_month = COALESCE(EXCLUDED.completion_year_month, a.completion_year_month),
                parking_space_count = COALESCE(EXCLUDED.parking_space_count, a.parking_space_count),
                updated_at = now()
            WHERE a.source = 'KAPT'
              AND (
                a.name, a.address, a.district_code, a.district_name, a.dong_name,
                a.legal_dong_code, a.longitude, a.latitude, a.household_count,
                a.completion_year_month, a.parking_space_count
            ) IS DISTINCT FROM (
                EXCLUDED.name,
                COALESCE(EXCLUDED.address, a.address),
                COALESCE(EXCLUDED.district_code, a.district_code),
                COALESCE(EXCLUDED.district_name, a.district_name),
                COALESCE(EXCLUDED.dong_name, a.dong_name),
                COALESCE(EXCLUDED.legal_dong_code, a.legal_dong_code),
                COALESCE(EXCLUDED.longitude, a.longitude),
                COALESCE(EXCLUDED.latitude, a.latitude),
                COALESCE(EXCLUDED.household_count, a.household_count),
                COALESCE(EXCLUDED.completion_year_month, a.completion_year_month),
                COALESCE(EXCLUDED.parking_space_count, a.parking_space_count)
            )
            RETURNING a.complex_code, (a.xmax = 0) AS inserted
            """;

    private static final String ALIAS_LINK_SQL = """
            SELECT kapt_code, apartment_id, role
            FROM apartment_kapt_alias
            WHERE kapt_code = ANY (?)
            """;
    private static final String ALIAS_UPDATE_PREFIX = """
            UPDATE apartment_kapt_alias AS k
            SET name = v.name,
                address = COALESCE(v.address, k.address),
                legal_dong_code = COALESCE(v.legal_dong_code, k.legal_dong_code),
                dong_name = COALESCE(v.dong_name, k.dong_name),
                household_count = COALESCE(v.household_count, k.household_count),
                parking_space_count = COALESCE(v.parking_space_count, k.parking_space_count),
                updated_at = now()
            FROM (VALUES
            """;
    private static final String ALIAS_UPDATE_ROW = "(CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS VARCHAR), "
            + "CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS INTEGER), CAST(? AS INTEGER))";
    private static final String ALIAS_UPDATE_SUFFIX = """

            ) AS v (kapt_code, name, address, legal_dong_code, dong_name, household_count, parking_space_count)
            WHERE k.kapt_code = v.kapt_code
              AND (
                k.name, k.address, k.legal_dong_code, k.dong_name, k.household_count, k.parking_space_count
            ) IS DISTINCT FROM (
                v.name,
                COALESCE(v.address, k.address),
                COALESCE(v.legal_dong_code, k.legal_dong_code),
                COALESCE(v.dong_name, k.dong_name),
                COALESCE(v.household_count, k.household_count),
                COALESCE(v.parking_space_count, k.parking_space_count)
            )
            RETURNING k.kapt_code
            """;
    private static final String ALIAS_TOTALS_SQL = """
            UPDATE apartment a
            SET household_count = s.household_count,
                parking_space_count = s.parking_space_count,
                updated_at = now()
            FROM (
                SELECT apartment_id,
                       SUM(household_count)::int AS household_count,
                       SUM(parking_space_count)::int AS parking_space_count
                FROM apartment_kapt_alias
                WHERE apartment_id = ANY (?)
                GROUP BY apartment_id
            ) s
            WHERE a.id = s.apartment_id
              AND a.source = 'KAPT'
              AND (a.household_count, a.parking_space_count)
                  IS DISTINCT FROM (s.household_count, s.parking_space_count)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final IngestGapRepository gapRepository;
    private final IngestTaskLedgerRepository ledgerRepository;
    private final ObjectMapper objectMapper;

    public ApartmentSyncWriter(
            JdbcTemplate jdbcTemplate,
            IngestGapRepository gapRepository,
            IngestTaskLedgerRepository ledgerRepository,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
        this.gapRepository = Objects.requireNonNull(gapRepository);
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository);
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    @Override
    public void write(Chunk<? extends ApartmentSyncItem> chunk) {
        write(currentTaskId(), chunk.getItems());
    }

    /** Chunk 트랜잭션 안에서 호출해야 한다. 원장 카운터에 더한 값을 돌려준다. */
    public WriteResult write(long taskId, List<? extends ApartmentSyncItem> items) {
        List<ApartmentSyncItem.Upsert> upserts = new ArrayList<>();
        List<ApartmentSyncItem.AliasUpdate> aliasUpdates = new ArrayList<>();
        List<ApartmentSyncItem.Gap> gaps = new ArrayList<>();
        for (ApartmentSyncItem item : items) {
            if (item instanceof ApartmentSyncItem.Upsert upsert) {
                if (!KaptCatalogExclusions.contains(upsert.complexCode())) upserts.add(upsert);
            } else if (item instanceof ApartmentSyncItem.AliasUpdate aliasUpdate) {
                if (!KaptCatalogExclusions.contains(aliasUpdate.kaptCode())) aliasUpdates.add(aliasUpdate);
            } else if (item instanceof ApartmentSyncItem.Gap gap) {
                if (!KaptCatalogExclusions.contains(gap.gapKey())) gaps.add(gap);
            }
        }

        // 병합 별칭(S15P31F104-238): 이 Chunk의 단지코드 중 별칭에 있는 것
        List<String> savedCodes = new ArrayList<>();
        upserts.forEach(upsert -> savedCodes.add(upsert.complexCode()));
        aliasUpdates.forEach(aliasUpdate -> savedCodes.add(aliasUpdate.kaptCode()));
        Map<String, AliasLink> aliasLinks = findAliasLinks(savedCodes);

        List<ApartmentSyncItem.Upsert> apartmentUpserts = new ArrayList<>();
        List<ApartmentSyncItem.AliasUpdate> aliasValues = new ArrayList<>(aliasUpdates);
        for (ApartmentSyncItem.Upsert upsert : upserts) {
            AliasLink link = aliasLinks.get(upsert.complexCode());
            if (link == null) {
                apartmentUpserts.add(upsert);
                continue;
            }
            aliasValues.add(toAliasUpdate(upsert));
            if (link.primary()) {
                // 대표 세대수·주차는 별칭 합계라 단지코드 하나의 값으로 덮지 않는다(아래 합계 재계산).
                apartmentUpserts.add(withoutTotals(upsert));
            }
            // ABSORBED 단지코드는 Processor가 별칭 갱신으로 보낸다. 여기 오더라도 아파트 행을 만들지 않는다.
        }

        Set<String> insertedCodes = new HashSet<>();
        Set<String> updatedCodes = new HashSet<>();
        if (!apartmentUpserts.isEmpty()) {
            jdbcTemplate.query(
                    connection -> upsertStatement(connection, apartmentUpserts),
                    (RowCallbackHandler) resultSet -> {
                        if (resultSet.getBoolean("inserted")) {
                            insertedCodes.add(resultSet.getString("complex_code"));
                        } else {
                            updatedCodes.add(resultSet.getString("complex_code"));
                        }
                    }
            );
        }
        if (!aliasValues.isEmpty()) {
            jdbcTemplate.query(
                    connection -> aliasUpdateStatement(connection, aliasValues),
                    (RowCallbackHandler) resultSet -> updatedCodes.add(resultSet.getString("kapt_code"))
            );
        }
        if (!aliasLinks.isEmpty()) {
            applyAliasTotals(aliasLinks.values().stream().map(AliasLink::apartmentId).distinct().toList());
        }
        updatedCodes.removeAll(insertedCodes);

        if (!savedCodes.isEmpty()) {
            gapRepository.resolveByBatch(IngestDataType.APARTMENT, savedCodes);
        }
        if (!gaps.isEmpty()) {
            gapRepository.upsertPending(gaps.stream().map(gap -> toPendingGap(taskId, gap)).toList());
        }

        WriteResult result = new WriteResult(items.size(), insertedCodes.size(), updatedCodes.size(), gaps.size());
        ledgerRepository.addApartmentCounts(
                taskId, result.fetched(), result.inserted(), result.updated(), result.gap()
        );
        return result;
    }

    private PreparedStatement upsertStatement(
            Connection connection,
            List<ApartmentSyncItem.Upsert> upserts
    ) throws SQLException {
        StringBuilder sql = new StringBuilder(UPSERT_PREFIX);
        for (int index = 0; index < upserts.size(); index++) {
            sql.append(index == 0 ? "    " : ",\n    ").append(UPSERT_ROW);
        }
        sql.append(UPSERT_SUFFIX);
        PreparedStatement statement = connection.prepareStatement(sql.toString());
        int parameter = 1;
        for (ApartmentSyncItem.Upsert upsert : upserts) {
            statement.setString(parameter++, upsert.complexCode());
            statement.setString(parameter++, upsert.name());
            setString(statement, parameter++, upsert.address());
            setString(statement, parameter++, upsert.districtCode());
            setString(statement, parameter++, upsert.districtName());
            setString(statement, parameter++, upsert.dongName());
            setString(statement, parameter++, upsert.legalDongCode());
            setDouble(statement, parameter++, upsert.longitude());
            setDouble(statement, parameter++, upsert.latitude());
            setInteger(statement, parameter++, upsert.householdCount());
            setString(statement, parameter++, upsert.completionYearMonth());
            setInteger(statement, parameter++, upsert.parkingSpaceCount());
        }
        return statement;
    }

    /** 단지코드 → 별칭이 묶인 아파트 id·역할. 별칭이 아닌 코드는 없다. */
    private Map<String, AliasLink> findAliasLinks(List<String> codes) {
        Map<String, AliasLink> links = new HashMap<>();
        if (codes.isEmpty()) {
            return links;
        }
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement(ALIAS_LINK_SQL);
                    statement.setArray(1, connection.createArrayOf("varchar", codes.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> links.put(
                        resultSet.getString("kapt_code"),
                        new AliasLink(resultSet.getLong("apartment_id"), "PRIMARY".equals(resultSet.getString("role")))
                )
        );
        return links;
    }

    /** 병합 아파트의 세대수·주차를 별칭 합계로 맞춘다. {@code ApartmentKaptAliasRepository#applyAliasTotals}와 같은 식이다. */
    private void applyAliasTotals(List<Long> apartmentIds) {
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(ALIAS_TOTALS_SQL);
            statement.setArray(1, connection.createArrayOf("bigint", apartmentIds.toArray()));
            return statement;
        });
    }

    private static ApartmentSyncItem.AliasUpdate toAliasUpdate(ApartmentSyncItem.Upsert upsert) {
        return new ApartmentSyncItem.AliasUpdate(
                upsert.complexCode(),
                upsert.name(),
                upsert.address(),
                upsert.legalDongCode(),
                upsert.dongName(),
                upsert.householdCount(),
                upsert.parkingSpaceCount()
        );
    }

    private static ApartmentSyncItem.Upsert withoutTotals(ApartmentSyncItem.Upsert upsert) {
        return new ApartmentSyncItem.Upsert(
                upsert.complexCode(), upsert.name(), upsert.address(), upsert.districtCode(), upsert.districtName(),
                upsert.dongName(), upsert.legalDongCode(), upsert.longitude(), upsert.latitude(),
                null, upsert.completionYearMonth(), null
        );
    }

    private PreparedStatement aliasUpdateStatement(
            Connection connection,
            List<ApartmentSyncItem.AliasUpdate> aliasUpdates
    ) throws SQLException {
        StringBuilder sql = new StringBuilder(ALIAS_UPDATE_PREFIX);
        for (int index = 0; index < aliasUpdates.size(); index++) {
            sql.append(index == 0 ? "    " : ",\n    ").append(ALIAS_UPDATE_ROW);
        }
        sql.append(ALIAS_UPDATE_SUFFIX);
        PreparedStatement statement = connection.prepareStatement(sql.toString());
        int parameter = 1;
        for (ApartmentSyncItem.AliasUpdate aliasUpdate : aliasUpdates) {
            statement.setString(parameter++, aliasUpdate.kaptCode());
            statement.setString(parameter++, aliasUpdate.name());
            setString(statement, parameter++, aliasUpdate.address());
            setString(statement, parameter++, aliasUpdate.legalDongCode());
            setString(statement, parameter++, aliasUpdate.dongName());
            setInteger(statement, parameter++, aliasUpdate.householdCount());
            setInteger(statement, parameter++, aliasUpdate.parkingSpaceCount());
        }
        return statement;
    }

    private PendingGap toPendingGap(long taskId, ApartmentSyncItem.Gap gap) {
        return new PendingGap(
                IngestDataType.APARTMENT,
                IngestTaskType.APARTMENT_INGEST,
                taskId,
                gap.gapKey(),
                toJson(gap.payload()),
                gap.reason().name(),
                gap.detail(),
                null
        );
    }

    private String toJson(Map<String, String> payload) {
        try {
            return objectMapper.writeValueAsString(new TreeMap<>(payload));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("결손 payload를 JSON으로 바꾸지 못했습니다.", exception);
        }
    }

    private static long currentTaskId() {
        StepContext context = StepSynchronizationManager.getContext();
        if (context == null) {
            throw new IllegalStateException("Step 실행 컨텍스트 밖에서 호출했습니다.");
        }
        StepExecution stepExecution = context.getStepExecution();
        return stepExecution.getExecutionContext().getLong(ApartmentPartitionLedgerListener.TASK_ID_KEY);
    }

    private static void setString(PreparedStatement statement, int index, String value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.VARCHAR);
        } else {
            statement.setString(index, value);
        }
    }

    private static void setDouble(PreparedStatement statement, int index, Double value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.DOUBLE);
        } else {
            statement.setDouble(index, value);
        }
    }

    private static void setInteger(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    /**
     * {@code fetched = inserted + updated + 변경없음 + gap}. 병합 대표 단지코드는 아파트 값이나 별칭 값 중 하나라도 바뀌면 1건
     * {@code updated}, 흡수 단지코드는 별칭 값이 바뀌면 {@code updated}다(합계 재계산은 세지 않는다).
     */
    public record WriteResult(int fetched, int inserted, int updated, int gap) {
    }

    /** @param primary 대표 아파트 자신의 단지코드(PRIMARY)면 true, 흡수 단지코드(ABSORBED)면 false */
    private record AliasLink(long apartmentId, boolean primary) {
    }
}
