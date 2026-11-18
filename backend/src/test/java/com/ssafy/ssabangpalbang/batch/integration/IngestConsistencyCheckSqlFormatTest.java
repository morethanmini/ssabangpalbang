package com.ssafy.ssabangpalbang.batch.integration;

import com.ssafy.ssabangpalbang.batch.integration.IngestConsistencyChecker.LabeledQuery;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-164 정합성 점검 SQL 파일 형식 검사(Docker 불필요). 운영에서 {@code psql -f}로 돌리는 파일이 불변식 1~8과
 * 207의 10·11(제외 규칙), 226의 12(부분일치 저장 거래 0건), 정보 쿼리 INFO1을 한 쿼리씩 갖고, 읽기 전용(SELECT·WITH)이며, {@link IngestConsistencyChecker}가 그대로 나눌 수 있는지 본다.
 */
class IngestConsistencyCheckSqlFormatTest {

    @Test
    void 점검_SQL은_불변식_1부터_8까지와_10_11_12_정보_1이_한_쿼리씩_순서대로_있다() {
        List<LabeledQuery> queries = IngestConsistencyChecker.loadQueries();

        assertThat(queries).extracting(LabeledQuery::invariant)
                .containsExactlyElementsOf(IngestConsistencyChecker.INVARIANTS);
        assertThat(queries).allSatisfy(query -> assertThat(query.sql())
                .contains("'" + query.invariant() + "' AS invariant")
                .contains("AS subject")
                .contains("AS detail")
                .doesNotEndWith(";"));
    }

    @Test
    void 점검_SQL은_SELECT만_한다() {
        List<LabeledQuery> queries = IngestConsistencyChecker.loadQueries();

        assertThat(queries).allSatisfy(query -> {
            String upper = query.sql().toUpperCase(Locale.ROOT);
            assertThat(upper.startsWith("SELECT") || upper.startsWith("WITH")).as(query.invariant()).isTrue();
            assertThat(upper).as(query.invariant())
                    .doesNotContain("INSERT ")
                    .doesNotContain("UPDATE ")
                    .doesNotContain("DELETE ")
                    .doesNotContain("TRUNCATE")
                    .doesNotContain("ALTER ")
                    .doesNotContain("DROP ")
                    .doesNotContain("CREATE ");
        });
    }

    @Test
    void 표시_없는_쿼리나_세미콜론으로_끝나지_않는_쿼리는_거부한다() {
        assertThatThrownBy(() -> IngestConsistencyChecker.parse("SELECT 1;\n"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> IngestConsistencyChecker.parse("-- [I1] 설명\nSELECT 1\n"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(IngestConsistencyChecker.parse("-- 머리말\n\n-- [I1] 설명\n-- 보충 설명\nSELECT 1\nFROM t;\n"))
                .containsExactly(new LabeledQuery("I1", "SELECT 1\nFROM t"));
        assertThat(IngestConsistencyChecker.parse("-- [INFO1] 정보\nSELECT 1;\n"))
                .containsExactly(new LabeledQuery("INFO1", "SELECT 1"));
    }
}
