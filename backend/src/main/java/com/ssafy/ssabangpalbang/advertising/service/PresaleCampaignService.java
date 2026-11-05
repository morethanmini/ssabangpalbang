package com.ssafy.ssabangpalbang.advertising.service;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.advertising.domain.*;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import com.ssafy.ssabangpalbang.advertising.dto.response.*;
import com.ssafy.ssabangpalbang.advertising.repository.*;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service @RequiredArgsConstructor @Transactional
@org.springframework.context.annotation.Import({com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoReviewGuard.class,com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository.class})
public class PresaleCampaignService {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final AdminBmAccessService access;
    private final BusinessPartnerRepository businesses;
    private final PresaleCampaignRepository campaigns;
    private final CampaignRevisionRepository revisions;
    private final CampaignAuditLogRepository audits;
    private final Clock clock;
    private final PresaleBillingGuard billing;
    private final com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoReviewGuard photoReview;

    public CreateResult create(CampaignCreateRequest request) {
        Long actor=access.requireActiveBmAdmin();
        if(request==null || request.clientRequestId()==null || request.businessId()==null || request.businessId()<=0) invalid();
        CampaignValidation.validateDraft(request.details());
        String fingerprint=CampaignFingerprint.of(request.businessId(),request.details());
        var identity=campaigns.findIdentityByCreatedByAdminIdAndClientRequestId(actor,request.clientRequestId()).orElse(null);
        if(identity!=null) {
            lockBusiness(identity.getBusinessId());
            var existing=campaigns.findForUpdate(identity.getId()).orElseThrow(()->new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND));
            if(!fingerprint.equals(existing.getRequestFingerprint())) throw new BusinessException(ErrorCode.CAMPAIGN_REQUEST_CONFLICT);
            if(existing.getDeletedAt()!=null) throw new BusinessException(ErrorCode.CAMPAIGN_DELETED);
            return new CreateResult(response(existing),true);
        }
        var business=lockBusiness(request.businessId());
        if(!managedAdvertiser(business)) throw new BusinessException(ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE);
        Instant now=now();
        var c=campaigns.saveAndFlush(PresaleCampaign.draft(business.getId(),actor,request.clientRequestId(),fingerprint,now));
        revisions.saveAndFlush(CampaignRevision.snapshot(c,request.details(),actor,now));
        audit(c,actor,"CREATE_CAMPAIGN",null,"캠페인 초안 생성",null,now);
        return new CreateResult(response(c),false);
    }
    public CampaignResponse get(Long id) {
        access.requireActiveBmAdmin();
        return response(campaigns.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(()->new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND)));
    }
    public CampaignListResponse list(int page,int size) {
        access.requireActiveBmAdmin();
        if(page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) invalid();
        var result=campaigns.findByDeletedAtIsNull(PageRequest.of(page,size,Sort.by("id").descending()));
        return new CampaignListResponse(result.stream().map(this::response).toList(),page,size,result.getTotalElements(),result.hasNext());
    }
    /** 삭제된 캠페인의 이력도 관리자에게 돌려준다. */
    public CampaignAuditListResponse audits(Long id,int page,int size) {
        access.requireActiveBmAdmin();
        if(page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) invalid();
        if(!campaigns.existsById(id)) throw new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND);
        var result=audits.findByCampaignId(id,PageRequest.of(page,size,Sort.by("id").descending()));
        return new CampaignAuditListResponse(result.stream().map(a->new CampaignAuditResponse(a.getId(),a.getActorAdminId(),a.getAction(),
                a.getFromStatus(),a.getToStatus(),a.getRevision(),a.getCampaignVersion(),
                a.getReviewDetails()==null?null:a.getReviewDetails().decision(),a.getReason(),
                a.getCreatedAt().atZone(SEOUL).toOffsetDateTime())).toList(),page,size,result.getTotalElements(),result.hasNext());
    }
    public CampaignResponse update(Long id,CampaignUpdateRequest request) {
        Long actor=access.requireActiveBmAdmin();
        if(request==null) invalid();
        validateReason(request.reason()); CampaignValidation.validateDraft(request.details());
        var c=lockVersion(id,request.version());
        var previous=c.getStatus(); Instant now=now();
        c.edit(actor,now);
        campaigns.saveAndFlush(c);
        revisions.saveAndFlush(CampaignRevision.snapshot(c,request.details(),actor,now));
        audit(c,actor,"UPDATE_CAMPAIGN",previous,request.reason(),null,now);
        return response(c);
    }
    public CampaignResponse changeStatus(Long id,CampaignStatusRequest request) {
        Long actor=access.requireActiveBmAdmin();
        if(request==null || request.status()==null) invalid();
        validateReason(request.reason());
        var c=lockVersion(id,request.version());
        Instant now=now();
        if(request.status()==CampaignStatus.PENDING_REVIEW) validateSubmission(c,now);
        var previous=c.getStatus();c.changeStatus(request.status(),actor,now);
        campaigns.saveAndFlush(c);
        audit(c,actor,"CHANGE_STATUS",previous,request.reason(),null,now);
        return response(c);
    }
    public CampaignResponse review(Long id,CampaignReviewRequest request) {
        Long actor=access.requireActiveBmAdmin();
        validateReview(request);
        var c=lockVersion(id,request.version());
        if(!Objects.equals(c.getCurrentRevision(),request.revision())) throw new BusinessException(ErrorCode.CAMPAIGN_REVISION_CONFLICT);
        if(c.getStatus()!=CampaignStatus.PENDING_REVIEW) throw new BusinessException(ErrorCode.CAMPAIGN_STATUS_INVALID);
        Instant now=now();var previous=c.getStatus();
        if(request.decision()==CampaignReviewRequest.Decision.APPROVE) {
            validateSubmission(c,now);c.approve(request.revision(),actor,now);
        } else c.changeStatus(CampaignStatus.DRAFT,actor,now);
        campaigns.saveAndFlush(c);
        audit(c,actor,"REVIEW_CAMPAIGN",previous,request.reason(),request,now);
        return response(c);
    }
    public void delete(Long id,CampaignDeleteRequest request) {
        Long actor=access.requireActiveBmAdmin();
        if(request==null) invalid();
        validateReason(request.reason());
        var c=lockVersion(id,request.version());Instant now=now();var previous=c.getStatus();
        c.softDelete(actor,now);campaigns.saveAndFlush(c);
        audit(c,actor,"DELETE_CAMPAIGN",previous,request.reason(),null,now);
    }
    private PresaleCampaign lockVersion(Long id,Long version) {
        if(id==null || id<=0 || version==null || version<0) invalid();
        // Project just the FK, not the entity: avoid a stale managed snapshot while waiting for the business lock.
        Long businessId=campaigns.findBusinessId(id).orElseThrow(()->new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND));
        lockBusiness(businessId);
        var c=campaigns.findForUpdate(id).orElseThrow(()->new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND));
        if(c.getDeletedAt()!=null) throw new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND);
        if(!c.getVersion().equals(version)) throw new BusinessException(ErrorCode.CAMPAIGN_VERSION_CONFLICT);
        return c;
    }
    private BusinessPartner lockBusiness(Long id) {
        return businesses.findByIdForUpdate(id).orElseThrow(()->new BusinessException(ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE));
    }
    private void validateSubmission(PresaleCampaign c,Instant now) {
        photoReview.requireReady(com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.PRESALE_CAMPAIGN,c.getId());
        var business=businesses.findById(c.getBusinessId()).orElse(null);
        if(!activeAdvertiser(business)) throw new BusinessException(ErrorCode.CAMPAIGN_BUSINESS_INELIGIBLE);
        CampaignValidation.validateSubmission(details(c),now);
        if(!PresaleBillingGuard.publishable(billing.publicationStatus(c.getBusinessId(),c.getId(),details(c),now)))
            throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);
    }
    private CampaignDetails details(PresaleCampaign c) {
        return revisions.findByCampaignIdAndRevision(c.getId(),c.getCurrentRevision())
                .orElseThrow(()->new IllegalStateException("Campaign revision missing")).getDetails();
    }
    private CampaignResponse response(PresaleCampaign c) {
        var d=details(c);
        var b=businesses.findById(c.getBusinessId()).orElse(null);
        var eligibility=CampaignEligibility.evaluate(c,d,activeAdvertiser(b),now());
        String money=billing.publicationStatus(c.getBusinessId(),c.getId(),d,now());
        if(!PresaleBillingGuard.publishable(money)) {
            var blockers=new java.util.ArrayList<>(eligibility.blockers());blockers.add("BILLING_"+money);
            eligibility=new CampaignEligibility(false,false,c.getStatus()==CampaignStatus.APPROVED?"BLOCKED":eligibility.phase(),java.util.List.copyOf(blockers));
        }
        return new CampaignResponse(c.getId(),c.getBusinessId(),d,c.getCurrentRevision(),c.getApprovedRevision(),c.getVersion(),
                c.getStatus(),eligibility,false,
                c.getCreatedByAdminId(),c.getUpdatedByAdminId(),c.hasLegacyActorHistory(),c.getCreatedAt().atZone(SEOUL).toOffsetDateTime(),
                c.getUpdatedAt().atZone(SEOUL).toOffsetDateTime());
    }
    private boolean managedAdvertiser(BusinessPartner b) {
        return b!=null && b.getDeletedAt()==null && b.getProfile()!=null && b.getProfile().getBusinessName()!=null
                && b.getProfile().getBusinessType()==BusinessType.DEVELOPER_ADVERTISER;
    }
    private boolean activeAdvertiser(BusinessPartner b) { return managedAdvertiser(b) && b.getStatus()==BusinessStatus.ACTIVE; }
    private void audit(PresaleCampaign c,Long actor,String action,CampaignStatus previous,String reason,
                       CampaignReviewRequest review,Instant now) {
        audits.saveAndFlush(CampaignAuditLog.record(c,actor,action,previous,reason,review,now));
    }
    private void validateReview(CampaignReviewRequest r) {
        if(r==null || r.revision()==null || r.revision()<1 || r.decision()==null || r.checks()==null
                || r.checks().contract()==null || r.checks().rights()==null || r.checks().source()==null || r.checks().claims()==null
                || r.evidenceReferences()==null || r.evidenceReferences().isEmpty() || r.evidenceReferences().size()>20) invalid();
        validateReason(r.reason());
        for(String reference:r.evidenceReferences()) validateReason(reference);
        if(r.decision()==CampaignReviewRequest.Decision.APPROVE && !r.checks().allConfirmed()) invalid();
    }
    private void validateReason(String value) {
        if(value==null || value.isBlank() || value.length()>500 || value.codePoints().anyMatch(c->c<32 || c==127)) invalid();
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private static void invalid() { throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE); }
    public record CreateResult(CampaignResponse response,boolean alreadyCreated) {}
}
