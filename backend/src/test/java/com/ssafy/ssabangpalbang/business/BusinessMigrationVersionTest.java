package com.ssafy.ssabangpalbang.business;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessMigrationVersionTest {
    @Test
    void businessMigrationsResolveAfterDevelopWithoutDuplicateVersions() {
        // Resolve the real classpath migrations without executing PostgreSQL SQL against H2.
        var pending = Flyway.configure()
                .dataSource("jdbc:h2:mem:be039_migration_versions;DB_CLOSE_DELAY=-1", "sa", "")
                .locations("classpath:db/migration").load().info().pending();
        assertThat(Arrays.stream(pending).map(migration -> migration.getVersion().getVersion()))
                .contains("48", "49", "50", "53");
        // MR !35 reserves V52 for STT; business lifecycle must not claim that version.
        assertThat(Arrays.stream(pending)
                .filter(migration -> migration.getScript().endsWith("__business_lifecycle_and_soft_delete.sql")))
                .singleElement()
                .satisfies(migration -> assertThat(migration.getVersion().getVersion()).isEqualTo("53"));
    }
}
