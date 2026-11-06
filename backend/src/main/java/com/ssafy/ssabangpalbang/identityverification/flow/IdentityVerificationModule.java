package com.ssafy.ssabangpalbang.identityverification.flow;

import com.ssafy.ssabangpalbang.identityverification.portone.PortOneVerifiedIdentityProvider;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.Clock;

@Configuration(proxyBeanMethods=false)
@EnableConfigurationProperties(IdentityVerificationSettings.class)
public class IdentityVerificationModule {
    @Bean @ConditionalOnProperty(prefix="ssabangpalbang.identity-verification",name="storage-enabled",havingValue="true")
    public VerifiedNameCipher verifiedNameCipher(IdentityVerificationSettings p){return new VerifiedNameCipher(p.nameKeys(),p.currentNameKeyId());}

    @Bean @ConditionalOnProperty(prefix="ssabangpalbang.identity-verification",name="api-enabled",havingValue="true")
    @ConditionalOnMissingBean(VerifiedIdentityProvider.class)
    public VerifiedIdentityProvider portOneVerifiedIdentityProvider(IdentityVerificationSettings p){
        return new PortOneVerifiedIdentityProvider(p.storeId(),p.channelKey(),p.apiSecret(),p.mode());
    }
    @Bean @ConditionalOnProperty(prefix="ssabangpalbang.identity-verification",name="storage-enabled",havingValue="true")
    public IdentityVerificationFlow identityVerificationFlow(JdbcTemplate jdbc,PlatformTransactionManager manager,Clock clock,
            IdentityVerificationSettings p,ObjectProvider<VerifiedIdentityProvider> providers,VerifiedNameCipher cipher,
            ResidenceEvidenceProperties evidence){return new IdentityVerificationFlow(jdbc,manager,clock,p,providers,cipher,evidence);}
}
