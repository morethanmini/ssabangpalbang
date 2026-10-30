package com.ssafy.ssabangpalbang.businessmetrics;
import org.springframework.boot.context.properties.*;
import org.springframework.context.annotation.Configuration;
import java.util.Set;
@ConfigurationProperties("app.business-metrics")
public record PerformancePolicy(boolean enabled,int minimumVisibleMillis,int minimumVisiblePercent,
        int attributionSeconds,int dedupSeconds,Set<Long> excludedMemberIds) {
    public PerformancePolicy {excludedMemberIds=excludedMemberIds==null?Set.of():Set.copyOf(excludedMemberIds);}
    public boolean ready(){return enabled&&minimumVisibleMillis>0&&minimumVisibleMillis<=86400000
        &&minimumVisiblePercent>0&&minimumVisiblePercent<=100&&attributionSeconds>0&&attributionSeconds<=86400
        &&dedupSeconds>0&&dedupSeconds<=86400&&attributionSeconds<=dedupSeconds*256
        &&excludedMemberIds.stream().allMatch(id->id>0);}
    @Configuration(proxyBeanMethods=false) @EnableConfigurationProperties(PerformancePolicy.class)
    public static class Registration {}
}
