package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncJobConfig;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncJobConfig;

import java.util.List;

/**
 * 동시 실행 차단·기동 시 정리 대상인 적재 Job 이름. 두 Job은 합쳐서 한 번에 하나만 실행한다
 * (실거래 Job은 시작할 때 아파트 스냅샷을 만들므로 아파트 동기화와 겹치면 안 된다).
 */
public final class IngestJobNames {

    public static final String APARTMENT_SYNC = ApartmentSyncJobConfig.JOB_NAME;
    public static final String TRANSACTION_SYNC = TransactionSyncJobConfig.JOB_NAME;
    public static final List<String> ALL = List.of(APARTMENT_SYNC, TRANSACTION_SYNC);

    private IngestJobNames() {
    }

    public static boolean contains(String jobName) {
        return jobName != null && ALL.contains(jobName);
    }
}
