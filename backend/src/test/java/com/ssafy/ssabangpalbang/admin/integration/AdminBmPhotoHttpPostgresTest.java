package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.bmphoto.BmPhotoStorageFixture;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoGatewayProperties;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes={BmAdminIntegrationTestSupport.TestApplication.class,AdminBmPhotoHttpPostgresTest.PhotoConfig.class},properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","ssabangpalbang.bm.photos.enabled=true"})
class AdminBmPhotoHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");}
    @Configuration(proxyBeanMethods=false) @ComponentScan("com.ssafy.ssabangpalbang.bmphoto") static class PhotoConfig {
        @Bean @Primary BmPhotoStorageFixture photoStorageFixture(Clock clock){return new BmPhotoStorageFixture(clock);}
    }
    @Autowired BmPhotoStorageFixture storage;
    @Autowired BmPhotoGatewayProperties photoProperties;
    @BeforeEach void media(){storage.reset();photoProperties.setEnabled(true);}
    long campaign(AdminCookies c)throws Exception{
        var b=businessRequest();((com.fasterxml.jackson.databind.node.ObjectNode)b.path("details")).put("businessType","DEVELOPER_ADVERTISER");
        long id=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();businessState(c,id,0,"PENDING_REVIEW");businessState(c,id,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",id);r.set("details",mapper.valueToTree(completeCampaign()));
        return data(mvc.perform(write(post(CAMPAIGNS),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
    }
    String path(long id){return CAMPAIGNS+"/"+id+"/photos";}
    byte[] image()throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(32,16,BufferedImage.TYPE_INT_RGB),"png",out);return out.toByteArray();}
    String prepareRequest(long size,String type){return mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("originalName","test.png").put("contentType",type).put("sizeBytes",size).toString();}
    JsonNode uploaded(AdminCookies c,long id)throws Exception{
        byte[] bytes=image();var prepared=data(mvc.perform(write(post(path(id)+"/uploads"),c).content(prepareRequest(bytes.length,"image/png"))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn());
        assertThat(prepared.has("uploadKey")).isFalse();assertThat(prepared.has("s3Key")).isFalse();storage.put(prepared.path("uploadUrl").asText(),bytes);
        return data(mvc.perform(write(post(path(id)+"/uploads/"+prepared.path("assetId").asText()+"/complete"),c).content("{\"clientRequestId\":\""+UUID.randomUUID()+"\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("READY")).andReturn());
    }
    String apply(UUID request,long version,long revision,String asset){return "{\"clientRequestId\":\""+request+"\",\"expectedTargetVersion\":"+version+",\"expectedPhotoRevision\":"+revision+",\"orderedItems\":[{\"assetId\":\""+asset+"\",\"rightsEvidence\":\"계약 자료\"}],\"representativeAssetId\":\""+asset+"\",\"reason\":\"사진 적용\"}";}
    @Test void genuineAdminCookieUploadsPreviewsAndAppliesPrivatePhoto()throws Exception{
        var c=loginBm();long id=campaign(c);mvc.perform(get(path(id)).secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.photoRevision").value(0));
        var asset=uploaded(c,id);assertThat(asset.toString()).doesNotContain("bm-images/","downloadUrl","uploadKey");
        var bytes=mvc.perform(get(asset.path("previewPath").asText()).secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andReturn().getResponse().getContentAsByteArray();assertThat(bytes).isNotEmpty();
        String request=apply(UUID.randomUUID(),0,0,asset.path("assetId").asText());mvc.perform(write(put(path(id)),c).content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.data.photoRevision").value(1)).andExpect(jsonPath("$.data.targetVersion").value(1));
        mvc.perform(write(put(path(id)),c).content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.data.photoRevision").value(1));
        mvc.perform(write(put(path(id)),c).content(apply(UUID.randomUUID(),0,0,asset.path("assetId").asText()))).andExpect(status().isConflict());
        mvc.perform(get(CAMPAIGNS+"/"+id).secure(true).cookie(c.session())).andExpect(jsonPath("$.data.status").value("DRAFT")).andExpect(jsonPath("$.data.externalDisplayEnabled").value(false));
    }
    @Test void appJwtOtherPermissionAndMissingCsrfNeverGrantAccess()throws Exception{
        String p=path(999);mvc.perform(get(p)).andExpect(status().isUnauthorized());mvc.perform(get(p).header("Authorization","Bearer app-token").header("X-Admin","true")).andExpect(status().isUnauthorized());
        var account=newAccount(AdminPermission.COMMUNITY);var other=login(account.getLoginId(),PASSWORD);mvc.perform(get(p).secure(true).cookie(other.session())).andExpect(status().isForbidden());
        var c=loginBm();long id=campaign(c);String body=prepareRequest(100,"image/png");
        mvc.perform(post(path(id)+"/uploads").secure(true).cookie(c.session()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path(id)+"/uploads").secure(true).cookie(c.session(),c.csrf()).header("X-XSRF-TOKEN","wrong").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    }
    @Test void pendingPreviewIsUploaderOnlyAndCrossTargetIsNotFound()throws Exception{
        var first=loginBm();long id=campaign(first),otherTarget=campaign(first);var asset=uploaded(first,id);var second=loginBm();
        mvc.perform(get(asset.path("previewPath").asText()).secure(true).cookie(second.session())).andExpect(status().isNotFound());
        mvc.perform(get(path(otherTarget)+"/"+asset.path("assetId").asText()+"/content").secure(true).cookie(first.session())).andExpect(status().isNotFound());
        mvc.perform(write(put(path(id)),first).content(apply(UUID.randomUUID(),0,0,asset.path("assetId").asText()))).andExpect(status().isOk());
        mvc.perform(get(asset.path("previewPath").asText()).secure(true).cookie(second.session())).andExpect(status().isOk());
    }
    @Test void invalidFilesAndUnreadyStorageAreExplicitErrors()throws Exception{
        var c=loginBm();long id=campaign(c);
        mvc.perform(write(post(path(id)+"/uploads"),c).content(prepareRequest(10*1024*1024+1L,"image/png"))).andExpect(status().isPayloadTooLarge());
        mvc.perform(write(post(path(id)+"/uploads"),c).content(prepareRequest(100,"image/webp"))).andExpect(status().isUnsupportedMediaType());
        photoProperties.setEnabled(false);mvc.perform(write(post(path(id)+"/uploads"),c).content(prepareRequest(100,"image/png"))).andExpect(status().isServiceUnavailable());
    }
    @Test void signedPutCannotOutlivePendingAssetRetention()throws Exception{
        var c=loginBm();long id=campaign(c);storage.uploadTtl=Duration.ofHours(48);
        mvc.perform(write(post(path(id)+"/uploads"),c).content(prepareRequest(100,"image/png"))).andExpect(status().isServiceUnavailable());
    }
    @Test void permissionRevocationDuringCompleteIsRecheckedInDatabase()throws Exception{
        var c=loginBm();long id=campaign(c);long actor=adminId;byte[] bytes=image();var prepared=data(mvc.perform(write(post(path(id)+"/uploads"),c).content(prepareRequest(bytes.length,"image/png"))).andExpect(status().isOk()).andReturn());storage.put(prepared.path("uploadUrl").asText(),bytes);
        storage.afterStore=()->jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",actor);
        mvc.perform(write(post(path(id)+"/uploads/"+prepared.path("assetId").asText()+"/complete"),c).content("{\"clientRequestId\":\""+UUID.randomUUID()+"\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT state FROM bm_photo_asset WHERE id=?",String.class,UUID.fromString(prepared.path("assetId").asText()))).isNotEqualTo("READY");
        mvc.perform(get(path(id)).secure(true).cookie(c.session())).andExpect(status().isForbidden());
    }
}
