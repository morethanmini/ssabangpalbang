package com.ssafy.ssabangpalbang.bmphoto;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget;
import com.ssafy.ssabangpalbang.bmphoto.dto.BmPhotoRequests.*;
import com.ssafy.ssabangpalbang.bmphoto.gateway.*;
import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer;
import com.ssafy.ssabangpalbang.bmphoto.integration.BmPhotoTargetAdapter;
import com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository;
import com.ssafy.ssabangpalbang.bmphoto.service.*;
import com.ssafy.ssabangpalbang.global.error.*;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("postgres") @Testcontainers
class BmPhotoUploadServiceTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:16-alpine");
    static org.springframework.jdbc.datasource.DriverManagerDataSource ds;
    static JdbcTemplate jdbc;
    final TargetRef target=new TargetRef(BmPhotoTarget.PRESALE_CAMPAIGN,1);
    AtomicLong actor;AtomicBoolean revoked;AtomicBoolean targetDeleted;BmPhotoRepository repository;FakeStorage storage;BmPhotoUploadService uploads;
    BmPhotoCleanupService cleanup;BmPhotoTransactions transactions;MutableClock clock;
    @BeforeAll static void schema() throws Exception {
        ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());jdbc=new JdbcTemplate(ds);
        for(String table:List.of("admin_account","presale_campaign","partner_profile","property_listing")) {
            jdbc.execute("CREATE TABLE "+table+"(id BIGINT PRIMARY KEY)");jdbc.update("INSERT INTO "+table+" VALUES(1),(2)");
        }
        try(var connection=ds.getConnection()) {
            for(String file:List.of("V76__add_bm_ad_photos.sql","V77__add_bm_photo_cleanup_intent.sql"))
                connection.createStatement().execute(new ClassPathResource("db/migration/"+file).getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        }
    }
    @BeforeEach void setup() {
        jdbc.execute("TRUNCATE bm_photo_cleanup_intent,bm_photo_operation,bm_photo_revision_item,bm_photo_revision,bm_photo_asset,bm_photo_collection CASCADE");
        actor=new AtomicLong(1);revoked=new AtomicBoolean(false);targetDeleted=new AtomicBoolean(false);clock=new MutableClock();storage=new FakeStorage(clock);
        var access=mock(AdminBmAccessService.class);
        when(access.requireActiveBmAdmin()).thenAnswer(invocation->{if(revoked.get())throw new BusinessException(ErrorCode.ADMIN_ACCESS_DENIED);return actor.get();});
        BmPhotoTargetAdapter adapter=new BmPhotoTargetAdapter() {
            public boolean supports(BmPhotoTarget type){return true;}
            public TargetStamp lock(TargetRef ref,Long expected,boolean editable){if(targetDeleted.get())throw new BusinessException(ErrorCode.BM_PHOTO_NOT_FOUND);return new TargetStamp(0,1);}
            public TargetStamp markPhotosChanged(TargetRef ref,TargetStamp stamp,UUID collection,long revision,long admin,String reason){throw new AssertionError("upload must not edit the target");}
        };
        var mapper=JsonMapper.builder().addModule(new JavaTimeModule()).build();
        repository=new BmPhotoRepository(jdbc,mapper);
        transactions=new BmPhotoTransactions(new TransactionTemplate(new DataSourceTransactionManager(ds)),access,List.of(adapter),repository,clock);
        var props=new BmPhotoGatewayProperties();props.setEnabled(true);
        uploads=new BmPhotoUploadService(transactions,repository,storage,new BmPhotoImageSanitizer(),clock,props);
        cleanup=new BmPhotoCleanupService(transactions,repository,storage,clock);
    }
    @Test void prepareCompleteAndRetryKeepOneImmutableDisplayCopy() throws Exception {
        byte[] image=png();var request=new Prepare(UUID.randomUUID(),"test.png","image/png",image.length);
        var prepared=uploads.prepare(target,request);var replay=uploads.prepare(target,request);
        assertThat(replay.assetId()).isEqualTo(prepared.assetId());
        storage.put(prepared.uploadUrl(),image);
        var complete=new Complete(UUID.randomUUID());var result=uploads.complete(target,prepared.assetId(),complete);
        assertThat(result.state()).isEqualTo("READY");
        assertThat(uploads.complete(target,prepared.assetId(),complete)).isEqualTo(result);
        byte[] before=uploads.content(target,prepared.assetId()).bytes();
        storage.put(prepared.uploadUrl(),new byte[]{1,2,3});
        assertThat(uploads.content(target,prepared.assetId()).bytes()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bm_photo_asset",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bm_photo_revision",Long.class)).isZero();
        assertThat(result.toString()).doesNotContain("bm-images/","signature=");
    }
    @Test void differentBodyForPrepareRequestDoesNotAllocateAnotherAsset() throws Exception {
        var id=UUID.randomUUID();byte[] image=png();uploads.prepare(target,new Prepare(id,"a.png","image/png",image.length));
        assertCode(()->uploads.prepare(target,new Prepare(id,"b.png","image/png",image.length)),ErrorCode.BM_PHOTO_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bm_photo_asset",Long.class)).isEqualTo(1);
    }
    @Test void anotherAdminCannotCompleteOrCancelPendingUpload() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);actor.set(2);
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_NOT_FOUND);
        assertCode(()->uploads.cancel(target,prepared.assetId()),ErrorCode.BM_PHOTO_NOT_FOUND);
        assertThat(state(prepared.assetId())).isEqualTo("PENDING");
    }
    @Test void revocationDuringStorageIoCannotPublishReadyAsset() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        storage.afterStore=()->revoked.set(true);
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.ADMIN_ACCESS_DENIED);
        assertThat(state(prepared.assetId())).isNotEqualTo("READY");
        revoked.set(false);clock.advance(Duration.ofHours(25));cleanup.runOnce(clock.instant(),50);
        assertThat(storage.objects).isEmpty();
    }
    @Test void cancellationDuringStorageIoIsNotResurrectedByLateCompletion() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        storage.afterStore=()->uploads.cancel(target,prepared.assetId());
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_CONFLICT);
        assertThat(state(prepared.assetId())).isEqualTo("CANCELLED");
        clock.advance(Duration.ofHours(25));cleanup.runOnce(clock.instant(),50);assertThat(storage.objects).isEmpty();
    }
    @Test void transientStorageFailureCanRetryWithoutPretendingSuccess() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        storage.failReads=true;
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_UNAVAILABLE);
        assertThat(state(prepared.assetId())).isNotEqualTo("READY");storage.failReads=false;
        assertThat(uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())).state()).isEqualTo("READY");
    }
    @Test void targetDeletedDuringIoCannotBecomeReady() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        storage.afterStore=()->targetDeleted.set(true);
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_NOT_FOUND);
        assertThat(state(prepared.assetId())).isNotEqualTo("READY");
    }
    @Test void lostStoreResponseStillLeavesRecoverableCleanupIntent() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        storage.afterStore=()->{throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);};
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_UNAVAILABLE);
        assertThat(state(prepared.assetId())).isNotEqualTo("READY");clock.advance(Duration.ofHours(25));
        assertThat(cleanup.runOnce(clock.instant(),50).failed()).isZero();assertThat(storage.objects).isEmpty();
    }
    @Test void secondCompletionDuringActiveLeaseCannotTakeOver() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        AtomicBoolean first=new AtomicBoolean(true);
        storage.afterStore=()->{if(first.getAndSet(false))assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_CONFLICT);};
        assertThat(uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())).state()).isEqualTo("READY");
        assertThat(uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())).state()).isEqualTo("READY");
    }
    @Test void cleanupRetriesFailedDeletesAndPreservesReferencedDisplayCopies() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID()));
        UUID collection=jdbc.queryForObject("SELECT collection_id FROM bm_photo_asset WHERE id=?",UUID.class,prepared.assetId());
        jdbc.update("INSERT INTO bm_photo_revision(collection_id,revision,representative_asset_id,actor_admin_id,target_version,details_revision,reason,created_at) VALUES(?,1,?,1,1,2,'보존',now())",collection,prepared.assetId());
        jdbc.update("INSERT INTO bm_photo_revision_item(collection_id,revision,position,asset_id,rights_evidence) VALUES(?,1,0,?,'근거')",collection,prepared.assetId());
        byte[] before=uploads.content(target,prepared.assetId()).bytes();clock.advance(Duration.ofHours(25));storage.failDeletes=true;
        var failed=cleanup.runOnce(clock.instant(),50);assertThat(failed.failed()).isGreaterThan(0);
        storage.failDeletes=false;cleanup.runOnce(clock.instant(),50);
        assertThat(uploads.content(target,prepared.assetId()).bytes()).isEqualTo(before);
        assertThat(state(prepared.assetId())).isEqualTo("READY");
    }
    @Test void wrongSizeBytesExpireWithoutBlockingLaterCleanupCandidates() throws Exception {
        byte[] image=png();
        var bad=uploads.prepare(target,new Prepare(UUID.randomUUID(),"bad.png","image/png",image.length));
        storage.put(bad.uploadUrl(),new byte[]{1,2,3});
        assertCode(()->uploads.complete(target,bad.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_UNAVAILABLE);
        clock.advance(Duration.ofSeconds(1));
        var next=uploads.prepare(target,new Prepare(UUID.randomUUID(),"next.png","image/png",image.length));storage.put(next.uploadUrl(),image);
        clock.advance(Duration.ofHours(25));
        assertThat(cleanup.runOnce(clock.instant(),1).failed()).isZero();
        assertThat(jdbc.queryForObject("SELECT raw_deleted_at IS NOT NULL FROM bm_photo_asset WHERE id=?",Boolean.class,bad.assetId())).isTrue();
        assertThat(cleanup.runOnce(clock.instant(),1).failed()).isZero();
        assertThat(storage.objects).isEmpty();
        assertThat(cleanup.runOnce(clock.instant(),1).processed()).isZero();
    }
    @Test void cleanupDeletesTemporaryBytesButDoesNotMarkAnUnknownFinalKeyDeleted() throws Exception {
        byte[] image=png();var prepared=uploads.prepare(target,new Prepare(UUID.randomUUID(),"a.png","image/png",image.length));storage.put(prepared.uploadUrl(),image);
        storage.afterStore=()->{storage.failVerifies=true;throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);};
        assertCode(()->uploads.complete(target,prepared.assetId(),new Complete(UUID.randomUUID())),ErrorCode.BM_PHOTO_UNAVAILABLE);
        clock.advance(Duration.ofHours(25));assertThat(cleanup.runOnce(clock.instant(),50).failed()).isGreaterThan(0);
        assertThat(storage.objects.keySet()).noneMatch(key->key.startsWith("bm-images/tmp/"));
        assertThat(jdbc.queryForObject("SELECT final_deleted_at IS NULL FROM bm_photo_cleanup_intent WHERE asset_id=?",Boolean.class,prepared.assetId())).isTrue();
        storage.failVerifies=false;assertThat(cleanup.runOnce(clock.instant(),50).failed()).isZero();assertThat(storage.objects).isEmpty();
    }
    String state(UUID id){return jdbc.queryForObject("SELECT state FROM bm_photo_asset WHERE id=?",String.class,id);}
    static byte[] png() throws IOException {var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(32,16,BufferedImage.TYPE_INT_RGB),"png",out);return out.toByteArray();}
    static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class).satisfies(e->assertThat(((BusinessException)e).getErrorCode()).isEqualTo(code));
    }
    static final class MutableClock extends Clock {
        Instant value=Instant.parse("2026-10-27T04:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return value;}
        void advance(Duration duration){value=value.plus(duration);}
    }
    static final class FakeStorage extends BmPhotoStorageFixture {FakeStorage(Clock clock){super(clock);}}
}
