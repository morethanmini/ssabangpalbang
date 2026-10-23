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
                .contains("48", "49", "50", "51", "52");
    }
}
