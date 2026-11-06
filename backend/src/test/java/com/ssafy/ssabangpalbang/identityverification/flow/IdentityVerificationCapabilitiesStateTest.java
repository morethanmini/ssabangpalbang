package com.ssafy.ssabangpalbang.identityverification.flow;
import com.ssafy.ssabangpalbang.identityverification.service.IdentityVerificationCapabilitiesService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class IdentityVerificationCapabilitiesStateTest {
    @Test void explicitTestConfigurationNeverAdvertisesLiveResidenceVerification(){
        var values=IdentityVerificationSettingsTest.active();values.put("mode","TEST");
        var factory=new StaticListableBeanFactory(Map.of("settings",IdentityVerificationSettingsTest.bind(values)));
        var service=new IdentityVerificationCapabilitiesService(factory.getBeanProvider(IdentityVerificationSettings.class));
        var state=service.capabilities();assertThat(state.availability()).isEqualTo("TEST_ONLY");
        assertThat(state.verificationEnabled()).isTrue();assertThat(state.residencyVerificationEnabled()).isFalse();
    }
    @Test void noSettingsOrApiOffPreservesDisabledDefault(){
        var factory=new StaticListableBeanFactory();
        var service=new IdentityVerificationCapabilitiesService(factory.getBeanProvider(IdentityVerificationSettings.class));
        assertThat(service.capabilities().availability()).isEqualTo("DISABLED");
        assertThat(service.capabilities().verificationEnabled()).isFalse();
    }
}
