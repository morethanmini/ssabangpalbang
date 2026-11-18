package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.dto.*;
import com.ssafy.ssabangpalbang.business.dto.request.*;
import com.ssafy.ssabangpalbang.global.error.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@org.springframework.test.context.ActiveProfiles("campaign-test")
@SpringBootTest(classes=CampaignServiceTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:campaign_service;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
class PresaleCampaignServiceTest extends CampaignServiceTestSupport {
    @Test void createReplayReturnsCurrentRevisionWithoutRestoringOriginal() {
        var req=request();
        var first=service.create(req);
        assertThat(first.alreadyCreated()).isFalse();
        assertThat(first.response().status()).isEqualTo(CampaignStatus.DRAFT);
        assertThat(first.response().externalDisplayEnabled()).isFalse();
        var changed=CampaignFixtures.details(b->b.title="현재 제목");
        service.update(first.response().campaignId(),new CampaignUpdateRequest(0L,changed,"소재 수정"));
        var replay=service.create(req);
        assertThat(replay.alreadyCreated()).isTrue();
        assertThat(replay.response().details().title()).isEqualTo("현재 제목");
        assertThat(replay.response().revision()).isEqualTo(2);
        assertThat(replay.response().version()).isEqualTo(1);
        assertThat(audits(first.response().campaignId())).isEqualTo(2);
    }
    @Test void requestConflictIncludesBusinessAndDetails() {
        var req=request();
        var id=service.create(req).response().campaignId();
        conflict(()->service.create(new CampaignCreateRequest(req.clientRequestId(),businessId,
                CampaignFixtures.details(b->b.title="다른 제목"))),ErrorCode.CAMPAIGN_REQUEST_CONFLICT);
        long other=newBusiness(BusinessType.DEVELOPER_ADVERTISER);
        conflict(()->service.create(new CampaignCreateRequest(req.clientRequestId(),other,req.details())),
                ErrorCode.CAMPAIGN_REQUEST_CONFLICT);
        assertThat(audits(id)).isEqualTo(1);
    }
    @Test void approveRequiresCurrentRevisionAndEditingInvalidatesApproval() {
        var c=pending();
        conflict(()->service.review(c.campaignId(),new CampaignReviewRequest(c.version(),99,
                CampaignReviewRequest.Decision.APPROVE,review(c).checks(),List.of("proof"),"확인")),
                ErrorCode.CAMPAIGN_REVISION_CONFLICT);
        var approved=service.review(c.campaignId(),review(c));
        assertThat(approved.status()).isEqualTo(CampaignStatus.APPROVED);
        assertThat(approved.approvedRevision()).isEqualTo(1);
        assertThat(approved.eligibility().phase()).isEqualTo("SCHEDULED");
        var edited=service.update(c.campaignId(),new CampaignUpdateRequest(approved.version(),
                CampaignFixtures.details(b->b.title="새 소재"),"자료 변경"));
        assertThat(edited.status()).isEqualTo(CampaignStatus.DRAFT);
        assertThat(edited.approvedRevision()).isNull();
        assertThat(edited.revision()).isEqualTo(2);
        conflict(()->service.update(c.campaignId(),new CampaignUpdateRequest(approved.version(),
                CampaignFixtures.complete(),"오래된 화면")),ErrorCode.CAMPAIGN_VERSION_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_revision WHERE campaign_id=?",Long.class,c.campaignId()))
                .isEqualTo(2);
        assertThat(service.get(c.campaignId()).externalDisplayEnabled()).isFalse();
    }
    @Test void deletedItemsAreHiddenButReplayConflictsWithoutResurrection() {
        var req=request();
        var c=service.create(req).response();
        service.delete(c.campaignId(),new CampaignDeleteRequest(c.version(),"계약 취소"));
        conflict(()->service.get(c.campaignId()),ErrorCode.CAMPAIGN_NOT_FOUND);
        conflict(()->service.update(c.campaignId(),new CampaignUpdateRequest(1L,req.details(),"수정")),
                ErrorCode.CAMPAIGN_NOT_FOUND);
        conflict(()->service.create(req),ErrorCode.CAMPAIGN_DELETED);
        assertThat(service.list(0,100).items()).noneMatch(item->item.campaignId().equals(c.campaignId()));
        assertThat(audits(c.campaignId())).isEqualTo(2);
    }
    @Test void onlyManagedAdvertisersMayCreateAndActiveAdvertisersMaySubmit() {
        long wrong=newBusiness(BusinessType.MOVING_PARTNER);
        conflict(()->service.create(new CampaignCreateRequest(UUID.randomUUID(),wrong,CampaignFixtures.complete())),
                ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE);
        var c=service.create(request()).response();
        conflict(()->service.changeStatus(c.campaignId(),new CampaignStatusRequest(0L,CampaignStatus.PENDING_REVIEW,"검토")),
                ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE);
        businessService.delete(businessId,new BusinessDeleteRequest(0L,"광고주 삭제"));
        conflict(()->service.create(request()),ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE);
        assertThat(service.get(c.campaignId()).eligibility().blockers()).contains("BUSINESS_INELIGIBLE");
    }
    @Test void currentBusinessStatusAndTypeAreRecheckedAfterApproval() {
        var c=pending();
        var approved=service.review(c.campaignId(),review(c));
        businessService.changeStatus(businessId,new BusinessStatusChangeRequest(2L,BusinessStatus.SUSPENDED,"계약 중지"));
        assertThat(service.get(c.campaignId()).eligibility().blockers()).contains("BUSINESS_INELIGIBLE");
        assertThat(service.list(0,100).items()).filteredOn(x->x.campaignId().equals(c.campaignId()))
                .allSatisfy(x->assertThat(x.eligibility().blockers()).contains("BUSINESS_INELIGIBLE"));
        service.changeStatus(c.campaignId(),new CampaignStatusRequest(approved.version(),CampaignStatus.SUSPENDED,"함께 중지"));
        // Even while the advertiser is paused, operators can edit/remove its campaign safely.
        var edit=service.update(c.campaignId(),new CampaignUpdateRequest(3L,CampaignFixtures.complete(),"보완"));
        assertThat(edit.status()).isEqualTo(CampaignStatus.DRAFT);
    }
    @Test void approvalRequiresAllChecksEvidenceAndCurrentActiveBusiness() {
        var c=pending();
        conflict(()->service.review(c.campaignId(),new CampaignReviewRequest(c.version(),c.revision(),
                CampaignReviewRequest.Decision.APPROVE,new CampaignReviewRequest.Checks(true,false,true,true),
                List.of("proof"),"확인")),ErrorCode.INVALID_INPUT_VALUE);
        conflict(()->service.review(c.campaignId(),new CampaignReviewRequest(c.version(),c.revision(),
                CampaignReviewRequest.Decision.APPROVE,review(c).checks(),List.of(),"확인")),ErrorCode.INVALID_INPUT_VALUE);
        businessService.update(businessId,new BusinessUpdateRequest(2L,new BusinessDetails(BusinessType.INTERIOR_PARTNER,
                "유형 변경",null,"내부","010-1111-2222",null)));
        conflict(()->service.review(c.campaignId(),review(c)),ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE);
        assertThat(audits(c.campaignId())).isEqualTo(2);
    }
    @Test void requestChangesAndSuspendRequireNewReviewBeforeApproval() {
        var c=pending();
        var draft=service.review(c.campaignId(),new CampaignReviewRequest(c.version(),c.revision(),
                CampaignReviewRequest.Decision.REQUEST_CHANGES,new CampaignReviewRequest.Checks(false,true,true,false),
                List.of("수정 근거"),"표현 보완"));
        assertThat(draft.status()).isEqualTo(CampaignStatus.DRAFT);
        conflict(()->service.changeStatus(c.campaignId(),new CampaignStatusRequest(draft.version(),CampaignStatus.APPROVED,"바로 승인")),
                ErrorCode.CAMPAIGN_STATUS_INVALID);
        var pending=service.changeStatus(c.campaignId(),new CampaignStatusRequest(draft.version(),CampaignStatus.PENDING_REVIEW,"재제출"));
        var approved=service.review(c.campaignId(),review(pending));
        var paused=service.changeStatus(c.campaignId(),new CampaignStatusRequest(approved.version(),CampaignStatus.SUSPENDED,"중지"));
        conflict(()->service.review(c.campaignId(),review(paused)),ErrorCode.CAMPAIGN_STATUS_INVALID);
        assertThat(audits(c.campaignId())).isEqualTo(6);
    }
    @Test void invalidReasonAndVersionNeverMutate() {
        var c=service.create(request()).response();
        conflict(()->service.delete(c.campaignId(),new CampaignDeleteRequest(0L," ")),ErrorCode.INVALID_INPUT_VALUE);
        conflict(()->service.update(c.campaignId(),new CampaignUpdateRequest(-1L,CampaignFixtures.complete(),"변경")),
                ErrorCode.INVALID_INPUT_VALUE);
        conflict(()->service.list(Integer.MAX_VALUE,100),ErrorCode.INVALID_INPUT_VALUE);
        conflict(()->service.get(Long.MAX_VALUE),ErrorCode.CAMPAIGN_NOT_FOUND);
        assertThat(audits(c.campaignId())).isEqualTo(1);
    }
    @Test void revokedAdminCannotReadOrWriteEvenWithVerifiedIdentity() {
        var c=service.create(request()).response();
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=?",adminId);
        conflict(()->service.get(c.campaignId()),ErrorCode.ADMIN_ACCESS_DENIED);
        conflict(()->service.create(request()),ErrorCode.ADMIN_ACCESS_DENIED);
    }
    static void conflict(Runnable action,ErrorCode expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                e->assertThat(e.getErrorCode()).isEqualTo(expected));
    }
}
