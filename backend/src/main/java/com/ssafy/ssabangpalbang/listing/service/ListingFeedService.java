package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service @RequiredArgsConstructor
public class ListingFeedService {
    private final ApartmentRepository apartments;
    private final Clock clock;

    @Transactional(readOnly=true)
    public ListingFeedResponse disabled(ListingFeedQuery query) {
        if(query==null)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        var context=query.normalize();
        if("DETAIL".equals(context.placement())) {
            var apartment=apartments.findListingFeedDistrict(context.apartmentId())
                    .orElseThrow(()->new BusinessException(ErrorCode.APARTMENT_NOT_FOUND));
            if(apartment.getDistrictCode()==null||!ListingValidation.DISTRICTS.contains(apartment.getDistrictCode()))
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        // No listing, favorite, business, admin-evidence or advertising policy lookup in this phase.
        return new ListingFeedResponse("DISABLED",false,clock.instant().truncatedTo(ChronoUnit.MICROS),context,
                List.of(),null,false,new ListingFeedResponse.Policy(null,null));
    }
}
