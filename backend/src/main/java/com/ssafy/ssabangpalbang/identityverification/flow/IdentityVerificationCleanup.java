package com.ssafy.ssabangpalbang.identityverification.flow;
import lombok.RequiredArgsConstructor;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
@ConditionalOnProperty(prefix="ssabangpalbang.identity-verification",name="storage-enabled",havingValue="true")
public class IdentityVerificationCleanup {
    private static final Logger log=LoggerFactory.getLogger(IdentityVerificationCleanup.class);
    private final IdentityVerificationFlow flow;
    @Scheduled(initialDelayString="${ssabangpalbang.identity-verification.cleanup-interval:PT1M}",fixedDelayString="${ssabangpalbang.identity-verification.cleanup-interval:PT1M}")
    public void purge(){try{flow.purgeDue();}catch(RuntimeException ignored){log.warn("[identity-verification] Cleanup failed; retry scheduled");}}
}
