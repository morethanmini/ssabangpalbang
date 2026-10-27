package com.ssafy.ssabangpalbang.bmphoto;

import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.sql.Connection;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers
class BmPhotoPersistencePostgresTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:16-alpine");
    static JdbcTemplate jdbc;
    @BeforeAll static void schema() throws Exception {
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());jdbc=new JdbcTemplate(ds);
        for(String name:new String[]{"admin_account","presale_campaign","partner_profile","property_listing"})
            jdbc.execute("CREATE TABLE "+name+" (id BIGINT PRIMARY KEY)");
        try(Connection connection=ds.getConnection()) {
            // PostgreSQL's parser, rather than ScriptUtils' generic semicolon splitter, handles PL/pgSQL bodies.
            connection.createStatement().execute(new ClassPathResource("db/migration/V76__add_bm_ad_photos.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        }
        for(String name:new String[]{"admin_account","presale_campaign","partner_profile","property_listing"})
            jdbc.update("INSERT INTO "+name+"(id) VALUES(1),(2)");
    }
    UUID collection(long target) {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO bm_photo_collection(id,campaign_id,created_at) VALUES(?,?,now())",id,target);return id;
    }
    UUID asset(UUID collection) {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO bm_photo_asset(id,collection_id,uploader_admin_id,state,original_name,content_type,size_bytes,created_at,expires_at) VALUES(?,?,1,'PENDING','a.jpg','image/jpeg',100,now(),now()+interval '24 hours')",id,collection);return id;
    }
    @Test void foreignTargetAssetRejected() {
        var a=collection(1);var b=collection(2);var file=asset(a);
        jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,1,NULL,1,1,2,'수정',now())",b);
        assertThatThrownBy(()->jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id) VALUES(?,1,0,?)",b,file))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void revisionCannotBeRewritten() {
        var c=collection(1);var file=asset(c);
        jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,1,?,1,1,2,'적용',now())",c,file);
        jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id,rights_evidence) VALUES(?,1,0,?,'계약 자료')",c,file);
        assertThatThrownBy(()->jdbc.update("UPDATE bm_photo_revision SET reason='변조' WHERE collection_id=?",c)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("DELETE FROM bm_photo_revision_item WHERE collection_id=?",c)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT rights_evidence FROM bm_photo_revision_item WHERE collection_id=?",String.class,c)).isEqualTo("계약 자료");
    }
    @BeforeEach void clean() {
        jdbc.execute("TRUNCATE bm_photo_operation,bm_photo_revision_item,bm_photo_revision,bm_photo_asset,bm_photo_collection CASCADE");
    }
    @Test void actualParentAndSingleTargetAreRequired() {
        assertThatThrownBy(()->jdbc.update("INSERT INTO bm_photo_collection(id,campaign_id,created_at) VALUES(?,999,now())",UUID.randomUUID())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("INSERT INTO bm_photo_collection(id,campaign_id,partner_id,created_at) VALUES(?,1,1,now())",UUID.randomUUID())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        collection(1);
        assertThatThrownBy(()->collection(1)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
