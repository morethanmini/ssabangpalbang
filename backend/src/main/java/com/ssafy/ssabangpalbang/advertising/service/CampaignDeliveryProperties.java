package com.ssafy.ssabangpalbang.advertising.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Server-only release gate. Never enabled by a request or by administrator approval alone. */
@Component
public class CampaignDeliveryProperties {
    private final boolean enabled;
    public CampaignDeliveryProperties(@Value("${ssabangpalbang.advertising.presale.delivery-enabled:false}") boolean enabled){this.enabled=enabled;}
    public boolean enabled(){return enabled;}
}
