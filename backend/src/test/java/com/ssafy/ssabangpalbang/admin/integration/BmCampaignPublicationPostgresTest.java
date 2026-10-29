package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.bmphoto.BmPhotoStorageFixture;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real admin cookie/CSRF writes and real PostgreSQL reads; only storage/Redis/JWT I/O are substituted. */
@Tag("postgres") @Testcontainers
@SpringBootTest(classes={BmAdminIntegrationTestSupport.TestApplication.class,BmCampaignPublicationPostgresTest.PhotoConfig.class},properties={
        "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","ssabangpalbang.bm.photos.enabled=true",
        "ssabangpalbang.advertising.presale.delivery-enabled=true"})
class BmCampaignPublicationPostgresTest extends BmAdminIntegrationTestSupport {
    static final String APP="/api/v1/advertising/presale-campaigns";
    static final String QUERY="?placement=MAP&west=126.9&south=37.4&east=127.1&north=37.6";
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");}
    @Configuration(proxyBeanMethods=false) @ComponentScan("com.ssafy.ssabangpalbang.bmphoto") static class PhotoConfig {
        @Bean @Primary PublicationStorage storage(Clock clock){return new PublicationStorage(clock);}
    }
    static class PublicationStorage extends BmPhotoStorageFixture {
        Runnable afterRead=()->{};
        PublicationStorage(Clock clock){super(clock);}
        @Override public byte[] read(BmPhotoStorage.VerifiedObject object,long limit){var bytes=super.read(object,limit);afterRead.run();return bytes;}
    }
    @Autowired PublicationStorage storage;
    @BeforeEach void io(){storage.reset();storage.afterRead=()->{};when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);}
    record Draft(long id,long businessId) {}
    Draft draft(AdminCookies c,long start,long end,double longitude)throws Exception{
        var b=businessRequest();((ObjectNode)b.path("details")).put("businessType","DEVELOPER_ADVERTISER");
        long bid=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,bid,0,"PENDING_REVIEW");businessState(c,bid,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",bid);
        ObjectNode d=mapper.valueToTree(completeCampaign());d.put("startsAt",clock.instant().plusSeconds(start).toString());d.put("endsAt",clock.instant().plusSeconds(end).toString());d.put("longitude",longitude);r.set("details",d);
        long id=data(mvc.perform(write(post(CAMPAIGNS),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();return new Draft(id,bid);
    }
    JsonNode admin(AdminCookies c,long id)throws Exception{return data(mvc.perform(get(CAMPAIGNS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isOk()).andReturn());}
    void approve(AdminCookies c,long id)throws Exception{
        var row=admin(c,id);
        mvc.perform(write(patch(CAMPAIGNS+"/"+id+"/status"),c).content("{\"version\":"+row.path("version")+",\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}")).andExpect(status().isOk());
        row=admin(c,id);
        mvc.perform(write(post(CAMPAIGNS+"/"+id+"/reviews"),c).content("{\"version\":"+row.path("version")+",\"revision\":"+row.path("revision")+",\"decision\":\"APPROVE\",\"reason\":\"확인\",\"checks\":{\"contract\":true,\"rights\":true,\"source\":true,\"claims\":true},\"evidenceReferences\":[\"private-review\"]}")).andExpect(status().isOk());
    }
    JsonNode feed(String suffix)throws Exception{return data(mvc.perform(get(APP+QUERY+suffix).header("Authorization","Bearer test-app-user")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn());}
    JsonNode detail(long id)throws Exception{return data(mvc.perform(get(APP+"/"+id).header("Authorization","Bearer test-app-user")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn());}
    void absent(long id)throws Exception{mvc.perform(get(APP+"/"+id).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound()).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store"))).andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"));}
    UUID upload(AdminCookies c,long id)throws Exception{
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(32,16,BufferedImage.TYPE_INT_RGB),"png",out);byte[] bytes=out.toByteArray();
        String path=CAMPAIGNS+"/"+id+"/photos/uploads";
        var req=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("originalName","private-original.png").put("contentType","image/png").put("sizeBytes",bytes.length);
        var prep=data(mvc.perform(write(post(path),c).content(req.toString())).andExpect(status().isOk()).andReturn());storage.put(prep.path("uploadUrl").asText(),bytes);
        mvc.perform(write(post(path+"/"+prep.path("assetId").asText()+"/complete"),c).content("{\"clientRequestId\":\""+UUID.randomUUID()+"\"}")).andExpect(status().isOk());return UUID.fromString(prep.path("assetId").asText());
    }
    void apply(AdminCookies c,long id,UUID asset)throws Exception{
        long version=admin(c,id).path("version").asLong();long revision=jdbc.queryForObject("SELECT COALESCE(MAX(current_revision),0) FROM bm_photo_collection WHERE campaign_id=?",Long.class,id);
        String body="{\"clientRequestId\":\""+UUID.randomUUID()+"\",\"expectedTargetVersion\":"+version+",\"expectedPhotoRevision\":"+revision+",\"orderedItems\":[{\"assetId\":\""+asset+"\",\"rightsEvidence\":\"private-photo-rights\"}],\"representativeAssetId\":\""+asset+"\",\"reason\":\"사진 적용\"}";
        mvc.perform(write(put(CAMPAIGNS+"/"+id+"/photos"),c).content(body)).andExpect(status().isOk());
    }
    String photoPath(long id,UUID asset){return APP+"/"+id+"/photos/"+asset+"/content";}

    @Test void liveListAndDetailExposeOnlyReviewedPublicFieldsWithoutWrites()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);approve(c,d.id());long audits=count("presale_campaign_audit"),revisions=count("presale_campaign_revision");
        var page=feed("");assertThat(page.path("mode").asText()).isEqualTo("LIVE");assertThat(page.path("displayEnabled").asBoolean()).isTrue();assertThat(page.path("items").findValuesAsText("campaignId")).contains(Long.toString(d.id()));
        assertThat(page.path("policy").path("maxCount").asInt()).isEqualTo(3);assertThat(page.path("policy").path("minRepeatMs").asLong()).isEqualTo(600000);assertThat(page.path("policy").path("listGap").asInt()).isEqualTo(6);
        var list=data(mvc.perform(get(APP+QUERY.replace("placement=MAP","placement=LIST")).header("Authorization","Bearer test-app-user")).andExpect(status().isOk()).andReturn());
        assertThat(list.path("policy").path("maxCount").asInt()).isEqualTo(2);assertThat(list.path("policy").path("minRepeatMs").asLong()).isEqualTo(600000);assertThat(list.path("policy").path("listGap").asInt()).isEqualTo(6);
        var row=detail(d.id());assertThat(row.path("advertisement").path("campaignId").asLong()).isEqualTo(d.id());assertThat(row.path("presale").path("siteName").asText()).isEqualTo("서울 가상 분양");
        assertThat(row.path("presale").path("price").path("minWon").asText()).isEqualTo("500000000");assertThat(row.path("presale").path("price").path("asOf").asText()).isEqualTo("2026-10-20");
        assertThat(row.path("presale").path("officialLinkReviewed").asBoolean()).isTrue();assertThat(row.path("photos").isArray()).isTrue();
        assertThat(row.toString()+page).doesNotContain("contract-test","rights-test","material-test","private-review","contactName","contactPhone","budgetWon","createdByAdminId","businessId","clientRequestId","bm-images/");
        assertThat(count("presale_campaign_audit")).isEqualTo(audits);assertThat(count("presale_campaign_revision")).isEqualTo(revisions);
    }
    @ParameterizedTest @ValueSource(strings={"BEFORE","START","END_MINUS","END"})
    void listAndDetailRespectStartInclusiveEndExclusive(String boundary)throws Exception{
        var c=loginBm();var d=draft(c,60,120,127.0);approve(c,d.id());
        clock.advance(Duration.ofSeconds(switch(boundary){case "BEFORE"->59;case "START"->60;case "END_MINUS"->119;default->120;}));
        boolean visible=Set.of("START","END_MINUS").contains(boundary);var ids=feed("").path("items").findValuesAsText("campaignId");assertThat(ids.contains(Long.toString(d.id()))).isEqualTo(visible);if(visible)detail(d.id());else absent(d.id());
    }
    @ParameterizedTest @ValueSource(strings={"CAMPAIGN_SUSPEND","CAMPAIGN_DELETE","EDIT","BUSINESS_SUSPEND","BUSINESS_DELETE","BUSINESS_TYPE","INVALID_EVIDENCE"})
    void changedOrIneligibleRowsDisappearFromBothRoutes(String change)throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);approve(c,d.id());detail(d.id());
        var row=admin(c,d.id());
        switch(change){
            case "CAMPAIGN_SUSPEND"->mvc.perform(write(patch(CAMPAIGNS+"/"+d.id()+"/status"),c).content("{\"version\":"+row.path("version")+",\"status\":\"SUSPENDED\",\"reason\":\"중지\"}")).andExpect(status().isOk());
            case "CAMPAIGN_DELETE"->mvc.perform(write(delete(CAMPAIGNS+"/"+d.id()),c).content("{\"version\":"+row.path("version")+",\"reason\":\"삭제\"}")).andExpect(status().isOk());
            case "EDIT"->{var r=mapper.createObjectNode().put("version",row.path("version").asLong()).put("reason","자료 변경");r.set("details",row.path("details"));mvc.perform(write(put(CAMPAIGNS+"/"+d.id()),c).content(r.toString())).andExpect(status().isOk());}
            case "BUSINESS_SUSPEND"->businessState(c,d.businessId(),2,"SUSPENDED");
            case "BUSINESS_DELETE"->mvc.perform(write(delete(BUSINESSES+"/"+d.businessId()),c).content("{\"version\":2,\"reason\":\"삭제\"}")).andExpect(status().isOk());
            case "BUSINESS_TYPE"->jdbc.update("UPDATE business_account SET business_type='MOVING_PARTNER' WHERE id=?",d.businessId());
            default->jdbc.update("UPDATE presale_campaign_revision SET details=jsonb_set(details,'{material,rightsEvidence}','null') WHERE campaign_id=? AND revision=1",d.id());
        }
        assertThat(feed("").path("items").findValuesAsText("campaignId")).doesNotContain(Long.toString(d.id()));absent(d.id());
    }
    @Test void pausedCampaignRequiresReviewBeforeItCanReturnAgain()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);approve(c,d.id());
        mvc.perform(write(patch(CAMPAIGNS+"/"+d.id()+"/status"),c).content("{\"version\":2,\"status\":\"SUSPENDED\",\"reason\":\"중지\"}")).andExpect(status().isOk());absent(d.id());
        approve(c,d.id());detail(d.id());
    }
    @Test void keysetMovesPastEmptyFilteredPage()throws Exception{
        var c=loginBm();var good=draft(c,-60,600,127.0);approve(c,good.id());var filtered=draft(c,-60,600,130.0);approve(c,filtered.id());
        var first=feed("&size=1");assertThat(first.path("items")).isEmpty();assertThat(first.path("hasMore").asBoolean()).isTrue();assertThat(first.path("nextCursor").asLong()).isEqualTo(filtered.id());
        var next=feed("&size=1&beforeId="+filtered.id());assertThat(next.path("items").findValuesAsText("campaignId")).containsExactly(Long.toString(good.id()));
    }
    @Test void onlyCurrentApprovedPhotoIsAvailableAndMetadataNeverLeaks()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);UUID asset=upload(c,d.id()),pending=upload(c,d.id());apply(c,d.id(),asset);approve(c,d.id());
        var row=detail(d.id());assertThat(row.path("photoRevision").asLong()).isEqualTo(1);assertThat(row.path("photos").size()).isEqualTo(1);assertThat(row.path("representativePhotoId").asText()).isEqualTo(asset.toString());
        assertThat(row.toString()).doesNotContain("private-photo-rights","private-original.png","bm-images/","safeKey","uploadUrl","originalKey");
        mvc.perform(get(photoPath(d.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(get(photoPath(d.id(),pending)).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        var other=draft(c,-60,600,127.0);approve(c,other.id());mvc.perform(get(photoPath(other.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        apply(c,d.id(),pending);absent(d.id());mvc.perform(get(photoPath(d.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        approve(c,d.id());detail(d.id());mvc.perform(get(photoPath(d.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        mvc.perform(get(photoPath(d.id(),pending)).header("Authorization","Bearer test-app-user")).andExpect(status().isOk());
    }
    @Test void textRevisionAfterPhotoApprovalDoesNotMakeCurrentPhotoDisappear()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);UUID asset=upload(c,d.id());apply(c,d.id(),asset);approve(c,d.id());
        var row=admin(c,d.id());var r=mapper.createObjectNode().put("version",row.path("version").asLong()).put("reason","설명 변경");r.set("details",row.path("details"));mvc.perform(write(put(CAMPAIGNS+"/"+d.id()),c).content(r.toString())).andExpect(status().isOk());approve(c,d.id());
        assertThat(detail(d.id()).path("photos").size()).isEqualTo(1);mvc.perform(get(photoPath(d.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isOk());
    }
    @Test void invalidManagedPhotoSuppressesWholeAdvertisementRatherThanFallingBack()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);UUID asset=upload(c,d.id());apply(c,d.id(),asset);approve(c,d.id());
        jdbc.update("UPDATE bm_photo_asset SET safe_deleted_at=CURRENT_TIMESTAMP WHERE id=?",asset);absent(d.id());assertThat(feed("").path("items").findValuesAsText("campaignId")).doesNotContain(Long.toString(d.id()));
    }
    @Test void revocationDuringStorageReadPreventsBytesFromLeavingServer()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);UUID asset=upload(c,d.id());apply(c,d.id(),asset);approve(c,d.id());
        storage.afterRead=()->jdbc.update("UPDATE presale_campaign SET status='SUSPENDED',row_version=row_version+1 WHERE id=?",d.id());
        mvc.perform(get(photoPath(d.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
    }
    @Test void corruptStorageBytesAreNotReturned()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);UUID asset=upload(c,d.id());apply(c,d.id(),asset);approve(c,d.id());
        String key=jdbc.queryForObject("SELECT safe_key FROM bm_photo_asset WHERE id=?",String.class,asset);byte[] bad=storage.objects.get(key).clone();bad[0]^=1;storage.objects.put(key,bad);
        mvc.perform(get(photoPath(d.id(),asset)).header("Authorization","Bearer test-app-user")).andExpect(status().isServiceUnavailable());
    }
    @Test void appJwtRemainsMandatoryWhenDeliveryIsEnabled()throws Exception{
        var c=loginBm();var d=draft(c,-60,600,127.0);approve(c,d.id());
        mvc.perform(get(APP+QUERY).secure(true).cookie(c.session())).andExpect(status().isUnauthorized());
        mvc.perform(get(APP+"/"+d.id())).andExpect(status().isUnauthorized());mvc.perform(get(photoPath(d.id(),UUID.randomUUID()))).andExpect(status().isUnauthorized());
        mvc.perform(get(APP+"/"+d.id()+"?preview=true").header("Authorization","Bearer test-app-user")).andExpect(status().isBadRequest());
    }
}
