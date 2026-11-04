package com.ssafy.ssabangpalbang.listing.dto;

import java.time.Instant;

/** Internal operating facts, separate from moderation approval and supplied asking-price content. */
public record ListingLifecycle(State state,Instant confirmationDueAt,Instant expiresAt,Instant lastConfirmedAt,
        String evidenceReference,Action lastAction,boolean confirmationPending) {
    public enum State {AVAILABLE,NEEDS_CONFIRMATION,COMPLETED,EXPIRED}
    public enum Action {SET_DEADLINES,REQUEST_CONFIRMATION,RECONFIRM,COMPLETE,EXPIRE,SUSPEND,RESTORE}
    public ListingLifecycle {
        if(state==null)state=State.AVAILABLE;
        if(state==State.NEEDS_CONFIRMATION)confirmationPending=true;
    }
    public static ListingLifecycle empty(){return new ListingLifecycle(State.AVAILABLE,null,null,null,null,null,false);}
}
