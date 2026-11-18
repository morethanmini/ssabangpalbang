package com.ssafy.ssabangpalbang.bmphoto.gateway;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import java.util.Set;

@Component @ConfigurationProperties(prefix="ssabangpalbang.bm.photos") @Getter @Setter
public class BmPhotoGatewayProperties {
    private boolean enabled=false;
    private Set<String> storageHosts=Set.of();
}
