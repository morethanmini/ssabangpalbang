package com.ssafy.ssabangpalbang.report.integration;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.report.service.ReportPublicationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * S15P31F104-289 리포트가 완성되면 임장을 끝내기 전에 받은 기록 공개 동의를 옮기고, 작성자 전원이 동의했으면 바로 공개한다.
 * 리포트 완료는 이미 커밋됐으므로 여기서 실패해도 리포트에는 영향이 없다(참여자가 공개 설정에서 다시 동의하면 된다).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReportPreConsentPublishListener {

    private final ReportPublicationService publicationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReportCompleted(ReportCompletedEvent event) {
        try {
            publicationService.applyPreConsents(event.reportId());
            publicationService.publishIfAllConsented(event.reportId());
        } catch (BusinessException exception) {
            log.info("리포트 완성 뒤 바로 공개하지 못했습니다. reportId={}, code={}",
                    event.reportId(), exception.getErrorCode());
        } catch (RuntimeException exception) {
            log.warn("리포트 완성 뒤 미리 받은 공개 동의를 처리하지 못했습니다. reportId={}", event.reportId(), exception);
        }
    }
}
