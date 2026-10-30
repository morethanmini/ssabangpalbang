package com.ssafy.ssabangpalbang.listing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage;
import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer.SanitizedImage;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.controller.ListingFeedController;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.Bean;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.*;
import java.util.function.Consumer;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers @ActiveProfiles("listing-test")
@SpringBootTest(classes={ListingTestSupport.Application.class,ListingPublicationPostgresTest.Photos.class},properties={
        "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","ssabangpalbang.advertising.listing.delivery-enabled=true"})
class ListingPublicationPostgresTest extends ListingTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @Autowired ListingAppService app;
    @Autowired ObjectMapper mapper;
    @Autowired FakePhotos storage;
    MockMvc mvc;
    static final byte[] PNG=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Y9Zl1sAAAAASUVORK5CYII=");
    @BeforeEach void publicHttp(){
        storage.bytes=PNG.clone();storage.hook=null;storage.key=null;
        mvc=MockMvcBuilders.standaloneSetup(new ListingFeedController(app)).setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new org.springframework.http.converter.ByteArrayHttpMessageConverter(),new MappingJackson2HttpMessageConverter(mapper)).build();
    }
    @AfterEach void photosCleanup(){
        // This class owns a disposable PG container. Never run this against application databases.
        jdbc.execute("TRUNCATE bm_photo_collection CASCADE");storage.hook=null;
    }
    ListingFeedQuery query(Long before,Integer size){return new ListingFeedQuery("DETAIL",apartmentId,null,null,null,null,null,null,null,null,null,null,null,null,null,before,size);}
    @Test void excludedCandidateStillAdvancesKeysetAndCannotLeakOtherApartments(){
        var low=approved();var high=approved();
        jdbc.update("UPDATE property_listing SET content=jsonb_set(content,'{confirmedOn}','\"2099-01-01\"'::jsonb) WHERE id=?",high.listingId());
        var first=app.feed(query(null,1));assertThat(first.items()).isEmpty();assertThat(first.hasMore()).isTrue();assertThat(first.nextCursor()).isEqualTo(high.listingId());
        var second=app.feed(query(first.nextCursor(),1));assertThat(second.items()).extracting(PublicListingItem::listingId).containsExactly(low.listingId());
        assertThat(second.hasMore()).isFalse();assertThat(second.nextCursor()).isNull();
    }
    @Test void currentBusinessAndOfficeVersionsRevokePreviouslyApprovedRows(){
        var l=approved();assertThat(app.detail(l.listingId()).item().listingId()).isEqualTo(l.listingId());
        jdbc.update("UPDATE broker_office SET row_version=row_version+1 WHERE id=?",officeId);
        assertMissing(()->app.detail(l.listingId()));assertThat(app.feed(query(null,20)).items()).isEmpty();
    }
    @Test void currentBusinessSuspensionRevokesDetailWithoutChangingListing(){
        var l=approved();jdbc.update("UPDATE business_account SET status='SUSPENDED' WHERE id=?",businessId);
        assertMissing(()->app.detail(l.listingId()));assertThat(app.feed(query(null,20)).items()).isEmpty();
    }
    @Test void legacyMaterialReferencesAreNotPublicPhotoUrls(){
        var l=approved();var detail=app.detail(l.listingId());assertThat(detail.photos()).isEmpty();
        assertThat(mapper.valueToTree(detail).toString()).doesNotContain("private-","sourceEvidence","publicContact","businessId","officeId");
    }
    @Test void managedPhotosUseOnlyVerifiedContentRouteAndCurrentBytes()throws Exception{
        var l=approved();UUID asset=seed(l,"private-photo-rights");
        var detail=app.detail(l.listingId());assertThat(detail.photoRevision()).isEqualTo(1);assertThat(detail.representativePhotoId()).isEqualTo(asset);
        assertThat(detail.photos()).hasSize(1);String path="/api/v1/advertising/listings/"+l.listingId()+"/photos/"+asset+"/content";
        assertThat(detail.photos().get(0).contentPath()).isEqualTo(path);
        assertThat(mapper.valueToTree(detail).toString()).doesNotContain("bm-images/","private-","safeKey","originalKey","rightsEvidence","uploadUrl");
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentType("image/png"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(PNG));
    }
    @Test void managedMissingRightsFailsClosedInsteadOfLegacyFallback(){
        var l=approved();seed(l,null);assertMissing(()->app.detail(l.listingId()));assertThat(app.feed(query(null,20)).items()).isEmpty();
    }
    @Test void deletedSafeCopyAndWrongListingAssetAreUnavailable()throws Exception{
        var l=approved();UUID asset=seed(l,"rights");var other=approved();
        mvc.perform(get(path(other.listingId(),asset))).andExpect(status().isNotFound());
        jdbc.update("UPDATE bm_photo_asset SET safe_deleted_at=now() WHERE id=?",asset);
        mvc.perform(get(path(l.listingId(),asset))).andExpect(status().isNotFound()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void approvalRevokedDuringStorageReadNeverReturnsBytes()throws Exception{
        var l=approved();UUID asset=seed(l,"rights");
        storage.hook=()->jdbc.update("UPDATE property_listing SET status='SUSPENDED',row_version=row_version+1 WHERE id=?",l.listingId());
        mvc.perform(get(path(l.listingId(),asset))).andExpect(status().isNotFound()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void officeVerificationExpiresDuringStorageReadNeverReturnsBytes()throws Exception{
        var l=approved();UUID asset=seed(l,"rights");
        storage.hook=()->jdbc.update("UPDATE broker_office SET status='EXPIRED' WHERE id=?",officeId);
        mvc.perform(get(path(l.listingId(),asset))).andExpect(status().isNotFound());
    }
    @Test void sameAssetNewManifestDuringReadIsNotReturnedAsOldVersion()throws Exception{
        var l=approved();UUID asset=seed(l,"rights");
        storage.hook=()->{
            UUID collection=jdbc.queryForObject("SELECT id FROM bm_photo_collection WHERE listing_id=?",UUID.class,l.listingId());
            jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,2,?,?,?,1,'new manifest',now())",collection,asset,adminId,l.version()+1);
            jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id,rights_evidence) VALUES(?,2,0,?,'rights')",collection,asset);
            jdbc.update("UPDATE bm_photo_collection SET current_revision=2 WHERE id=?",collection);
        };
        mvc.perform(get(path(l.listingId(),asset))).andExpect(status().isNotFound());
    }
    @Test void sameLengthCorruptBytesAreRejectedByHash()throws Exception{
        var l=approved();UUID asset=seed(l,"rights");storage.bytes=PNG.clone();storage.bytes[8]^=1;
        mvc.perform(get(path(l.listingId(),asset))).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("BM_PHOTO_UNAVAILABLE"));
    }
    @Test void incompleteManagedCollectionNeverProducesSuccessfulDetail(){
        var l=approved();UUID asset=seed(l,"rights");jdbc.update("UPDATE bm_photo_asset SET state='FAILED' WHERE id=?",asset);
        assertMissing(()->app.detail(l.listingId()));
    }
    private UUID seed(ListingResponse l,String rights){
        UUID collection=UUID.randomUUID(),asset=UUID.randomUUID();String key="bm-images/test/"+asset;storage.key=key;
        jdbc.update("INSERT INTO bm_photo_collection(id,listing_id,created_at) VALUES(?,?,?)",collection,l.listingId(),Timestamp.from(NOW));
        jdbc.update("""
                INSERT INTO bm_photo_asset(id,collection_id,uploader_admin_id,state,original_name,content_type,size_bytes,created_at,expires_at,
                safe_key,safe_content_type,safe_size_bytes,sha256,width,height) VALUES(?,?,?,'READY','private-original.png','image/png',?,?,?,?,'image/png',?,?,1,1)
                """,asset,collection,adminId,PNG.length,Timestamp.from(NOW),Timestamp.from(NOW.plusSeconds(86400)),key,PNG.length,sha(PNG));
        jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,1,?,?,?,?,?,?)",
                collection,asset,adminId,l.version(),l.detailsRevision(),"private-review",Timestamp.from(NOW));
        jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id,rights_evidence) VALUES(?,1,0,?,?)",collection,asset,rights);
        jdbc.update("UPDATE bm_photo_collection SET current_revision=1,managed=true WHERE id=?",collection);return asset;
    }
    private String path(long id,UUID asset){return "/api/v1/advertising/listings/"+id+"/photos/"+asset+"/content";}
    private static String sha(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new AssertionError(e);}}
    private static void assertMissing(org.assertj.core.api.ThrowableAssert.ThrowingCallable action){
        assertThatThrownBy(action).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.LISTING_NOT_FOUND);
    }
    @TestConfiguration static class Photos {@Bean FakePhotos photoStorage(){return new FakePhotos();}}
    static class FakePhotos implements BmPhotoStorage {
        byte[] bytes;Runnable hook;String key;
        public byte[] read(VerifiedObject object,long limit){
            if(!Objects.equals(key,object.key())||!"image/png".equals(object.contentType())||object.sizeBytes()!=PNG.length||limit<PNG.length)throw new AssertionError("Unexpected safe-object request");
            var action=hook;hook=null;if(action!=null)action.run();return bytes.clone();
        }
        public PreparedUpload prepare(String type,long size){throw new AssertionError("Public read must not prepare uploads");}
        public VerifiedObject verify(String key,String type,long size){throw new AssertionError("Public read must not verify raw uploads");}
        public VerifiedObject store(SanitizedImage image,Consumer<PreparedUpload> reserve){throw new AssertionError("Public read must not store");}
        public void delete(String key){throw new AssertionError("Public read must not delete");}
    }
}
