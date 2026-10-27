package com.ssafy.ssabangpalbang.batch.integration;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 점검 SQL({@value #SQL_RESOURCE})을 그대로 읽어 실행하고 위반 행을 모은다(S15P31F104-164).
 * 운영(psql -f)과 테스트가 같은 파일을 쓰도록 쿼리를 이 클래스에 복제하지 않는다.
 *
 * <p>파일 형식: 각 쿼리 앞 주석 줄의 {@code [In]} 표시가 불변식 번호이고, 쿼리는 줄 끝 세미콜론으로 끝난다.
 * 결과 열은 {@code invariant, subject, detail}이다.
 */
final class IngestConsistencyChecker {

    static final String SQL_RESOURCE = "db/ops/batch_ingest_consistency_check.sql";
    /**
     * 파일 순서. I10·I11은 207 제외 규칙 불변식, I12는 226 부분일치 저장 거래 0건, INFO1은 정보 쿼리(위반으로 세지 않는다).
     * 불변식 9는 SQL이 없다(14절 절차).
     */
    static final List<String> INVARIANTS = List.of(
            "I1", "I2", "I3", "I4", "I5", "I6", "I7", "I8", "I10", "I11", "I12", "INFO1"
    );
    static final String INFO_PREFIX = "INFO";

    private static final Pattern MARKER = Pattern.compile("^--\\s*\\[(INFO\\d+|I\\d+)]");

    private final JdbcTemplate jdbcTemplate;
    private final List<LabeledQuery> queries;

    IngestConsistencyChecker(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
        this.queries = loadQueries();
    }

    /** 점검 SQL 파일을 읽어 불변식별 쿼리로 나눈다(DB 없이 형식만 확인할 때도 쓴다). */
    static List<LabeledQuery> loadQueries() {
        return parse(readResource());
    }

    /** 모든 점검 쿼리(INFO 제외)를 실행해 위반 행을 돌려준다. 비어 있으면 정상이다. */
    List<Violation> check() {
        List<Violation> violations = new ArrayList<>();
        for (LabeledQuery query : queries) {
            if (query.invariant().startsWith(INFO_PREFIX)) {
                continue;
            }
            violations.addAll(jdbcTemplate.query(query.sql(), (resultSet, rowNumber) -> new Violation(
                    resultSet.getString("invariant"),
                    resultSet.getString("subject"),
                    resultSet.getString("detail")
            )));
        }
        return violations;
    }

    /** 위반이 있으면 시나리오 이름과 위반 행 전체를 담아 실패한다. */
    void assertNoViolations(String scenario) {
        List<Violation> violations = check();
        assertThat(violations)
                .as("[%s] 정합성 점검 위반: %s", scenario, violations)
                .isEmpty();
    }

    /** 지정한 불변식의 위반 행만 돌려준다. */
    List<Violation> violationsOf(String invariant) {
        return check().stream().filter(violation -> violation.invariant().equals(invariant)).toList();
    }

    /** 파일에 있는 쿼리의 불변식 번호(파일 순서). */
    List<String> invariantLabels() {
        return queries.stream().map(LabeledQuery::invariant).toList();
    }

    /** 정보 쿼리({@code INFO*}) 결과. 위반이 아니다. */
    List<Violation> info(String label) {
        return queries.stream()
                .filter(query -> query.invariant().equals(label))
                .flatMap(query -> jdbcTemplate.query(query.sql(), (resultSet, rowNumber) -> new Violation(
                        resultSet.getString("invariant"),
                        resultSet.getString("subject"),
                        resultSet.getString("detail")
                )).stream())
                .toList();
    }

    /** 불변식 9 준비: 현재 {@code apartment.id} 집합. 점검 SQL에는 없다(실행 전 스냅샷이 필요하다). */
    Set<Long> apartmentIds() {
        return new HashSet<>(jdbcTemplate.queryForList("SELECT id FROM apartment", Long.class));
    }

    /** 불변식 9: 이전 스냅샷의 {@code apartment.id}가 모두 남아 있어야 한다(늘어나는 것은 괜찮다). */
    void assertApartmentIdsNotReduced(String scenario, Set<Long> before) {
        Set<Long> missing = new HashSet<>(before);
        missing.removeAll(apartmentIds());
        assertThat(missing).as("[%s] 불변식 9 위반: 사라진 apartment.id", scenario).isEmpty();
    }

    static List<LabeledQuery> parse(String script) {
        List<LabeledQuery> result = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        String label = null;
        for (String line : script.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.startsWith("--")) {
                Matcher matcher = MARKER.matcher(trimmed);
                if (matcher.find()) {
                    label = matcher.group(1);
                }
                continue;
            }
            if (trimmed.isEmpty() && buffer.isEmpty()) {
                continue;
            }
            buffer.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                if (label == null) {
                    throw new IllegalStateException("[In] 표시 없이 시작한 점검 쿼리가 있습니다: " + buffer);
                }
                String sql = buffer.toString().strip();
                result.add(new LabeledQuery(label, sql.substring(0, sql.length() - 1)));
                buffer.setLength(0);
                label = null;
            }
        }
        if (!buffer.toString().isBlank()) {
            throw new IllegalStateException("세미콜론으로 끝나지 않은 점검 쿼리가 있습니다: " + buffer);
        }
        return result;
    }

    private static String readResource() {
        try (InputStream input = new ClassPathResource(SQL_RESOURCE).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("점검 SQL을 읽지 못했습니다: " + SQL_RESOURCE, exception);
        }
    }

    record LabeledQuery(String invariant, String sql) {
    }

    record Violation(String invariant, String subject, String detail) {

        @Override
        public String toString() {
            return invariant + " " + subject + " (" + detail + ")";
        }
    }
}
