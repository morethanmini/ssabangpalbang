package com.ssafy.ssabangpalbang.bmphoto.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Clock;

@Component @ConditionalOnProperty(prefix="ssabangpalbang.bm.photos",name="enabled",havingValue="true")
public class BmPhotoCleanupScheduler {
    private static final Logger LOG=LoggerFactory.getLogger(BmPhotoCleanupScheduler.class);
    private final BmPhotoCleanupService cleanup;private final Clock clock;
    public BmPhotoCleanupScheduler(BmPhotoCleanupService cleanup,Clock clock){this.cleanup=cleanup;this.clock=clock;}
    @Scheduled(fixedDelayString="${ssabangpalbang.bm.photos.cleanup-delay-ms:600000}")
    public void cleanExpiredUploads(){
        try {var result=cleanup.runOnce(clock.instant(),100);if(result.failed()>0)LOG.warn("BM photo cleanup will retry {} resources",result.failed());}
        catch(RuntimeException e){LOG.warn("BM photo cleanup will retry (type={})",e.getClass().getSimpleName());}
    }
}
