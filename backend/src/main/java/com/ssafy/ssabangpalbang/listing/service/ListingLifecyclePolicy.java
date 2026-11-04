package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.ListingLifecycle;
import java.time.Instant;
import java.util.*;

/** Clock-driven eligibility; no arbitrary recurrence, renewal or background mutation. */
public final class ListingLifecyclePolicy {
    private ListingLifecyclePolicy(){}
    public static List<String> blockers(ListingLifecycle value,Instant now) {
        var l=normalized(value);var reasons=new ArrayList<String>();
        if(l.state()==ListingLifecycle.State.COMPLETED)return List.of("LISTING_COMPLETED");
        if(l.state()==ListingLifecycle.State.EXPIRED||ended(l.expiresAt(),now))reasons.add("LISTING_EXPIRED");
        if(l.confirmationPending()||l.state()==ListingLifecycle.State.NEEDS_CONFIRMATION||ended(l.confirmationDueAt(),now))reasons.add("LISTING_CONFIRMATION_REQUIRED");
        return List.copyOf(reasons);
    }
    public static String effectiveState(ListingStatus status,Instant deletedAt,ListingLifecycle lifecycle,Instant now) {
        if(deletedAt!=null)return "DELETED";var reasons=blockers(lifecycle,now);
        if(reasons.contains("LISTING_COMPLETED"))return "COMPLETED";
        if(reasons.contains("LISTING_EXPIRED"))return "EXPIRED";
        if(reasons.contains("LISTING_CONFIRMATION_REQUIRED"))return "NEEDS_CONFIRMATION";
        return status.name();
    }
    public static Instant validUntil(Instant officeUntil,ListingLifecycle value) {
        var l=normalized(value);Instant end=officeUntil;
        for(var deadline:new Instant[]{l.confirmationDueAt(),l.expiresAt()})if(deadline!=null&&(end==null||deadline.isBefore(end)))end=deadline;
        return end;
    }
    public static ListingLifecycle normalized(ListingLifecycle value){return value==null?ListingLifecycle.empty():value;}
    private static boolean ended(Instant end,Instant now){return end!=null&&!now.isBefore(end);}
}
