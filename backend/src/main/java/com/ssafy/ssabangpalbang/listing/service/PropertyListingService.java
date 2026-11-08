package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
import com.ssafy.ssabangpalbang.broker.repository.BrokerOfficeRepository;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.domain.*;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service @RequiredArgsConstructor @Transactional
@org.springframework.context.annotation.Import({com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoReviewGuard.class,com.ssafy.ssabangpalbang.bmphoto.repository.BmPhotoRepository.class})
public class PropertyListingService {
    private final AdminBmAccessService access;
    private final BusinessPartnerRepository businesses;
    private final BrokerOfficeRepository offices;
    private final PropertyListingRepository listings;
    private final PropertyListingAuditRepository audits;
    private final Clock clock;
    private final com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoReviewGuard photoReview;
    public record CreateResult(ListingResponse response,boolean alreadyCreated) {}
    private record CreatePayload(Long officeId,String sourceReference,ListingDetails details) {}

    public CreateResult create(ListingRequests.Create r) {
        Long actor=access.requireActiveBmAdmin();
        if(r==null||r.clientRequestId()==null||r.officeId()==null||r.officeId()<=0)ListingValidation.invalid();
        ListingValidation.text(r.sourceReference(),100);ListingValidation.details(r.details(),now(),false);
        String fingerprint=ListingFingerprint.of(new CreatePayload(r.officeId(),r.sourceReference(),r.details()));
        Long existing=listings.findRequest(actor,r.clientRequestId()).orElse(null);
        lockOffice(existing==null?r.officeId():listings.findOfficeId(existing).orElseThrow(()->error(ErrorCode.LISTING_NOT_FOUND)));
        existing=listings.findRequest(actor,r.clientRequestId()).orElse(null);
        if(existing!=null) {
            var p=listings.lock(existing).orElseThrow(()->error(ErrorCode.LISTING_NOT_FOUND));
            if(!fingerprint.equals(p.getRequestFingerprint()))throw error(ErrorCode.LISTING_REQUEST_CONFLICT);
            if(p.getDeletedAt()!=null)throw error(ErrorCode.LISTING_DELETED);
            return new CreateResult(response(row(existing)),true);
        }
        var context=context(r.officeId(),r.details().apartmentId());requireManaged(context);
        if(listings.existsByOfficeIdAndSourceReference(r.officeId(),r.sourceReference()))throw error(ErrorCode.LISTING_DUPLICATE_REFERENCE);
        Instant now=now();var p=listings.saveAndFlush(PropertyListing.draft(r,actor,fingerprint,now));
        audit(p,actor,"CREATE",null,"매물 초안 생성",null,context,now);
        return new CreateResult(response(row(p.getId())),false);
    }
    public ListingResponse get(Long id) {
        access.requireActiveBmAdmin();var r=row(id);if(r.getDeletedAt()!=null)throw error(ErrorCode.LISTING_NOT_FOUND);return response(r);
    }
    public java.util.List<com.ssafy.ssabangpalbang.listing.repository.PropertyListingRepository.ApartmentOption> searchApartments(String keyword) {
        access.requireActiveBmAdmin();
        String escaped=keyword==null?"":keyword.strip().replace("!","!!").replace("%","!%").replace("_","!_");
        return listings.searchApartmentOptions("%"+escaped+"%",org.springframework.data.domain.PageRequest.of(0,20));
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public ListingResponse.Page<ListingResponse> list(Long officeId,Long apartmentId,ListingContent.TradeType type,ListingStatus status,int page,int size) {
        return list(officeId,apartmentId,type,status,false,page,size);
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public ListingResponse.Page<ListingResponse> list(Long officeId,Long apartmentId,ListingContent.TradeType type,ListingStatus status,boolean includeDeleted,int page,int size) {
        access.requireActiveBmAdmin();
        // REQUIRED may join an existing transaction: never silently lose the snapshot guarantee.
        Integer isolation=TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if(isolation==null||isolation<TransactionDefinition.ISOLATION_REPEATABLE_READ)
            throw new IllegalTransactionStateException("Listing pagination requires REPEATABLE_READ or stronger isolation");
        if(officeId!=null&&officeId<=0||apartmentId!=null&&apartmentId<=0)ListingValidation.invalid();
        var ids=listings.pageIds(officeId,apartmentId,type,status,includeDeleted,paging(page,size));
        // ID/count/detail share this transaction's snapshot; authorization row locks stay held throughout.
        Map<Long,ListingRow> rows=ids.isEmpty()?Map.of():listings.rows(ids.getContent()).stream().collect(Collectors.toMap(ListingRow::getId,Function.identity()));
        var items=ids.getContent().stream().map(rows::get).filter(Objects::nonNull).filter(r->includeDeleted||r.getDeletedAt()==null).map(this::response).toList();
        return new ListingResponse.Page<>(items,page,size,ids.getTotalElements(),ids.hasNext());
    }
    public ListingResponse update(Long id,ListingRequests.Update r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)ListingValidation.invalid();
        ListingValidation.details(r.details(),now(),false);ListingValidation.text(r.reason(),500);
        var p=lock(id,r.version());var context=context(p.getOfficeId(),r.details().apartmentId());requireManaged(context);
        var previous=p.getStatus();Instant now=now();p.edit(r.details(),actor,now);listings.flush();
        audit(p,actor,"UPDATE",previous,r.reason(),null,context,now);return response(row(id));
    }
    public ListingResponse changeStatus(Long id,ListingRequests.Status r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)ListingValidation.invalid();ListingValidation.text(r.reason(),500);
        var p=lock(id,r.version());var previous=p.getStatus();if(!previous.canTransitionTo(r.status()))throw error(ErrorCode.LISTING_STATUS_INVALID);
        var context=context(p.getOfficeId(),p.getApartmentId());
        if(r.status()==ListingStatus.PENDING_REVIEW){requireLifecycleReady(p);photoReview.requireReady(com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.LISTING,id);requireReady(context);ListingValidation.details(p.details(),now(),true);}
        Instant now=now();p.status(r.status(),actor,now);listings.flush();audit(p,actor,"STATUS",previous,r.reason(),null,context,now);return response(row(id));
    }
    public ListingResponse review(Long id,ListingRequests.Review r) {
        Long actor=access.requireActiveBmAdmin();ListingValidation.review(r);var p=lock(id,r.version());
        var context=context(p.getOfficeId(),p.getApartmentId());var apartment=ListingReadinessService.identity(context);
        if(!Objects.equals(r.businessVersion(),context.getBusinessVersion())||!Objects.equals(r.officeVersion(),context.getOfficeVersion())
                ||!Objects.equals(r.apartmentFingerprint(),apartment.fingerprint()))throw error(ErrorCode.LISTING_VERSION_CONFLICT);
        if(p.getStatus()!=ListingStatus.PENDING_REVIEW)throw error(ErrorCode.LISTING_STATUS_INVALID);
        if(r.decision()==ListingRequests.Decision.APPROVE){requireLifecycleReady(p);photoReview.requireReady(com.ssafy.ssabangpalbang.bmphoto.domain.BmPhotoTarget.LISTING,id);requireReady(context);ListingValidation.details(p.details(),now(),true);}
        var previous=p.getStatus();Instant now=now();p.review(r,apartment,actor,now);listings.flush();
        audit(p,actor,"REVIEW",previous,r.reason(),r,context,now);return response(row(id));
    }
    public void delete(Long id,ListingRequests.Delete r) {
        Long actor=access.requireActiveBmAdmin();if(r==null)ListingValidation.invalid();ListingValidation.text(r.reason(),500);
        var p=lock(id,r.version());var context=context(p.getOfficeId(),p.getApartmentId());Instant now=now();
        p.delete(actor,now);listings.flush();audit(p,actor,"DELETE",p.getStatus(),r.reason(),null,context,now);
    }
    public ListingResponse lifecycle(Long id,ListingRequests.Lifecycle r) {
        Long actor=access.requireActiveBmAdmin();ListingValidation.lifecycle(r,now());
        var action=r.action();var p=lock(id,r.version(),action==ListingLifecycle.Action.RESTORE);var context=context(p.getOfficeId(),p.getApartmentId());
        var old=ListingLifecyclePolicy.normalized(p.getLifecycle());var previous=p.getStatus();Instant now=now();
        var state=old.state();boolean confirmationPending=old.confirmationPending();
        Instant due=old.confirmationDueAt(),end=old.expiresAt(),confirmed=old.lastConfirmedAt();String evidence=old.evidenceReference();
        boolean terminal=state==ListingLifecycle.State.COMPLETED||state==ListingLifecycle.State.EXPIRED;
        if(terminal&&action!=ListingLifecycle.Action.RESTORE)throw error(ErrorCode.LISTING_STATUS_INVALID);
        switch(action) {
            case SET_DEADLINES -> {
                if(p.getStatus()==ListingStatus.SUSPENDED||state!=ListingLifecycle.State.AVAILABLE)throw error(ErrorCode.LISTING_STATUS_INVALID);
                var newDue=r.confirmationDueAt()==null?due:r.confirmationDueAt();var newEnd=r.expiresAt()==null?end:r.expiresAt();
                if(Objects.equals(due,newDue)&&Objects.equals(end,newEnd))throw error(ErrorCode.LISTING_STATUS_INVALID);
                due=newDue;end=newEnd;p.resetReview(actor,now);
            }
            case REQUEST_CONFIRMATION -> {
                if(state==ListingLifecycle.State.NEEDS_CONFIRMATION)throw error(ErrorCode.LISTING_STATUS_INVALID);
                state=ListingLifecycle.State.NEEDS_CONFIRMATION;confirmationPending=true;due=r.confirmationDueAt();p.resetReview(actor,now);
            }
            case RECONFIRM -> {
                requireManaged(context);
                end=r.expiresAt()==null?end:r.expiresAt();if(end!=null&&!end.isAfter(now))ListingValidation.invalid();
                if(p.getContent().confirmedOn()!=null&&r.confirmedOn().isBefore(p.getContent().confirmedOn()))ListingValidation.invalid();
                var details=new ListingDetails(p.getApartmentId(),p.getContent().withConfirmedOn(r.confirmedOn()));
                ListingValidation.details(details,now,false);p.edit(details,actor,now);
                state=ListingLifecycle.State.AVAILABLE;confirmationPending=false;due=r.confirmationDueAt();confirmed=now;evidence=r.evidenceReference();
            }
            case COMPLETE -> {state=ListingLifecycle.State.COMPLETED;evidence=r.evidenceReference();p.status(ListingStatus.SUSPENDED,actor,now);}
            case EXPIRE -> {state=ListingLifecycle.State.EXPIRED;p.status(ListingStatus.SUSPENDED,actor,now);}
            case SUSPEND -> {
                if(!previous.canTransitionTo(ListingStatus.SUSPENDED))throw error(ErrorCode.LISTING_STATUS_INVALID);
                p.status(ListingStatus.SUSPENDED,actor,now);
            }
            case RESTORE -> {
                if(p.getDeletedAt()==null&&previous!=ListingStatus.SUSPENDED&&!terminal)throw error(ErrorCode.LISTING_STATUS_INVALID);
                requireManaged(context);state=confirmationPending?ListingLifecycle.State.NEEDS_CONFIRMATION:ListingLifecycle.State.AVAILABLE;
                evidence=r.evidenceReference();p.restore(actor,now);
            }
        }
        p.lifecycle(new ListingLifecycle(state,due,end,confirmed,evidence,action,confirmationPending),actor,now);listings.flush();
        // Existing action CHECK/index are immutable. The exact operation is in snapshot.lifecycle.lastAction.
        audit(p,actor,action==ListingLifecycle.Action.RECONFIRM?"UPDATE":"STATUS",previous,r.reason(),null,context,now);
        return response(row(id));
    }
    public ListingResponse.Page<ListingResponse.Audit> audits(Long id,int page,int size) {
        access.requireActiveBmAdmin();exists(id);var p=audits.findByListingId(id,paging(page,size));
        return new ListingResponse.Page<>(p.getContent().stream().map(PropertyListingAudit::response).toList(),page,size,p.getTotalElements(),p.hasNext());
    }
    public ListingResponse.Revision revision(Long id,Long revision) {
        access.requireActiveBmAdmin();exists(id);if(revision==null||revision<1)ListingValidation.invalid();
        return audits.revision(id,revision).orElseThrow(()->error(ErrorCode.LISTING_REVISION_NOT_FOUND)).revision();
    }
    private void exists(Long id) {if(id==null||id<=0||!listings.existsById(id))throw error(ErrorCode.LISTING_NOT_FOUND);}
    private ListingRow row(Long id) {if(id==null||id<=0)throw error(ErrorCode.LISTING_NOT_FOUND);return listings.row(id).orElseThrow(()->error(ErrorCode.LISTING_NOT_FOUND));}
    private PropertyListing lock(Long id,Long version) {
        return lock(id,version,false);
    }
    private PropertyListing lock(Long id,Long version,boolean includeDeleted) {
        if(version==null||version<0)ListingValidation.invalid();
        if(id==null||id<=0)throw error(ErrorCode.LISTING_NOT_FOUND);
        lockOffice(listings.findOfficeId(id).orElseThrow(()->error(ErrorCode.LISTING_NOT_FOUND)));
        var p=listings.lock(id).orElseThrow(()->error(ErrorCode.LISTING_NOT_FOUND));var current=row(id);
        if(current.getDeletedAt()!=null&&!includeDeleted)throw error(ErrorCode.LISTING_NOT_FOUND);
        if(!Objects.equals(current.getVersion(),version)||!Objects.equals(p.getVersion(),current.getVersion()))throw error(ErrorCode.LISTING_VERSION_CONFLICT);
        return p;
    }
    private void lockOffice(Long officeId) {
        Long businessId=offices.findBusinessId(officeId).orElseThrow(()->error(ErrorCode.LISTING_OFFICE_INELIGIBLE));
        // Global ordering is admin -> BM grant -> business -> office -> listing.
        businesses.findByIdForUpdate(businessId).orElseThrow(()->error(ErrorCode.LISTING_OFFICE_INELIGIBLE));
        offices.lock(officeId).orElseThrow(()->error(ErrorCode.LISTING_OFFICE_INELIGIBLE));
    }
    private ListingContextRow context(Long officeId,Long apartmentId) {
        // Ineligible master data may still be suspended/deleted/audited; only create/edit mapping requires eligibility.
        return listings.context(officeId,apartmentId).orElseThrow(()->error(ErrorCode.LISTING_APARTMENT_INELIGIBLE));
    }
    private void requireManaged(ListingContextRow r) {
        if(!ListingReadinessService.managed(r))throw error(ErrorCode.LISTING_OFFICE_INELIGIBLE);
        if(!ListingReadinessService.apartmentEligible(r))throw error(ErrorCode.LISTING_APARTMENT_INELIGIBLE);
    }
    private void requireReady(ListingContextRow r) {
        requireManaged(r);if(!ListingReadinessService.contextBlockers(r,now()).isEmpty())throw error(ErrorCode.LISTING_OFFICE_INELIGIBLE);
    }
    private void requireLifecycleReady(PropertyListing p) {
        if(!ListingLifecyclePolicy.blockers(p.getLifecycle(),now()).isEmpty())throw error(ErrorCode.LISTING_STATUS_INVALID);
    }
    private void audit(PropertyListing p,Long actor,String action,ListingStatus previous,String reason,ListingRequests.Review review,ListingContextRow c,Instant now) {
        var snapshot=new ListingSnapshot(p.getOfficeId(),p.getSourceReference(),p.details(),ListingReadinessService.identity(c),p.getApproval(),c.getBusinessVersion(),c.getOfficeVersion(),p.getLifecycle());
        audits.saveAndFlush(PropertyListingAudit.record(p,actor,action,previous,reason,review,snapshot,now));
    }
    private ListingResponse response(ListingRow r) {
        return new ListingResponse(r.getId(),r.getOfficeId(),r.getBusinessId(),r.getSourceReference(),new ListingDetails(r.getApartmentId(),r.getContent()),
                r.getStatus(),r.getVersion(),r.getDetailsRevision(),r.getApproval()==null?null:r.getApproval().detailsRevision(),ListingReadinessService.identity(r),
                r.getBusinessVersion(),r.getOfficeVersion(),r.getCreatedByAdminId(),r.getUpdatedByAdminId(),r.getCreatedAt(),r.getUpdatedAt(),
                ListingReadinessService.evaluate(r,now()),"ASKING",false,false,ListingLifecyclePolicy.normalized(r.getLifecycle()),
                ListingLifecyclePolicy.effectiveState(r.getStatus(),r.getDeletedAt(),r.getLifecycle(),now()),r.getDeletedAt());
    }
    private PageRequest paging(int page,int size) {if(page<0||size<1||size>100||(long)page*size>Integer.MAX_VALUE)ListingValidation.invalid();return PageRequest.of(page,size,Sort.by("id").descending());}
    private Instant now() {return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static BusinessException error(ErrorCode c) {return new BusinessException(c);}
}
