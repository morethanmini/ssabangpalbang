package com.ssafy.ssabangpalbang.aiexecution;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Runs db/ops/ai_execution_consistency_check.sql as written and returns its violation rows. */
final class AiExecutionConsistencyChecker {

    private static final Pattern MARKER = Pattern.compile("^-- \\[(I\\d+)]");

    private AiExecutionConsistencyChecker() {
    }

    static List<Violation> run(JdbcTemplate jdbc) {
        List<Violation> violations = new ArrayList<>();
        for (String query : queries()) {
            violations.addAll(jdbc.query(query, (rs, row) -> new Violation(
                    rs.getString("invariant"), rs.getString("subject"),
                    rs.getString("detail"))));
        }
        return violations;
    }

    static List<String> invariants() {
        List<String> invariants = new ArrayList<>();
        for (String line : lines()) {
            Matcher matcher = MARKER.matcher(line);
            if (matcher.find()) invariants.add(matcher.group(1));
        }
        return invariants;
    }

    private static List<String> queries() {
        List<String> queries = new ArrayList<>();
        StringBuilder current = null;
        for (String line : lines()) {
            if (MARKER.matcher(line).find()) {
                current = new StringBuilder();
                continue;
            }
            if (current == null || line.startsWith("--")) continue;
            current.append(line).append('\n');
            if (line.stripTrailing().endsWith(";")) {
                String sql = current.toString().strip();
                queries.add(sql.substring(0, sql.length() - 1));
                current = null;
            }
        }
        return queries;
    }

    private static List<String> lines() {
        try {
            return new ClassPathResource("db/ops/ai_execution_consistency_check.sql")
                    .getContentAsString(StandardCharsets.UTF_8).lines().toList();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    record Violation(String invariant, String subject, String detail) { }
}
