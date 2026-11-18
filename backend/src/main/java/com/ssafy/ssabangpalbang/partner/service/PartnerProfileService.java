package com.ssafy.ssabangpalbang.partner.service;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
import com.ssafy.ssabangpalbang.partner.domain.*;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.partner.repository.*;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service @RequiredArgsConstructor @Transactional
@org.springframework.context.annotation.Import({com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoReviewGuard.class,com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository.class})
public class PartnerProfileService {
    private static final JsonMapper CANONICAL=JsonMapper.builder().addModule(new JavaTimeModule()).enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private final AdminBmAccessService access;
    private final BusinessPartnerRepository businesses;
    private final PartnerProfileRepository profiles;
    private final PartnerProfileAuditRepository audits;
    private final Clock clock;
    private final com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoReviewGuard photoReview;
    public record CreateResult(PartnerProfileResponse response,boolean alreadyCreated) {}

    public CreateResult create(PartnerRequests.Create r) {
        Long actor=access.requireActiveBmAdmin();if(r==null||r.clientRequestId()==null||r.businessId()==null||r.businessId()<=0)PartnerValidation.invalid();
        PartnerValidation.details(r.details(),now());String fingerprint=fingerprint(r);
        Long existing=profiles.findRequest(actor,r.clientRequestId()).orElse(null);
        Long businessId=existing==null?r.businessId():profiles.findBusinessId(existing).orElseThrow(()->error(ErrorCode.PARTNER_NOT_FOUND));
        var b=lockBusiness(businessId);existing=profiles.findRequest(actor,r.clientRequestId()).orElse(null);
        if(existing!=null) {
            var p=profiles.lock(existing).orElseThrow(()->error(ErrorCode.PARTNER_NOT_FOUND));
            if(!fingerprint.equals(p.getRequestFingerprint()))throw error(ErrorCode.PARTNER_REQUEST_CONFLICT);
            if(p.getDeletedAt()!=null)throw error(ErrorCode.PARTNER_DELETED);return new CreateResult(response(p,b),true);
        }
        if(!PartnerReadinessService.managed(b,r.details().serviceType()))throw error(ErrorCode.PARTNER_BUSINESS_INELIGIBLE);
        if(profiles.existsByBusinessId(b.getId()))throw error(ErrorCode.PARTNER_ALREADY_EXISTS);
        Instant now=now();var p=profiles.saveAndFlush(PartnerProfile.draft(b.getId(),actor,r.clientRequestId(),fingerprint,r.details(),now));
        audit(p,actor,"CREATE",null,"제휴 프로필 초안 생성",null,now);return new CreateResult(response(p,b),false);
    }
    public PartnerProfileResponse get(Long id) {
        access.requireActiveBmAdmin();var p=profiles.findView(id).orElseThrow(()->error(ErrorCode.PARTNER_NOT_FOUND));notDeleted(p);return response(p,p.getBusiness());
    }
    public PartnerProfileResponse.Page<PartnerProfileResponse> list(BusinessType type,String regionCode,int page,int size) {
        access.requireActiveBmAdmin();PartnerValidation.filters(type,regionCode);var ids=profiles.pageIds(type,regionCode,paging(page,size));
        // Fetch the bounded ID page with its regions; never paginate a collection fetch join.
        Map<Long,PartnerProfile> found=ids.isEmpty()?Map.of():profiles.findViews(ids.getContent()).stream().collect(Collectors.toMap(PartnerProfile::getId,Function.identity()));
        var items=ids.getContent().stream().map(found::get).filter(Objects::nonNull).map(p->response(p,p.getBusiness())).toList();
        return new PartnerProfileResponse.Page<>(items,page,size,ids.getTotalElements(),ids.hasNext());
    }
    public PartnerProfileResponse update(Long id,PartnerRequests.Update r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)PartnerValidation.invalid();PartnerValidation.details(r.details(),now());PartnerValidation.text(r.reason(),500);
        var l=lock(id,r.version());if(!PartnerReadinessService.managed(l.business(),r.details().serviceType()))throw error(ErrorCode.PARTNER_BUSINESS_INELIGIBLE);
        var p=l.profile();var previous=p.getStatus();Instant now=now();p.edit(r.details(),actor,now);profiles.flush();audit(p,actor,"UPDATE",previous,r.reason(),null,now);return response(p,l.business());
    }
    public PartnerProfileResponse changeStatus(Long id,PartnerRequests.Status r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)PartnerValidation.invalid();PartnerValidation.text(r.reason(),500);
        var l=lock(id,r.version());var p=l.profile();var previous=p.getStatus();
        if(!previous.canTransitionTo(r.status()))throw error(ErrorCode.PARTNER_STATUS_INVALID);
        if(r.status()==PartnerStatus.PENDING_REVIEW) {photoReview.requireReady(com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.PARTNER,id);requireActive(l.business(),p.getServiceType());PartnerValidation.submission(p.details(),now());}
        Instant now=now();p.status(r.status(),actor,now);profiles.flush();audit(p,actor,"STATUS",previous,r.reason(),null,now);return response(p,l.business());
    }
    public PartnerProfileResponse review(Long id,PartnerRequests.Review r) {
        Long actor=access.requireActiveBmAdmin();PartnerValidation.review(r);var l=lock(id,r.version());var p=l.profile();
        if(!Objects.equals(l.business().getVersion(),r.businessVersion()))throw error(ErrorCode.PARTNER_VERSION_CONFLICT);
        if(p.getStatus()!=PartnerStatus.PENDING_REVIEW)throw error(ErrorCode.PARTNER_STATUS_INVALID);
        if(r.decision()==PartnerRequests.Decision.APPROVE) {photoReview.requireReady(com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.PARTNER,id);requireActive(l.business(),p.getServiceType());PartnerValidation.submission(p.details(),now());}
        Instant now=now();var previous=p.getStatus();p.review(r,actor,now);profiles.flush();audit(p,actor,"REVIEW",previous,r.reason(),r,now);return response(p,l.business());
    }
    public void delete(Long id,PartnerRequests.Delete r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)PartnerValidation.invalid();PartnerValidation.text(r.reason(),500);
        var p=lock(id,r.version()).profile();Instant now=now();p.delete(actor,now);profiles.flush();audit(p,actor,"DELETE",p.getStatus(),r.reason(),null,now);
    }
    public PartnerProfileResponse.Page<PartnerProfileResponse.Audit> audits(Long id,int page,int size) {
        access.requireActiveBmAdmin();if(!profiles.existsById(id))throw error(ErrorCode.PARTNER_NOT_FOUND);
        var p=audits.findByPartnerId(id,paging(page,size));return new PartnerProfileResponse.Page<>(p.getContent().stream().map(PartnerProfileAudit::response).toList(),page,size,p.getTotalElements(),p.hasNext());
    }
    private record Locked(PartnerProfile profile,BusinessPartner business) {}
    private Locked lock(Long id,Long version) {
        if(version==null||version<0)PartnerValidation.invalid();
        var b=lockBusiness(profiles.findBusinessId(id).orElseThrow(()->error(ErrorCode.PARTNER_NOT_FOUND)));
        var p=profiles.lock(id).orElseThrow(()->error(ErrorCode.PARTNER_NOT_FOUND));notDeleted(p);
        if(!Objects.equals(p.getVersion(),version))throw error(ErrorCode.PARTNER_VERSION_CONFLICT);return new Locked(p,b);
    }
    private BusinessPartner lockBusiness(Long id) {return businesses.findByIdForUpdate(id).orElseThrow(()->error(ErrorCode.PARTNER_BUSINESS_INELIGIBLE));}
    private void requireActive(BusinessPartner b,BusinessType type) {if(!PartnerReadinessService.managed(b,type)||!b.isDisplayEligible())throw error(ErrorCode.PARTNER_BUSINESS_INELIGIBLE);}
    private void notDeleted(PartnerProfile p) {if(p.getDeletedAt()!=null)throw error(ErrorCode.PARTNER_NOT_FOUND);}
    private void audit(PartnerProfile p,Long actor,String action,PartnerStatus previous,String reason,PartnerRequests.Review review,Instant now) {
        audits.saveAndFlush(PartnerProfileAudit.record(p,actor,action,previous,reason,review,now));
    }
    private PartnerProfileResponse response(PartnerProfile p,BusinessPartner b) {
        return new PartnerProfileResponse(p.getId(),p.getBusinessId(),p.details(),p.getStatus(),p.getVersion(),p.getApprovedBusinessVersion(),p.getApprovedAt(),
                p.getCreatedByAdminId(),p.getUpdatedByAdminId(),p.getCreatedAt(),p.getUpdatedAt(),PartnerReadinessService.evaluate(p,b,now()),
                new PartnerProfileResponse.ReviewSummary("NONE",0,null),false,false,false);
    }
    private PageRequest paging(int page,int size) {if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)PartnerValidation.invalid();return PageRequest.of(page,size,Sort.by("id").descending());}
    private Instant now() {return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static BusinessException error(ErrorCode c) {return new BusinessException(c);}
    private static String fingerprint(PartnerRequests.Create r) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((r.businessId()+":"+CANONICAL.writeValueAsString(r.details())).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e) {throw new IllegalStateException("Partner fingerprint failed",e);}
    }
}
