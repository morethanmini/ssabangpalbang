package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={"spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
class BrokerAdminHttpPostgresTest extends BrokerAdminHttpContract {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
}
