package com.ssafy.ssabangpalbang.batch.run;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * 적재 파이프라인(아파트 Job 종료 대기 → 실거래 Job 실행) 전용 단일 스레드 실행기(S15P31F104-163).
 * 요청 스레드(내부 API·스케줄러)는 아파트 Job 등록까지만 하고 바로 돌아오며, 나머지는 이 스레드에서 진행한다.
 *
 * <p>{@code TaskExecutor} 타입을 빈으로 노출하지 않는다. 앱 전역 {@code @Async} 기본 실행기 선택과 Spring Boot
 * 기본 실행기 자동 구성에 영향을 주지 않기 위해서다. 동시에 하나의 파이프라인만 제출되므로({@link IngestJobRunner}가
 * 막는다) 큐는 사실상 비어 있다. 종료 시 대기 중인 파이프라인 스레드는 인터럽트되고, 실행 중인 Job 스레드는 JVM 종료와
 * 함께 끊겨 다음 기동에서 정리된다(docs/BATCH_INGEST.md 12.4).
 */
@Component
public class IngestPipelineExecutor implements DisposableBean {

    static final String THREAD_NAME_PREFIX = "ingest-pipeline-";

    private final ThreadPoolTaskExecutor executor;

    public IngestPipelineExecutor() {
        ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();
        taskExecutor.setCorePoolSize(1);
        taskExecutor.setMaxPoolSize(1);
        taskExecutor.setQueueCapacity(1);
        taskExecutor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        taskExecutor.setWaitForTasksToCompleteOnShutdown(false);
        taskExecutor.initialize();
        this.executor = taskExecutor;
    }

    /** @throws TaskRejectedException 종료 중이거나 큐가 가득 찬 경우 */
    void execute(Runnable task) {
        executor.execute(task);
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }
}
