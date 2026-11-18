package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.advertising.domain.*;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.advertising.service.PresaleCampaignService;
import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoManifestService;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoGatewayProperties;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.*;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.broker.service.BrokerOfficeService;
import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.service.PropertyListingService;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.domain.PartnerStatus;
import com.ssafy.ssabangpalbang.partner.service.PartnerProfileService;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes={BmAdminIntegrationTestSupport.TestApplication.class,BmPhotoApprovalPostgresTest.PhotoConfig.class},properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","ssabangpalbang.bm.photos.enabled=true"})
class BmPhotoApprovalPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");}
    @Configuration(proxyBeanMethods=false) @ComponentScan("com.ssafy.ssabangpalbang.bmphoto") static class PhotoConfig {}
    @Autowired BmPhotoManifestService photos;
    @Autowired BmPhotoGatewayProperties photoProperties;
    @Autowired AdminBusinessService businesses;
    @Autowired PresaleCampaignService campaigns;
    @Autowired PartnerProfileService partners;
    @Autowired BrokerOfficeService offices;
    @Autowired PropertyListingService listings;
    AdminPrincipal principal;
    @BeforeEach void actor(){var account=newAccount(AdminPermission.BM);adminId=account.getId();principal=AdminPrincipal.from(account);authenticate();photoProperties.setEnabled(true);}
    void authenticate(){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,List.of()));}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    long business(BusinessType type){var b=businesses.create(new BusinessCreateRequest(UUID.randomUUID(),new BusinessDetails(type,"가상 업체",null,"담당","01012345678",null))).response();b=businesses.changeStatus(b.businessId(),new BusinessStatusChangeRequest(b.version(),BusinessStatus.PENDING_REVIEW,"확인"));return businesses.changeStatus(b.businessId(),new BusinessStatusChangeRequest(b.version(),BusinessStatus.ACTIVE,"확인")).businessId();}
    TargetRef target(BmPhotoTarget type){
        if(type==BmPhotoTarget.PRESALE_CAMPAIGN)return new TargetRef(type,campaigns.create(new CampaignCreateRequest(UUID.randomUUID(),business(BusinessType.DEVELOPER_ADVERTISER),completeCampaign())).response().campaignId());
        if(type==BmPhotoTarget.PARTNER){var d=new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11680"),new PartnerContent("이사 서비스","소개","02-1234-5678",List.of(),null,new PartnerContent.Contract("근거","v1",clock.instant().minusSeconds(3600),clock.instant().plusSeconds(3600))));return new TargetRef(type,partners.create(new PartnerRequests.Create(UUID.randomUUID(),business(BusinessType.MOVING_PARTNER),d)).response().partnerId());}
        long bid=business(BusinessType.REAL_ESTATE_BROKER);var b=businesses.get(bid);
        var office=offices.create(new BrokerRequests.Create(UUID.randomUUID(),bid,new BrokerDetails("가상 사무소","서울특별시 강남구 테스트로 1",UUID.randomUUID().toString(),"대표","담당","02-1234-5678",Set.of("11680")))).response();
        office=offices.changeStatus(office.officeId(),new BrokerRequests.Status(office.version(),BrokerStatus.PENDING_REVIEW,"확인"));
        office=offices.review(office.officeId(),new BrokerRequests.Review(office.version(),b.version(),BrokerRequests.Decision.CONFIRM,"자료 확인",List.of("근거"),clock.instant().minusSeconds(60),clock.instant().plusSeconds(3600),new BrokerRequests.Checks(true,true,true,true),"확인"));
        long apartment=jdbc.queryForObject("INSERT INTO apartment(complex_code,name,address,district_code,longitude,latitude,created_at,updated_at) VALUES (?,'가상 단지','서울특별시 테스트로 1','11680',127.0,37.5,now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        var content=new ListingContent("가상 매물",ListingContent.TradeType.SALE,new BigDecimal("84"),"10층",new ListingContent.Price(new BigDecimal("900000000"),null,null),"협의",LocalDate.ofInstant(clock.instant(),ZoneOffset.UTC),"02-1234-5678",List.of(new ListingContent.Photo("기존 참조","기존 근거")),"원본 근거","광고 정보");
        return new TargetRef(type,listings.create(new ListingRequests.Create(UUID.randomUUID(),office.officeId(),UUID.randomUUID().toString(),new ListingDetails(apartment,content))).response().listingId());
    }
    UUID ready(TargetRef ref){
        String column=switch(ref.type()){case PRESALE_CAMPAIGN->"campaign_id";case PARTNER->"partner_id";case LISTING->"listing_id";};
        var collections=jdbc.queryForList("SELECT id FROM bm_photo_collection WHERE "+column+"=?",UUID.class,ref.id());UUID collection=collections.isEmpty()?UUID.randomUUID():collections.get(0);
        if(collections.isEmpty())jdbc.update("INSERT INTO bm_photo_collection(id,"+column+",created_at) VALUES(?,?,?)",collection,ref.id(),java.sql.Timestamp.from(clock.instant()));
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO bm_photo_asset(id,collection_id,uploader_admin_id,state,original_name,content_type,size_bytes,safe_key,safe_content_type,safe_size_bytes,sha256,width,height,created_at,expires_at) VALUES(?,?,?,'READY','test.png','image/png',100,?,'image/png',100,?,32,16,?,?)",id,collection,adminId,"bm-images/final/"+id,"a".repeat(64),java.sql.Timestamp.from(clock.instant()),java.sql.Timestamp.from(clock.instant().plusSeconds(86400)));return id;
    }
    void approve(TargetRef ref){
        switch(ref.type()){
            case PRESALE_CAMPAIGN->{var c=campaigns.get(ref.id());c=campaigns.changeStatus(ref.id(),new CampaignStatusRequest(c.version(),CampaignStatus.PENDING_REVIEW,"제출"));campaigns.review(ref.id(),new CampaignReviewRequest(c.version(),c.revision(),CampaignReviewRequest.Decision.APPROVE,new CampaignReviewRequest.Checks(true,true,true,true),List.of("근거"),"검수"));}
            case PARTNER->{var p=partners.get(ref.id());p=partners.changeStatus(ref.id(),new PartnerRequests.Status(p.version(),PartnerStatus.PENDING_REVIEW,"제출"));partners.review(ref.id(),new PartnerRequests.Review(p.version(),businesses.get(p.businessId()).version(),PartnerRequests.Decision.APPROVE,new PartnerRequests.Checks(true,true,true,true),List.of("근거"),"검수"));}
            case LISTING->{var l=listings.get(ref.id());l=listings.changeStatus(ref.id(),new ListingRequests.Status(l.version(),ListingStatus.PENDING_REVIEW,"제출"));listings.review(ref.id(),new ListingRequests.Review(l.version(),l.businessVersion(),l.officeVersion(),l.apartment().fingerprint(),ListingRequests.Decision.APPROVE,new ListingRequests.Checks(true,true,true,true,true,true),List.of("근거"),"검수"));}
        }
    }
    void submit(TargetRef ref,long version){switch(ref.type()){case PRESALE_CAMPAIGN->campaigns.changeStatus(ref.id(),new CampaignStatusRequest(version,CampaignStatus.PENDING_REVIEW,"제출"));case PARTNER->partners.changeStatus(ref.id(),new PartnerRequests.Status(version,PartnerStatus.PENDING_REVIEW,"제출"));case LISTING->listings.changeStatus(ref.id(),new ListingRequests.Status(version,ListingStatus.PENDING_REVIEW,"제출"));}}
    String state(TargetRef ref){String table=switch(ref.type()){case PRESALE_CAMPAIGN->"presale_campaign";case PARTNER->"partner_profile";case LISTING->"property_listing";};return jdbc.queryForObject("SELECT status FROM "+table+" WHERE id=?",String.class,ref.id());}
    Replace replace(long version,long revision,List<PhotoItem> items,UUID cover){return new Replace(UUID.randomUUID(),version,revision,items,cover,"사진 자료 수정");}
    @ParameterizedTest @EnumSource(BmPhotoTarget.class) void applyingPhotosRevokesExistingApprovalAndCreatesMatchingHistory(BmPhotoTarget type){
        var ref=target(type);approve(ref);var before=photos.get(ref);UUID id=ready(ref);var request=replace(before.targetVersion(),0,List.of(new PhotoItem(id,"계약 자료")),id);
        var result=photos.replace(ref,request);assertThat(result.targetVersion()).isEqualTo(before.targetVersion()+1);assertThat(result.detailsRevision()).isEqualTo(before.detailsRevision()+1);
        assertThat(result.photoRevision()).isEqualTo(1);assertThat(state(ref)).isEqualTo("DRAFT");assertThat(photos.replace(ref,request)).isEqualTo(result);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_photo_revision WHERE representative_asset_id=?",Long.class,id)).isEqualTo(1);
        String audit=switch(type){case PRESALE_CAMPAIGN->"presale_campaign_audit";case PARTNER->"partner_profile_audit";case LISTING->"property_listing_audit";};
        String targetColumn=switch(type){case PRESALE_CAMPAIGN->"campaign_id";case PARTNER->"partner_id";case LISTING->"listing_id";};
        String versionColumn=switch(type){case PRESALE_CAMPAIGN->"campaign_version";case PARTNER->"partner_version";case LISTING->"listing_version";};
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_photo_revision p JOIN "+audit+" a ON a."+targetColumn+"=? AND a."+versionColumn+"=p.target_version AND a.actor_admin_id=p.actor_admin_id WHERE p.representative_asset_id=?",Long.class,ref.id(),id)).isEqualTo(1);
        assertCode(()->photos.replace(ref,replace(before.targetVersion(),0,List.of(new PhotoItem(id,"다른 근거")),id)),ErrorCode.BM_PHOTO_CONFLICT);
    }
    @ParameterizedTest @EnumSource(BmPhotoTarget.class) void emptyBeforeOptInIsNoopButEmptyAfterOptInCannotFallBackToLegacy(BmPhotoTarget type){
        var ref=target(type);var before=photos.get(ref);var empty=photos.replace(ref,replace(before.targetVersion(),0,List.of(),null));assertThat(empty).isEqualTo(before);
        UUID id=ready(ref);var applied=photos.replace(ref,replace(before.targetVersion(),0,List.of(new PhotoItem(id,"근거")),id));
        var removed=photos.replace(ref,replace(applied.targetVersion(),applied.photoRevision(),List.of(),null));photoProperties.setEnabled(false);
        if(type==BmPhotoTarget.PARTNER)assertThatCode(()->submit(ref,removed.targetVersion())).doesNotThrowAnyException();
        else assertCode(()->submit(ref,removed.targetVersion()),ErrorCode.BM_PHOTO_INVALID);
    }
    @Test void pendingForeignOrExpiredAssetsAreNotAccepted(){
        var ref=target(BmPhotoTarget.PRESALE_CAMPAIGN);var other=target(BmPhotoTarget.PRESALE_CAMPAIGN);UUID foreign=ready(other);
        assertCode(()->photos.replace(ref,replace(0,0,List.of(new PhotoItem(foreign,"근거")),foreign)),ErrorCode.BM_PHOTO_NOT_FOUND);
        UUID id=ready(ref);jdbc.update("UPDATE bm_photo_asset SET state='PENDING' WHERE id=?",id);
        assertCode(()->photos.replace(ref,replace(0,0,List.of(new PhotoItem(id,"근거")),id)),ErrorCode.BM_PHOTO_CONFLICT);
        jdbc.update("UPDATE bm_photo_asset SET state='READY',expires_at=? WHERE id=?",java.sql.Timestamp.from(clock.instant()),id);
        assertCode(()->photos.replace(ref,replace(0,0,List.of(new PhotoItem(id,"근거")),id)),ErrorCode.BM_PHOTO_CONFLICT);
    }
    @ParameterizedTest @EnumSource(BmPhotoTarget.class) void missingPhotoRightsCannotPassExistingSubmissionApi(BmPhotoTarget type){
        var ref=target(type);UUID id=ready(ref);var applied=photos.replace(ref,replace(0,0,List.of(new PhotoItem(id,null)),id));
        assertCode(()->submit(ref,applied.targetVersion()),ErrorCode.BM_PHOTO_INVALID);assertThat(state(ref)).isEqualTo("DRAFT");
    }
    @Test void orderingCoverRemovalAndReplayReturnCurrentStateWithoutDuplicateRevisions(){
        var ref=target(BmPhotoTarget.PRESALE_CAMPAIGN);UUID a=ready(ref),b=ready(ref);
        var firstRequest=replace(0,0,List.of(new PhotoItem(a,"a 근거"),new PhotoItem(b,"b 근거")),a);
        var first=photos.replace(ref,firstRequest);
        var second=photos.replace(ref,replace(first.targetVersion(),1,List.of(new PhotoItem(b,"b 근거"),new PhotoItem(a,"a 근거")),b));
        assertThat(second.items().stream().map(i->i.assetId()).toList()).containsExactly(b,a);assertThat(second.representativeAssetId()).isEqualTo(b);
        var same=photos.replace(ref,replace(second.targetVersion(),2,List.of(new PhotoItem(b,"b 근거"),new PhotoItem(a,"a 근거")),b));assertThat(same).isEqualTo(second);
        assertThat(photos.replace(ref,firstRequest)).isEqualTo(second);
        var removed=photos.replace(ref,replace(second.targetVersion(),2,List.of(new PhotoItem(a,"a 근거")),a));assertThat(removed.photoRevision()).isEqualTo(3);assertThat(removed.items()).hasSize(1);
    }
    @Test void auditFailureRollsBackBothTargetAndPhotoRevision(){
        var ref=target(BmPhotoTarget.PRESALE_CAMPAIGN);approve(ref);var before=photos.get(ref);UUID id=ready(ref);
        jdbc.execute("CREATE FUNCTION fail_photo_test_audit() RETURNS TRIGGER LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'isolated audit failure'; END; $$");
        jdbc.execute("CREATE TRIGGER photo_test_audit BEFORE INSERT ON presale_campaign_audit FOR EACH ROW WHEN (NEW.campaign_id="+ref.id()+") EXECUTE FUNCTION fail_photo_test_audit()");
        try{assertThatThrownBy(()->photos.replace(ref,replace(before.targetVersion(),0,List.of(new PhotoItem(id,"근거")),id))).isInstanceOf(RuntimeException.class);}
        finally{jdbc.execute("DROP TRIGGER photo_test_audit ON presale_campaign_audit");jdbc.execute("DROP FUNCTION fail_photo_test_audit()");}
        assertThat(photos.get(ref).targetVersion()).isEqualTo(before.targetVersion());assertThat(photos.get(ref).photoRevision()).isZero();assertThat(state(ref)).isEqualTo("APPROVED");
    }
    @Test void reviewAndPhotoReplacementSerializeAndOnlyOneOldVersionCanSucceed() throws Exception {
        var ref=target(BmPhotoTarget.PRESALE_CAMPAIGN);UUID first=ready(ref);var applied=photos.replace(ref,replace(0,0,List.of(new PhotoItem(first,"근거")),first));
        var pending=campaigns.changeStatus(ref.id(),new CampaignStatusRequest(applied.targetVersion(),CampaignStatus.PENDING_REVIEW,"제출"));UUID second=ready(ref);
        var gate=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        try{
            var a=executor.submit(()->race(gate,()->photos.replace(ref,replace(pending.version(),1,List.of(new PhotoItem(second,"근거")),second))));
            var b=executor.submit(()->race(gate,()->campaigns.review(ref.id(),new CampaignReviewRequest(pending.version(),pending.revision(),CampaignReviewRequest.Decision.APPROVE,new CampaignReviewRequest.Checks(true,true,true,true),List.of("근거"),"검수"))));
            gate.countDown();assertThat(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder("OK","CONFLICT");
            authenticate();if(state(ref).equals("APPROVED"))assertThat(photos.get(ref).representativeAssetId()).isEqualTo(first);else assertThat(state(ref)).isEqualTo("DRAFT");
        }finally{executor.shutdownNow();}
    }
    String race(CountDownLatch gate,Runnable action)throws Exception{authenticate();try{gate.await();action.run();return "OK";}catch(BusinessException e){if(e.getErrorCode().getStatus().value()==409)return "CONFLICT";throw e;}finally{SecurityContextHolder.clearContext();}}
    static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,ErrorCode code){assertThatThrownBy(action).isInstanceOf(BusinessException.class).satisfies(e->assertThat(((BusinessException)e).getErrorCode()).isEqualTo(code));}
}
