package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.partner.service.PartnerReadinessService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.Timestamp;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real PG/admin/app paths; only external storage, app JWT parsing and Redis I/O are substituted. */
@Tag("postgres") @Testcontainers
@SpringBootTest(classes={BmAdminIntegrationTestSupport.TestApplication.class,BmCampaignPublicationPostgresTest.PhotoConfig.class},properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","ssabangpalbang.advertising.listing.delivery-enabled=true",
    "ssabangpalbang.bm.photos.enabled=true"})
class ListingLifecyclePostgresTest extends ListingAdminHttpContract {
    static final String APP="/api/v1/advertising/listings";
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");}
    @Autowired BmCampaignPublicationPostgresTest.PublicationStorage storage;
    @Autowired PlatformTransactionManager transactions;
    @Autowired CampaignAppService campaigns;
    @Autowired ListingAppService app;
    @Autowired PartnerReadinessService partners;
    @Autowired AdminBmAccessService access;
    @BeforeEach void externalIo(){storage.reset();storage.afterRead=()->{};when(appTokens.parseAccessToken("listing-user")).thenReturn(999L);}
    record Fixture(AdminCookies cookies,long id,long apartment,long business,String source) {String path(){return LISTINGS+"/"+id;}String command(){return path()+"/lifecycle";}}
    Fixture fixture(boolean approved)throws Exception {
        var c=loginBm();var r=request(c);var row=create(c,r);
        var f=new Fixture(c,row.path("listingId").asLong(),row.path("details").path("apartmentId").asLong(),row.path("businessId").asLong(),r.path("sourceReference").asText());
        if(approved)approve(f);return f;
    }
    JsonNode admin(Fixture f)throws Exception{return data(mvc.perform(get(f.path()).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());}
    ObjectNode command(long version,String action){return mapper.createObjectNode().put("version",version).put("action",action).put("reason","운영 근거 확인");}
    ObjectNode command(Fixture f,String action)throws Exception{return command(admin(f).path("version").asLong(),action);}
    JsonNode act(Fixture f,ObjectNode r)throws Exception{return data(mvc.perform(write(post(f.command()),f.cookies()).content(r.toString())).andExpect(status().isOk()).andReturn());}
    void approve(Fixture f)throws Exception {
        var r=mapper.createObjectNode().put("version",admin(f).path("version").asLong()).put("status","PENDING_REVIEW").put("reason","운영 자료 재검수");
        var row=data(mvc.perform(write(patch(f.path()+"/status"),f.cookies()).content(r.toString())).andExpect(status().isOk()).andReturn());
        mvc.perform(write(post(f.path()+"/reviews"),f.cookies()).content(review(row).toString())).andExpect(status().isOk());
    }
    void visible(Fixture f)throws Exception{mvc.perform(get(APP+"/"+f.id()).header("Authorization","Bearer listing-user")).andExpect(status().isOk());}
    void absent(Fixture f)throws Exception {
        mvc.perform(get(APP+"/"+f.id()).header("Authorization","Bearer listing-user")).andExpect(status().isNotFound());
        var page=data(mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+f.apartment()).header("Authorization","Bearer listing-user")).andExpect(status().isOk()).andReturn());
        assertThat(page.path("items").findValuesAsText("listingId")).doesNotContain(Long.toString(f.id()));
    }
    void cannotSubmit(Fixture f)throws Exception {
        mvc.perform(write(patch(f.path()+"/status"),f.cookies()).content(mapper.createObjectNode().put("version",admin(f).path("version").asLong()).put("status","PENDING_REVIEW").put("reason","우회 시도").toString())).andExpect(status().isConflict());
    }
    @Test void additiveLifecycleSchemaPreservesLegacyObjectDefaultAndRejectsNonObjects()throws Exception {
        var f=fixture(false);
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns WHERE table_schema='public' AND table_name='property_listing' AND column_name='lifecycle'",String.class)).contains("'{}'::jsonb");
        jdbc.update("UPDATE property_listing SET lifecycle=DEFAULT WHERE id=?",f.id());
        assertThat(admin(f).path("lifecycle").path("state").asText()).isEqualTo("AVAILABLE");
        assertThatThrownBy(()->jdbc.update("UPDATE property_listing SET lifecycle='[]'::jsonb WHERE id=?",f.id()))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasMessageContaining("ck_listing_lifecycle_object");
        assertThat(jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid='property_listing_audit'::regclass AND conname='property_listing_audit_action_check'",String.class))
            .contains("CREATE","UPDATE","STATUS","REVIEW","DELETE").doesNotContain("RECONFIRM","RESTORE");
    }
    @Test void completedListingRequiresExplicitRestoreAndReReviewEvenAfterContentEdit()throws Exception {
        var f=fixture(true);visible(f);var stopped=act(f,command(f,"COMPLETE").put("evidenceReference","synthetic-completion"));
        assertThat(stopped.path("effectiveState").asText()).isEqualTo("COMPLETED");absent(f);
        var edit=mapper.createObjectNode().put("version",stopped.path("version").asLong()).put("reason","내용 수정");edit.set("details",stopped.path("details"));
        mvc.perform(write(put(f.path()),f.cookies()).content(edit.toString())).andExpect(status().isOk());cannotSubmit(f);absent(f);
        act(f,command(f,"RESTORE").put("evidenceReference","synthetic-restore"));assertThat(admin(f).path("status").asText()).isEqualTo("DRAFT");absent(f);
        approve(f);visible(f);
        var history=data(mvc.perform(get(f.path()+"/audits").secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());
        assertThat(history.path("items").findValuesAsText("lastAction")).contains("COMPLETE","RESTORE");
    }
    @Test void exactExpiryStopsDetailFeedAndSubmissionUntilAValidReconfirmation()throws Exception {
        var f=fixture(false);String end=clock.instant().plusSeconds(10).toString();act(f,command(f,"SET_DEADLINES").put("expiresAt",end));approve(f);
        var result=mvc.perform(get(APP+"/"+f.id()).header("Authorization","Bearer listing-user")).andExpect(status().isOk()).andExpect(jsonPath("$.data.item.validUntil").value(end)).andReturn();
        assertThat(data(result).toString()).doesNotContain("evidenceReference","lifecycle","lastConfirmedAt");
        clock.advance(Duration.ofSeconds(9));visible(f);clock.advance(Duration.ofSeconds(1));absent(f);cannotSubmit(f);
        assertThat(admin(f).path("effectiveState").asText()).isEqualTo("EXPIRED");
        var r=command(f,"RECONFIRM").put("confirmedOn",date().toString()).put("evidenceReference","synthetic-reconfirmation");
        mvc.perform(write(post(f.command()),f.cookies()).content(r.toString())).andExpect(status().isBadRequest());
        r.put("expiresAt",clock.instant().plusSeconds(30).toString());act(f,r);absent(f);approve(f);visible(f);
    }
    @Test void requestHidesImmediatelyAndReconfirmationPreservesTheOldDetailVersion()throws Exception {
        var f=fixture(false);var first=admin(f);var edit=mapper.createObjectNode().put("version",first.path("version").asLong()).put("reason","제공 자료 확인일");
        edit.set("details",first.path("details").deepCopy());((ObjectNode)edit.path("details").path("content")).put("confirmedOn",date().minusDays(1).toString());
        mvc.perform(write(put(f.path()),f.cookies()).content(edit.toString())).andExpect(status().isOk());approve(f);
        act(f,command(f,"REQUEST_CONFIRMATION").put("confirmationDueAt",clock.instant().plusSeconds(20).toString()));absent(f);cannotSubmit(f);
        var renewed=act(f,command(f,"RECONFIRM").put("confirmedOn",date().toString()).put("evidenceReference","synthetic-reconfirmation"));
        assertThat(renewed.path("detailsRevision").asLong()).isEqualTo(3);assertThat(renewed.path("lifecycle").path("confirmationDueAt").isNull()).isTrue();
        assertThat(renewed.path("lifecycle").path("lastConfirmedAt").asText()).isEqualTo(clock.instant().toString());absent(f);approve(f);visible(f);
        mvc.perform(get(f.path()+"/revisions/2").secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.details.content.confirmedOn").value(date().minusDays(1).toString()));
        mvc.perform(get(f.path()+"/revisions/3").secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.details.content.confirmedOn").value(date().toString()));
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"DELETE","COMPLETE","EXPIRE"})
    void pendingConfirmationSurvivesDeletionOrTerminalRestorationUntilReconfirmed(String intermediate)throws Exception {
        var f=fixture(true);
        act(f,command(f,"REQUEST_CONFIRMATION").put("confirmationDueAt",clock.instant().plusSeconds(30).toString()));
        JsonNode restored;
        if(intermediate.equals("DELETE")) {
            long version=admin(f).path("version").asLong();
            mvc.perform(write(delete(f.path()),f.cookies()).content(mapper.createObjectNode().put("version",version).put("reason","삭제 후에도 미완료 확인 의무 유지").toString())).andExpect(status().isOk());
            restored=act(f,command(version+1,"RESTORE").put("evidenceReference","synthetic-restore"));
        } else {
            var r=command(f,intermediate);if(intermediate.equals("COMPLETE"))r.put("evidenceReference","synthetic-completion");act(f,r);
            restored=act(f,command(f,"RESTORE").put("evidenceReference","synthetic-restore"));
        }
        assertThat(restored.path("effectiveState").asText()).isEqualTo("NEEDS_CONFIRMATION");
        assertThat(restored.path("lifecycle").path("lastConfirmedAt").isNull()).isTrue();cannotSubmit(f);absent(f);
        act(f,command(f,"RECONFIRM").put("confirmedOn",date().toString()).put("evidenceReference","synthetic-reconfirmation"));
        approve(f);visible(f);
    }
    @Test void scheduledConfirmationBoundaryHidesWithoutMutatingTheRow()throws Exception {
        var f=fixture(false);act(f,command(f,"SET_DEADLINES").put("confirmationDueAt",clock.instant().plusSeconds(10).toString()));approve(f);long version=admin(f).path("version").asLong();
        clock.advance(Duration.ofSeconds(9));visible(f);clock.advance(Duration.ofSeconds(1));absent(f);
        assertThat(admin(f).path("version").asLong()).isEqualTo(version);cannotSubmit(f);
    }
    @Test void softDeletedListingCanBeFoundOnlyByAdminOptInAndRestoresSameIdentity()throws Exception {
        var f=fixture(true);long version=admin(f).path("version").asLong();
        mvc.perform(write(delete(f.path()),f.cookies()).content(mapper.createObjectNode().put("version",version).put("reason","잘못 삭제한 자료").toString())).andExpect(status().isOk());absent(f);
        var regular=data(mvc.perform(get(LISTINGS+"?officeId="+jdbc.queryForObject("SELECT office_id FROM property_listing WHERE id=?",Long.class,f.id())).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());
        assertThat(regular.path("items").findValuesAsText("listingId")).doesNotContain(Long.toString(f.id()));
        var deleted=data(mvc.perform(get(LISTINGS+"?includeDeleted=true&officeId="+jdbc.queryForObject("SELECT office_id FROM property_listing WHERE id=?",Long.class,f.id())).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());
        assertThat(deleted.path("items").findValuesAsText("effectiveState")).contains("DELETED");
        var restored=act(f,command(version+1,"RESTORE").put("evidenceReference","synthetic-restore"));
        assertThat(restored.path("listingId").asLong()).isEqualTo(f.id());assertThat(restored.path("sourceReference").asText()).isEqualTo(f.source());
        assertThat(restored.path("deletedAt").isNull()).isTrue();assertThat(restored.path("status").asText()).isEqualTo("DRAFT");absent(f);approve(f);visible(f);
    }
    @Test void restoringExpiredMetadataDoesNotSilentlyExtendItOrAnInactiveOffice()throws Exception {
        var f=fixture(false);act(f,command(f,"SET_DEADLINES").put("expiresAt",clock.instant().plusSeconds(10).toString()));approve(f);act(f,command(f,"EXPIRE"));
        clock.advance(Duration.ofSeconds(10));act(f,command(f,"RESTORE").put("evidenceReference","synthetic-restore"));cannotSubmit(f);absent(f);
        jdbc.update("UPDATE business_account SET status='SUSPENDED' WHERE id=?",f.business());
        act(f,command(f,"RECONFIRM").put("confirmedOn",date().toString()).put("evidenceReference","new-source").put("expiresAt",clock.instant().plusSeconds(20).toString()));
        cannotSubmit(f);absent(f);
    }
    @Test void malformedFieldsPastDeadlinesAndStaleVersionsDoNotChangeEvidence()throws Exception {
        var f=fixture(true);long before=jdbc.queryForObject("SELECT count(*) FROM property_listing_audit WHERE listing_id=?",Long.class,f.id());
        var invalid=List.of(command(f,"SET_DEADLINES"),command(f,"SET_DEADLINES").put("expiresAt",clock.instant().toString()),
            command(f,"REQUEST_CONFIRMATION"),command(f,"RECONFIRM").put("confirmedOn",date().plusDays(1).toString()).put("evidenceReference","source"),
            command(f,"RECONFIRM").put("confirmedOn",date().minusDays(1).toString()).put("evidenceReference","stale-source"),
            command(f,"COMPLETE"),command(f,"COMPLETE").put("evidenceReference","source").put("expiresAt",clock.instant().plusSeconds(10).toString()),
            command(f,"SUSPEND").put("confirmedOn",date().toString()),command(f,"RESTORE"),command(f,"ACTIVE"));
        for(var r:invalid)mvc.perform(write(post(f.command()),f.cookies()).content(r.toString())).andExpect(status().isBadRequest());
        mvc.perform(write(post(f.command()),f.cookies()).content(command(0,"SUSPEND").toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM property_listing_audit WHERE listing_id=?",Long.class,f.id())).isEqualTo(before);visible(f);
    }
    @Test void appJwtOtherAdminRolesRevokedGrantsAndMissingCsrfCannotAct()throws Exception {
        var f=fixture(true);var body=command(f,"SUSPEND").toString();
        mvc.perform(post(f.command()).secure(true).cookie(f.cookies().csrf()).header("X-XSRF-TOKEN",f.cookies().csrf().getValue()).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(f.command()).secure(true).cookie(f.cookies().csrf()).header("X-XSRF-TOKEN",f.cookies().csrf().getValue()).header("Authorization","Bearer listing-user").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(f.command()).secure(true).cookie(f.cookies().session()).contentType("application/json").content(body)).andExpect(status().isForbidden());
        var other=newAccount(com.ssafy.ssabangpalbang.admin.domain.AdminPermission.COMMUNITY);var cookies=login(other.getLoginId(),PASSWORD);
        mvc.perform(write(post(f.command()),cookies).content(body)).andExpect(status().isForbidden());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(write(post(f.command()),f.cookies()).content(body)).andExpect(status().isForbidden());visible(f);
    }
    @Test void concurrentOperatorsHaveOnlyOneSuccessfulVersionedTransition()throws Exception {
        var f=fixture(true);var other=newAccount(com.ssafy.ssabangpalbang.admin.domain.AdminPermission.BM);var cookies=login(other.getLoginId(),PASSWORD);
        var a=command(f,"SUSPEND");var b=command(f,"COMPLETE").put("evidenceReference","synthetic-completion");long before=jdbc.queryForObject("SELECT count(*) FROM property_listing_audit WHERE listing_id=?",Long.class,f.id());
        var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {var one=pool.submit(()->{start.await(10,TimeUnit.SECONDS);return mvc.perform(write(post(f.command()),f.cookies()).content(a.toString())).andReturn().getResponse().getStatus();});
            var two=pool.submit(()->{start.await(10,TimeUnit.SECONDS);return mvc.perform(write(post(f.command()),cookies).content(b.toString())).andReturn().getResponse().getStatus();});start.countDown();
            assertThat(List.of(one.get(20,TimeUnit.SECONDS),two.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        } finally {start.countDown();pool.shutdownNow();}
        assertThat(jdbc.queryForObject("SELECT count(*) FROM property_listing_audit WHERE listing_id=?",Long.class,f.id())).isEqualTo(before+1);absent(f);
    }
    @Test void failedAuditWriteRollsBackTheListingOperation()throws Exception {
        var f=fixture(true);var before=admin(f);var r=command(f,"SUSPEND");
        // Disposable test database only. Reject the next audit insert, not the business update.
        jdbc.execute("ALTER TABLE property_listing_audit ADD CONSTRAINT be052_test_audit_fail CHECK (listing_id<>"+f.id()+") NOT VALID");
        try {mvc.perform(write(post(f.command()),f.cookies()).content(r.toString())).andExpect(status().isInternalServerError());}
        finally {jdbc.execute("ALTER TABLE property_listing_audit DROP CONSTRAINT be052_test_audit_fail");}
        var after=admin(f);assertThat(after.path("version").asLong()).isEqualTo(before.path("version").asLong());assertThat(after.path("status").asText()).isEqualTo("ACTIVE");visible(f);
    }
    @Test void stoppedListingKeepsPriorInquiryButCannotAcceptANewOne()throws Exception {
        var f=fixture(true);long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,'synthetic') RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid");
        var p=new InquiryPolicy(true,30,"synthetic-consent","synthetic-notice",Base64.getEncoder().encodeToString(new byte[32]),true);
        var flow=new InquiryWorkflowService(jdbc,clock,p,new InquiryCipher(p),new CurrentInquiryRecipientAccess(jdbc,campaigns,app,partners),access,
            new InquiryMetricRecorder(jdbc,new ServiceMetricsService(jdbc,clock,new MetricsPolicy(false,7,"synthetic",true))));
        var tx=new TransactionTemplate(transactions);
        var original=tx.execute(s->flow.create(member,new InquiryCreateRequest(UUID.randomUUID(),InquiryKind.BROKER_LISTING,f.id(),f.business(),"synthetic-consent",true,true,"synthetic","01000000000",null,null)));
        act(f,command(f,"COMPLETE").put("evidenceReference","synthetic-completion"));
        assertThat(tx.execute(s->flow.get(member,original.id())).id()).isEqualTo(original.id());
        assertThatThrownBy(()->tx.execute(s->flow.create(member,new InquiryCreateRequest(UUID.randomUUID(),InquiryKind.BROKER_LISTING,f.id(),f.business(),"synthetic-consent",true,true,"synthetic","01000000000",null,null))))
            .isInstanceOf(com.ssafy.ssabangpalbang.global.error.BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE resource_id=? AND kind='BROKER_LISTING'",Long.class,f.id())).isEqualTo(1);
    }
    @Test void operationDuringPhotoReadAndDeadlineCrossingDoNotReturnBytes()throws Exception {
        for(boolean byTime:List.of(false,true)) {
            var f=fixture(false);if(byTime)act(f,command(f,"SET_DEADLINES").put("expiresAt",clock.instant().plusSeconds(1).toString()));approve(f);UUID photo=seedPhoto(f);
            mvc.perform(get(APP+"/"+f.id()+"/photos/"+photo+"/content").header("Authorization","Bearer listing-user")).andExpect(status().isOk());
            storage.afterRead=()->{if(byTime)clock.advance(Duration.ofSeconds(1));else try {act(f,command(f,"COMPLETE").put("evidenceReference","synthetic-completion"));}catch(Exception e){throw new IllegalStateException(e);}};
            mvc.perform(get(APP+"/"+f.id()+"/photos/"+photo+"/content").header("Authorization","Bearer listing-user")).andExpect(status().isNotFound());absent(f);storage.afterRead=()->{};
        }
    }
    UUID seedPhoto(Fixture f)throws Exception {
        var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32,16,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",out);byte[] bytes=out.toByteArray();
        UUID collection=UUID.randomUUID(),asset=UUID.randomUUID();String key="bm-images/synthetic/"+asset;storage.objects.put(key,bytes);
        var row=admin(f);jdbc.update("INSERT INTO bm_photo_collection(id,listing_id,created_at) VALUES(?,?,?)",collection,f.id(),Timestamp.from(clock.instant()));
        String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        jdbc.update("INSERT INTO bm_photo_asset(id,collection_id,uploader_admin_id,state,original_name,content_type,size_bytes,created_at,expires_at,safe_key,safe_content_type,safe_size_bytes,sha256,width,height) VALUES(?,?,?,'READY','synthetic.png','image/png',?,?,?,?,'image/png',?,?,32,16)",asset,collection,adminId,bytes.length,Timestamp.from(clock.instant()),Timestamp.from(clock.instant().plusSeconds(600)),key,bytes.length,hash);
        jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,1,?,?,?,?,?,?)",collection,asset,adminId,row.path("version").asLong(),row.path("detailsRevision").asLong(),"synthetic photo",Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id,rights_evidence) VALUES(?,1,0,?,'synthetic-rights')",collection,asset);
        jdbc.update("UPDATE bm_photo_collection SET managed=true,current_revision=1 WHERE id=?",collection);return asset;
    }
}
