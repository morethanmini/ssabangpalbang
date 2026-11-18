package com.ssafy.ssabangpalbang.admin.integration;
import org.springframework.boot.test.context.SpringBootTest;
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:listing_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
class ListingAdminHttpTest extends ListingAdminHttpContract {}
