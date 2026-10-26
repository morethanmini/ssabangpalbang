package com.ssafy.ssabangpalbang.business;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessMigrationVersionTest {
    @Test
    void businessMigrationsPreserveAppliedV51AndDistinctSttV52() {
        // Resolve the real classpath migrations without executing PostgreSQL SQL against H2.
        var pending = Flyway.configure()
                .dataSource("jdbc:h2:mem:be039_migration_versions;DB_CLOSE_DELAY=-1", "sa", "")
                .locations("classpath:db/migration").load().info().pending();
        assertThat(Arrays.stream(pending).map(migration -> migration.getVersion().getVersion()))
                .contains("48", "49", "50", "51", "52")
                .doesNotContain("53");
        // These versions/checksums are already applied in production (read-only audit, 2026-10-26).
        // Renaming/editing either script, or replaying lifecycle as V53, breaks that history.
        assertThat(Arrays.stream(pending)
                .filter(migration -> migration.getScript().endsWith("__business_lifecycle_and_soft_delete.sql")))
                .singleElement()
                .satisfies(migration -> {
                    assertThat(migration.getVersion().getVersion()).isEqualTo("51");
                    assertThat(migration.getScript()).isEqualTo("V51__business_lifecycle_and_soft_delete.sql");
                    assertThat(migration.getChecksum()).isEqualTo(415702483);
                });
        assertThat(Arrays.stream(pending)
                .filter(migration -> migration.getScript().endsWith("__add_field_record_transcript_segment.sql")))
                .singleElement()
                .satisfies(migration -> {
                    assertThat(migration.getVersion().getVersion()).isEqualTo("52");
                    assertThat(migration.getChecksum()).isEqualTo(1869457710);
                });
    }
}
