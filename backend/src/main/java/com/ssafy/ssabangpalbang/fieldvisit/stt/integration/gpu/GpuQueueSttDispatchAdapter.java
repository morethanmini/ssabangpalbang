package com.ssafy.ssabangpalbang.fieldvisit.stt.integration.gpu;

import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * AI-015 GPU 워커 모드. GPU 서버는 EC2에서 들어오는 연결과 Kafka를 쓸 수 없어 작업을 폴링하므로 보낼 곳이 없다.
 * 아웃박스가 이 어댑터로 "보냄"을 기록하면 작업이 큐에 올라가 GPU 워커가 맡을 수 있고({@code SttGpuTaskService}),
 * 아무도 맡지 않으면 기존 워치독이 pending-timeout 뒤 재시도 가능한 실패로 끝낸다.
 */
@Component
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.stt.gpu-worker",
        name = "enabled",
        havingValue = "true"
)
public class GpuQueueSttDispatchAdapter implements SttDispatchPort {

    @Override
    public void dispatch(SttDispatchCommand command) {
        if (command == null || command.sttId() == null || command.attemptNo() < 1) {
            throw new IllegalArgumentException("STT GPU 큐 요청 필드가 올바르지 않습니다.");
        }
    }
}
