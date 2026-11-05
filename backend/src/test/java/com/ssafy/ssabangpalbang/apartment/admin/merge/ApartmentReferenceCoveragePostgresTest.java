package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-238 참조 이전 대상 고정: 실제 PostgreSQL(Flyway 전체)의 {@code REFERENCES apartment} FK 전수가
 * {@link ApartmentReferenceMover#referenceColumns()}와 같아야 한다. 새 마이그레이션이 {@code apartment}를 참조하는 테이블을
 * 추가하면 이 테스트가 실패한다. 그때 이전기에 그 테이블의 규칙(그대로 이전·충돌 정리)을 정하고 목록을 갱신한다.
 */
@Tag("postgres")
@Testcontainers
class ApartmentReferenceCoveragePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Test
    void 스키마의_REFERENCES_apartment_전수가_참조_이전기_대상과_같다() {
        List<String> schemaReferences = jdbcTemplate.queryForList("""
                SELECT format(
                    '%s(%s)',
                    source.relname,
                    string_agg(source_column.attname, ',' ORDER BY source_key.ordinality)
                )
                FROM pg_constraint constraint_def
                JOIN pg_class source ON source.oid = constraint_def.conrelid
                JOIN pg_namespace namespace ON namespace.oid = source.relnamespace
                CROSS JOIN LATERAL unnest(constraint_def.conkey) WITH ORDINALITY AS source_key(attnum, ordinality)
                JOIN pg_attribute source_column
                    ON source_column.attrelid = source.oid
                    AND source_column.attnum = source_key.attnum
                WHERE namespace.nspname = 'public'
                  AND constraint_def.contype = 'f'
                  AND constraint_def.confrelid = 'public.apartment'::regclass
                GROUP BY constraint_def.oid, source.relname
                """, String.class);

        assertThat(schemaReferences)
                .as("REFERENCES apartment 전수. 다르면 ApartmentReferenceMover에 규칙을 추가하고 스펙 Ask First를 확인한다")
                .containsExactlyInAnyOrderElementsOf(ApartmentReferenceMover.referenceColumns());
    }

    @Test
    void apartment_id라는_이름의_FK_없는_컬럼은_이력_검수와_이전기가_옮기는_컬럼뿐이다() {
        // FK 없이 아파트 id를 담는 컬럼이 생기면(이력·로그 성격이 아니면) 이전 대상인지 확인해야 한다.
        // 이전 대상이면 ApartmentReferenceMover.UNREFERENCED_TABLES에 넣는다(예: V68 apartment_review_pending).
        // S15P31F104-226: 재연결 항목(변경 전·후 아파트)은 이력이라 이전하지 않는다. 검수(transaction_link_review)는 연결
        // (aptSeq, 동, 아파트) 값 키라 병합 후 흡수 아파트의 검수는 현재 연결과 맞지 않아 보이지 않고 대표 연결을 다시 검수한다.
        List<String> unreferencedColumns = jdbcTemplate.queryForList("""
                SELECT c.table_name || '.' || c.column_name
                FROM information_schema.columns c
                WHERE c.table_schema = 'public'
                  AND c.column_name LIKE '%apartment_id%'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM pg_constraint constraint_def
                      JOIN pg_attribute attribute
                          ON attribute.attrelid = constraint_def.conrelid
                          AND attribute.attnum = ANY (constraint_def.conkey)
                      WHERE constraint_def.contype = 'f'
                        AND constraint_def.conrelid = ('public.' || c.table_name)::regclass
                        AND constraint_def.confrelid = 'public.apartment'::regclass
                        AND attribute.attname = c.column_name
                  )
                """, String.class);

        List<String> expected = new java.util.ArrayList<>(List.of(
                "apartment_merge_history.representative_apartment_id",
                "apartment_merge_history.absorbed_apartment_ids",
                "transaction_relink_item.before_apartment_id",
                "transaction_relink_item.after_apartment_id",
                "transaction_link_review.apartment_id",
                // V73 수동 단지 이관 이력(2026-10-26 D1): 지운 수동 단지·나중에 병합될 수 있는 대상 아파트를 남기므로 FK 없음
                "apartment_transfer_history.manual_apartment_id",
                "apartment_transfer_history.target_apartment_id",
                // V102 임장 인증 열람·보정 기록(215): 당시 아파트를 남기는 기록이라 옮기지 않는다
                "apartment_visit_certification_access_log.target_apartment_id"
        ));
        expected.addAll(ApartmentReferenceMover.unreferencedColumns());
        assertThat(unreferencedColumns).containsExactlyInAnyOrderElementsOf(expected);
    }
}
