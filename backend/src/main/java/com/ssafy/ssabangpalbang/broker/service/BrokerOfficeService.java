package com.ssafy.ssabangpalbang.broker.service;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.broker.domain.*;
import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.broker.repository.*;
import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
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

@Service @RequiredArgsConstructor @Transactional
public class BrokerOfficeService {
    private static final JsonMapper CANONICAL=JsonMapper.builder().enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private final AdminBmAccessService access;
    private final BusinessPartnerRepository businesses;
    private final BrokerOfficeRepository offices;
    private final BrokerOfficeAuditRepository audits;
    private final Clock clock;
    public record CreateResult(BrokerOfficeResponse response,boolean alreadyCreated) {}

    public CreateResult create(BrokerRequests.Create r) {
        Long actor=access.requireActiveBmAdmin();
        if(r==null||r.clientRequestId()==null||r.businessId()==null||r.businessId()<=0)BrokerValidation.invalid();
        BrokerValidation.details(r.details());String fingerprint=fingerprint(r);
        // A scalar lookup never leaves a stale managed office before the business lock.
        Long existing=offices.findRequest(actor,r.clientRequestId()).orElse(null);
        Long businessId=existing==null?r.businessId():offices.findBusinessId(existing).orElseThrow(()->error(ErrorCode.BROKER_NOT_FOUND));
        var b=lockBusiness(businessId);
        existing=offices.findRequest(actor,r.clientRequestId()).orElse(null);
        if(existing!=null) {
            var o=offices.lock(existing).orElseThrow(()->error(ErrorCode.BROKER_NOT_FOUND));
            if(!fingerprint.equals(o.getRequestFingerprint()))throw error(ErrorCode.BROKER_REQUEST_CONFLICT);
            if(o.getDeletedAt()!=null)throw error(ErrorCode.BROKER_DELETED);
            return new CreateResult(response(o,b),true);
        }
        if(!BrokerReadinessService.managedBroker(b))throw error(ErrorCode.BROKER_BUSINESS_INELIGIBLE);
        if(offices.existsByBusinessId(b.getId()))throw error(ErrorCode.BROKER_ALREADY_EXISTS);
        Instant now=now();var o=offices.saveAndFlush(BrokerOffice.draft(b.getId(),actor,r.clientRequestId(),fingerprint,r.details(),now));
        audit(o,actor,"CREATE",null,"사무소 초안 생성",null,now);
        return new CreateResult(response(o,b),false);
    }
    public BrokerOfficeResponse get(Long id) {
        access.requireActiveBmAdmin();var o=offices.findView(id).orElseThrow(()->error(ErrorCode.BROKER_NOT_FOUND));
        notDeleted(o);return response(o,o.getBusiness());
    }
    public BrokerOfficeResponse.Page<BrokerOfficeResponse> list(int page,int size) {
        access.requireActiveBmAdmin();var p=offices.findByDeletedAtIsNull(paging(page,size));
        return new BrokerOfficeResponse.Page<>(p.getContent().stream().map(o->response(o,o.getBusiness())).toList(),page,size,p.getTotalElements(),p.hasNext());
    }
    public BrokerOfficeResponse update(Long id,BrokerRequests.Update r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)BrokerValidation.invalid();
        BrokerValidation.details(r.details());BrokerValidation.text(r.reason(),500);
        var locked=lock(id,r.version());var o=locked.office();var previous=o.getStatus();Instant now=now();
        o.edit(r.details(),actor,now);offices.flush();audit(o,actor,"UPDATE",previous,r.reason(),null,now);return response(o,locked.business());
    }
    public BrokerOfficeResponse changeStatus(Long id,BrokerRequests.Status r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)BrokerValidation.invalid();BrokerValidation.text(r.reason(),500);
        var locked=lock(id,r.version());var o=locked.office();var previous=o.getStatus();
        if(!previous.canTransitionTo(r.status()))throw error(ErrorCode.BROKER_STATUS_INVALID);
        if(r.status()==BrokerStatus.PENDING_REVIEW)requireActive(locked.business());
        Instant now=now();o.status(r.status(),actor,now);offices.flush();audit(o,actor,"STATUS",previous,r.reason(),null,now);return response(o,locked.business());
    }
    public BrokerOfficeResponse review(Long id,BrokerRequests.Review r) {
        Long actor=access.requireActiveBmAdmin();BrokerValidation.review(r,now());
        var locked=lock(id,r.version());var o=locked.office();var b=locked.business();
        if(!Objects.equals(b.getVersion(),r.businessVersion()))throw error(ErrorCode.BROKER_VERSION_CONFLICT);
        if(o.getStatus()!=BrokerStatus.PENDING_REVIEW)throw error(ErrorCode.BROKER_STATUS_INVALID);
        if(r.decision()==BrokerRequests.Decision.CONFIRM)requireActive(b);
        Instant now=now();var previous=o.getStatus();o.review(r,actor,now);offices.flush();
        audit(o,actor,"REVIEW",previous,r.reason(),r,now);return response(o,b);
    }
    public void delete(Long id,BrokerRequests.Delete r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)BrokerValidation.invalid();BrokerValidation.text(r.reason(),500);
        var o=lock(id,r.version()).office();Instant now=now();o.delete(actor,now);offices.flush();audit(o,actor,"DELETE",o.getStatus(),r.reason(),null,now);
    }
    public BrokerOfficeResponse.Page<BrokerOfficeResponse.Audit> audits(Long id,int page,int size) {
        access.requireActiveBmAdmin();if(!offices.existsById(id))throw error(ErrorCode.BROKER_NOT_FOUND);
        var p=audits.findByOfficeId(id,paging(page,size));return new BrokerOfficeResponse.Page<>(p.getContent().stream().map(BrokerOfficeAudit::response).toList(),page,size,p.getTotalElements(),p.hasNext());
    }
    private record Locked(BrokerOffice office,BusinessPartner business) {}
    private Locked lock(Long id,Long version) {
        if(version==null||version<0)BrokerValidation.invalid();
        var b=lockBusiness(offices.findBusinessId(id).orElseThrow(()->error(ErrorCode.BROKER_NOT_FOUND)));
        var o=offices.lock(id).orElseThrow(()->error(ErrorCode.BROKER_NOT_FOUND));notDeleted(o);
        if(!Objects.equals(o.getVersion(),version))throw error(ErrorCode.BROKER_VERSION_CONFLICT);return new Locked(o,b);
    }
    private BusinessPartner lockBusiness(Long id) {return businesses.findByIdForUpdate(id).orElseThrow(()->error(ErrorCode.BROKER_BUSINESS_INELIGIBLE));}
    private void requireActive(BusinessPartner b) {if(!BrokerReadinessService.managedBroker(b)||!b.isDisplayEligible())throw error(ErrorCode.BROKER_BUSINESS_INELIGIBLE);}
    private void notDeleted(BrokerOffice o) {if(o.getDeletedAt()!=null)throw error(ErrorCode.BROKER_NOT_FOUND);}
    private void audit(BrokerOffice o,Long actor,String action,BrokerStatus previous,String reason,BrokerRequests.Review r,Instant now) {
        audits.saveAndFlush(BrokerOfficeAudit.record(o,actor,action,previous,reason,r,now));
    }
    private BrokerOfficeResponse response(BrokerOffice o,BusinessPartner b) {
        return new BrokerOfficeResponse(o.getId(),o.getBusinessId(),o.getDetails(),o.getStatus(),o.getVersion(),o.getVerification(),
                o.getCreatedByAdminId(),o.getUpdatedByAdminId(),o.getCreatedAt(),o.getUpdatedAt(),BrokerReadinessService.evaluate(o,b,now()),false);
    }
    private PageRequest paging(int page,int size) {
        if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)BrokerValidation.invalid();
        return PageRequest.of(page,size,Sort.by("id").descending());
    }
    private Instant now() {return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static BusinessException error(ErrorCode c) {return new BusinessException(c);}
    private static String fingerprint(BrokerRequests.Create r) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((r.businessId()+":"+CANONICAL.writeValueAsString(r.details())).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e) {throw new IllegalStateException("Broker fingerprint failed",e);}
    }
}
