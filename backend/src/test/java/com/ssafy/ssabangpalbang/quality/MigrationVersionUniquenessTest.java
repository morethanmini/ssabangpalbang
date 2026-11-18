package com.ssafy.ssabangpalbang.quality;

import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationVersionUniquenessTest {
    @Test
    void everyVersionResolvesToExactlyOneMigrationAfterBranchIntegration() throws Exception {
        var namesByVersion = new HashMap<MigrationVersion, List<String>>();
        var pattern = Pattern.compile("^V([0-9][0-9._]*)__.*\\.sql$");
        try (var paths = Files.list(Path.of("src/main/resources/db/migration"))) {
            paths.forEach(path -> {
                var name = path.getFileName().toString();
                var match = pattern.matcher(name);
                if (match.matches()) {
                    namesByVersion.computeIfAbsent(MigrationVersion.fromVersion(match.group(1)),
                            ignored -> new ArrayList<>()).add(name);
                }
            });
        }
        var duplicates = namesByVersion.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1).toList();
        assertThat(duplicates).as("each Flyway version must have exactly one SQL file").isEmpty();
    }
}
