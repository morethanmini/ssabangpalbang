package com.ssafy.ssabangpalbang.listing.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Server-only, opt-in release gate. Neither requests nor review approval can enable delivery. */
@Component
public class ListingDeliveryProperties {
    private final boolean enabled;
    public ListingDeliveryProperties(@Value("${ssabangpalbang.advertising.listing.delivery-enabled:false}") boolean enabled){this.enabled=enabled;}
    public boolean enabled(){return enabled;}
}
