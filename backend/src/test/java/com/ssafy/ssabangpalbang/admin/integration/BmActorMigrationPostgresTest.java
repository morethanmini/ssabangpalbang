package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@Tag("postgres")
@Testcontainers
class BmActorMigrationPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @Test void upgradingV54PreservesEveryLegacyActorAndAddsSeparateAdminNamespace() {
        var root = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        String database = "bm_actor_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE DATABASE " + database);
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
        migrate(url, "54");
        var db = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        db.update("INSERT INTO member(id,email,password_hash,nickname) VALUES (7,'legacy@example.com','unused','legacy')");
        db.update("INSERT INTO admin_account(id,login_id,password_hash,name) VALUES (7,'current','unused','현재 관리자')");
        UUID key = UUID.randomUUID();
        long business = db.queryForObject("""
                INSERT INTO business_account(created_by_member_id,updated_by_member_id,business_type,client_request_id,
                    business_name,contact_name,contact_phone,request_fingerprint,row_version,status,created_at,updated_at)
                VALUES (7,7,'DEVELOPER_ADVERTISER',?,'기존 업체','담당자','01012345678',?,7,'ACTIVE',now(),now()) RETURNING id
                """, Long.class, key, "a".repeat(64));
        db.update("""
                INSERT INTO business_audit_log(business_id,actor_member_id,action,business_version,created_at)
                VALUES (?,7,'CREATE_BUSINESS',0,now())
                """, business);
        long deleted = db.queryForObject("""
                INSERT INTO business_account(created_by_member_id,business_type,client_request_id,created_at,updated_at,
                    deleted_at,deleted_by_member_id) VALUES (7,'MOVING_PARTNER',?,now(),now(),now(),7) RETURNING id
                """, Long.class, UUID.randomUUID());
        long campaign = db.queryForObject("""
                INSERT INTO presale_campaign(business_id,created_by_member_id,updated_by_member_id,client_request_id,
                    request_fingerprint,status,current_revision,approved_revision,row_version,created_at,updated_at)
                VALUES (?,7,7,?,?,'APPROVED',1,1,3,now(),now()) RETURNING id
                """, Long.class, business, key, "b".repeat(64));
        db.update("""
                INSERT INTO presale_campaign_revision(campaign_id,revision,details,created_by_member_id,created_at)
                VALUES (?,1,'{"headline":"보존할 소재"}'::jsonb,7,now())
                """, campaign);
        db.update("""
                INSERT INTO presale_campaign_audit(campaign_id,revision,campaign_version,actor_member_id,action,
                    from_status,to_status,reason,review_details,created_at)
                VALUES (?,1,3,7,'REVIEW_CAMPAIGN','PENDING_REVIEW','APPROVED','기존 검수','{"confirmed":true}'::jsonb,now())
                """, campaign);
        var tables = List.of("business_account", "business_audit_log", "presale_campaign", "presale_campaign_revision", "presale_campaign_audit");
        var before = tables.stream().map(t -> db.queryForList("SELECT * FROM " + t + " ORDER BY id")).toList();
        migrate(url, null);
        for (int i = 0; i < tables.size(); i++) {
            var after = db.queryForList("SELECT * FROM " + tables.get(i) + " ORDER BY id");
            for (int j = 0; j < before.get(i).size(); j++) assertThat(after.get(j)).containsAllEntriesOf(before.get(i).get(j));
        }
        assertThat(db.queryForObject("SELECT created_by_admin_id FROM business_account WHERE id=?", Long.class, business)).isNull();
        assertThat(db.queryForObject("SELECT deleted_by_admin_id FROM business_account WHERE id=?", Long.class, deleted)).isNull();
        assertThat(db.queryForObject("SELECT actor_admin_id FROM presale_campaign_audit WHERE campaign_id=?", Long.class, campaign)).isNull();
        // Same numeric ID and UUID are independent identities, never a backfill/replay match.
        long current = insertAdminBusiness(db, key);
        assertThat(current).isNotEqualTo(business);
        assertThat(db.queryForObject("SELECT created_by_member_id FROM business_account WHERE id=?", Long.class, current)).isNull();
        assertThatThrownBy(() -> insertAdminBusiness(db, key)).isInstanceOf(DataIntegrityViolationException.class);
        rejects(db, "UPDATE business_account SET created_by_member_id=7 WHERE id=" + current);
        rejects(db, "UPDATE business_account SET created_by_admin_id=NULL WHERE id=" + current);
        rejects(db, "UPDATE business_account SET created_by_admin_id=999999 WHERE id=" + current);
        rejects(db, "UPDATE business_account SET deleted_at=now() WHERE id=" + current);
        rejects(db, "UPDATE business_account SET deleted_by_admin_id=7 WHERE id=" + current);
        db.update("UPDATE business_account SET deleted_at=now(),deleted_by_admin_id=7 WHERE id=?", current);
        rejects(db, "UPDATE business_account SET deleted_by_member_id=7 WHERE id=" + current);
        rejects(db, "UPDATE business_account SET deleted_by_member_id=NULL WHERE id=" + deleted);
        rejects(db, "UPDATE business_audit_log SET actor_admin_id=7");
        rejects(db, "UPDATE business_audit_log SET actor_member_id=NULL");
        rejects(db, "UPDATE presale_campaign_revision SET created_by_admin_id=7");
        rejects(db, "UPDATE presale_campaign_revision SET created_by_member_id=NULL");
        rejects(db, "UPDATE presale_campaign_audit SET actor_admin_id=7");
        rejects(db, "UPDATE presale_campaign_audit SET actor_member_id=NULL");
        rejects(db, "UPDATE presale_campaign SET created_by_admin_id=7");
        rejects(db, "UPDATE presale_campaign SET created_by_member_id=NULL");
        rejects(db, "UPDATE presale_campaign SET updated_by_member_id=NULL");
        rejects(db, "UPDATE presale_campaign SET deleted_at=now()");
        db.update("UPDATE business_account SET updated_by_admin_id=7,row_version=row_version+1 WHERE id=?", business);
        assertThat(db.queryForMap("SELECT created_by_member_id,updated_by_member_id,updated_by_admin_id FROM business_account WHERE id=?", business))
                .containsEntry("created_by_member_id", 7L).containsEntry("updated_by_member_id", 7L).containsEntry("updated_by_admin_id", 7L);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM admin_member", Long.class)).isZero();
    }

    private static long insertAdminBusiness(JdbcTemplate db, UUID key) {
        return db.queryForObject("""
                INSERT INTO business_account(created_by_admin_id,updated_by_admin_id,business_type,client_request_id,
                    business_name,contact_name,contact_phone,request_fingerprint,status,created_at,updated_at)
                VALUES (7,7,'MOVING_PARTNER',?,'신규 업체','담당자','01012345678',?,'DRAFT',now(),now()) RETURNING id
                """, Long.class, key, "c".repeat(64));
    }
    private static void rejects(JdbcTemplate db, String sql) {
        assertThatThrownBy(() -> db.update(sql)).as(sql).isInstanceOf(DataIntegrityViolationException.class);
    }
    private static void migrate(String url, String target) {
        var config = Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).locations("classpath:db/migration");
        if (target != null) config.target(target);
        config.load().migrate();
    }
}
