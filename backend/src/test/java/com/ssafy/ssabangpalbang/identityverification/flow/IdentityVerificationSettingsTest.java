package com.ssafy.ssabangpalbang.identityverification.flow;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class IdentityVerificationSettingsTest {
    static final String PREFIX = "ssabangpalbang.identity-verification.";
    static final String STORE = "store-00000000-0000-4000-8000-000000000001";
    static final String CHANNEL = "channel-key-00000000-0000-4000-8000-000000000002";
    static IdentityVerificationSettings bind(Map<String,Object> values) {
        var properties = new HashMap<String,Object>(); values.forEach((k,v) -> properties.put(PREFIX + k,v));
        return new Binder(new MapConfigurationPropertySource(properties))
                .bindOrCreate(PREFIX.substring(0,PREFIX.length()-1), Bindable.of(IdentityVerificationSettings.class));
    }
    static Map<String,Object> active() {
        return new HashMap<>(Map.of("storage-enabled",true,"api-enabled",true,"mode","LIVE",
                "store-id",STORE,"channel-key",CHANNEL,"api-secret","synthetic-portone-secret",
                "consent-version","identity-test-v1","contract-approved",true,"privacy-approved",true,
                "current-name-key-id","test")) {{put("name-keys.test","AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");put("backup-exclusion-verified",true);}};
    }

    @Test void disabledByDefaultAndSeparatesCleanupFromNewRequests() {
        var disabled=bind(Map.of());
        assertThat(disabled.storageEnabled()).isFalse(); assertThat(disabled.apiEnabled()).isFalse();
        assertThat(disabled.requestTtl()).isEqualTo(Duration.ofMinutes(10));
        assertThat(disabled.retentionAfterDecision()).isEqualTo(Duration.ofDays(30));
        var values=active();values.put("api-enabled",false);values.put("contract-approved",false);
        assertThat(bind(values).storageEnabled()).isTrue();
    }
    @Test void activationFailsClosedWithoutEveryPrerequisiteAndDoesNotPrintSecrets() {
        for(String required:List.of("storage-enabled","contract-approved","privacy-approved","backup-exclusion-verified")) {
            var values=active();values.put(required,false);
            assertThatThrownBy(() -> bind(values)).isInstanceOf(BindException.class);
        }
        for(String required:List.of("store-id","channel-key","api-secret","consent-version","current-name-key-id","name-keys.test")) {
            var values=active();values.remove(required);
            assertThatThrownBy(() -> bind(values)).isInstanceOf(BindException.class);
        }
        var settings=bind(active());
        assertThat(settings.toString()).doesNotContain("synthetic-portone-secret","AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        for(String interval:List.of("0s","-1s")) {
            var values=active();values.put("request-ttl",interval);
            assertThatThrownBy(() -> bind(values)).isInstanceOf(BindException.class);
        }
    }
    @Test void destructionIntervalCannotOutlivePrivacyBound() {
        var values=active();values.put("cleanup-interval","2m");
        assertThatThrownBy(()->bind(values)).isInstanceOf(BindException.class);
    }
    @Test void approvedRequestPeriodCannotBeShortenedOrExtended() {
        for(String ttl:List.of("9m","11m")) {
            var values=active();values.put("request-ttl",ttl);
            assertThatThrownBy(()->bind(values)).isInstanceOf(BindException.class);
        }
    }
    @Test void approvedRetentionPeriodCannotBeShortenedOrExtended() {
        for(String retention:List.of("1d","29d","31d")) {
            var values=active();values.put("retention-after-decision",retention);
            assertThatThrownBy(()->bind(values)).isInstanceOf(BindException.class);
        }
    }
}
