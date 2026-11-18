package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.repository.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Scalar projections are re-read in an independent snapshot, not from an admin entity cache. */
@Component
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
public class ListingPublicationReader {
    private final PropertyListingRepository listings;
    private final ApartmentRepository apartments;
    private final ListingPublicPhotos photos;
    private final Clock clock;
    public ListingPublicationReader(PropertyListingRepository listings,ApartmentRepository apartments,ListingPublicPhotos photos,Clock clock){this.listings=listings;this.apartments=apartments;this.photos=photos;this.clock=clock;}
    private record Candidate(ListingRow row,ListingPublicPhotos.Manifest manifest){}
    public record PhotoTicket(long listingId,long version,long businessVersion,long officeVersion,long detailsRevision,
                              long photoRevision,ListingPublicPhotos.Asset asset){}

    public ListingFeedResponse feed(ListingFeedQuery query,ListingFeedContext context){
        requireApartment(context.apartmentId());Instant now=now();int size=query.size()==null?20:query.size();
        var scanned=listings.publicIds(context.apartmentId(),query.beforeId(),PageRequest.of(0,size+1));
        boolean more=scanned.size()>size;var page=more?scanned.subList(0,size):scanned;
        Map<Long,ListingRow> rows=page.isEmpty()?Map.of():listings.rows(page).stream().collect(Collectors.toMap(ListingRow::getId,Function.identity()));
        var items=page.stream().map(rows::get).filter(Objects::nonNull).filter(r->matchesSafe(r,context.filters()))
                .map(r->candidate(r,now)).filter(Objects::nonNull).map(c->item(c.row())).toList();
        return new ListingFeedResponse("LIVE",true,now,context,items,more?page.get(page.size()-1):null,more,new ListingFeedResponse.Policy(null,null));
    }
    public PublicListingDetail detail(long id){
        Instant now=now();var c=required(id,now);var m=c.manifest();
        return new PublicListingDetail(now,item(c.row()),m.revision(),m.cover(),m.assets().stream().map(a->a.publicView(id)).toList());
    }
    public PhotoTicket photo(long id,UUID assetId){
        var c=required(id,now());var r=c.row();var m=c.manifest();
        var asset=m.assets().stream().filter(a->a.id().equals(assetId)).findFirst().orElseThrow(()->new BusinessException(ErrorCode.LISTING_NOT_FOUND));
        return new PhotoTicket(id,r.getVersion(),r.getBusinessVersion(),r.getOfficeVersion(),r.getDetailsRevision(),m.revision(),asset);
    }
    private Candidate required(long id,Instant now){
        var r=listings.row(id).orElseThrow(()->new BusinessException(ErrorCode.LISTING_NOT_FOUND));
        var c=candidate(r,now);if(c==null)throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);return c;
    }
    private Candidate candidate(ListingRow r,Instant now){if(!ready(r,now))return null;var m=photos.read(r.getId());return m==null?null:new Candidate(r,m);}
    private boolean ready(ListingRow r,Instant now){
        if(!ListingReadinessService.evaluate(r,now).candidateEligible()||r.getApartmentName()==null||r.getApartmentName().isBlank()
                ||r.getOfficeDetails()==null||r.getOfficeDetails().officeName()==null||r.getOfficeDetails().officeName().isBlank())return false;
        try{ListingValidation.details(new ListingDetails(r.getApartmentId(),r.getContent()),now,true);return true;}
        catch(BusinessException e){return false;}
    }
    private PublicListingItem item(ListingRow r){
        var c=r.getContent();var p=c.price();
        return new PublicListingItem(r.getId(),r.getApartmentId(),r.getApartmentName(),c.title(),r.getOfficeDetails().officeName(),"ASKING",c.tradeType().name(),
                new PublicListingItem.Price(number(p.saleWon()),number(p.depositWon()),number(p.monthlyRentWon())),number(c.exclusiveArea()),c.floorDescription(),c.moveInDescription(),
                c.confirmedOn(),r.getDetailsRevision(),"APPROVED",true,ListingLifecyclePolicy.validUntil(r.getOfficeVerification().validUntil(),r.getLifecycle()));
    }
    private static boolean matchesSafe(ListingRow r,ListingFeedContext.Filters f){
        if(r.getContent()==null||r.getContent().tradeType()==null||r.getContent().price()==null)return false;
        var c=r.getContent();var p=c.price();return(f.tradeType()==null||c.tradeType().name().equals(f.tradeType()))
                &&range(p.saleWon(),f.minSaleWon(),f.maxSaleWon())&&range(p.depositWon(),f.minDepositWon(),f.maxDepositWon())
                &&range(p.monthlyRentWon(),f.minMonthlyRentWon(),f.maxMonthlyRentWon())&&range(c.exclusiveArea(),f.minAreaM2(),f.maxAreaM2());
    }
    private static boolean range(BigDecimal value,String min,String max){
        if(min==null&&max==null)return true;return value!=null&&(min==null||value.compareTo(new BigDecimal(min))>=0)&&(max==null||value.compareTo(new BigDecimal(max))<=0);
    }
    private static String number(BigDecimal n){return n==null?null:n.toPlainString();}
    private void requireApartment(long id){
        var a=apartments.findListingFeedDistrict(id).orElseThrow(()->new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
        if(a.getDistrictCode()==null||!ListingValidation.DISTRICTS.contains(a.getDistrictCode()))throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
}
