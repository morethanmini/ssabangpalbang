package com.ssafy.ssabangpalbang.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 아파트·실거래 적재 Job 설정({@code batch.ingest.*}). 외부 API 호출 간격·타임아웃은 {@code dataload.*}를 쓴다.
 */
@ConfigurationProperties(prefix = "batch.ingest")
public class BatchIngestProperties {

    /** 서울 25개 구 시군구 코드(법정동코드 앞 5자리). */
    public static final List<String> SEOUL_LAWD_CODES = List.of(
            "11110", "11140", "11170", "11200", "11215",
            "11230", "11260", "11290", "11305", "11320",
            "11350", "11380", "11410", "11440", "11470",
            "11500", "11530", "11545", "11560", "11590",
            "11620", "11650", "11680", "11710", "11740"
    );

    private List<String> lawdCodes = new ArrayList<>(SEOUL_LAWD_CODES);
    private final Apartment apartment = new Apartment();
    private final Transaction transaction = new Transaction();

    public List<String> getLawdCodes() {
        return lawdCodes;
    }

    public void setLawdCodes(List<String> lawdCodes) {
        this.lawdCodes = lawdCodes;
    }

    public Apartment getApartment() {
        return apartment;
    }

    public Transaction getTransaction() {
        return transaction;
    }

    public static class Apartment {

        private int chunkSize = 1000;
        /** 외부 API 호출 최대 시도 횟수(첫 호출 포함). 일시 장애(타임아웃·5xx·네트워크)에만 적용한다. */
        private int retryLimit = 3;
        /** 재시도 전 대기(ms). 시도마다 2배로 늘린다(기본 1s → 2s). 0이면 대기하지 않는다. */
        private long retryBackoffMs = 1000;

        public int getChunkSize() {
            return chunkSize;
        }

        public void setChunkSize(int chunkSize) {
            this.chunkSize = chunkSize;
        }

        public int getRetryLimit() {
            return retryLimit;
        }

        public void setRetryLimit(int retryLimit) {
            this.retryLimit = retryLimit;
        }

        public long getRetryBackoffMs() {
            return retryBackoffMs;
        }

        public void setRetryBackoffMs(long retryBackoffMs) {
            this.retryBackoffMs = retryBackoffMs;
        }
    }

    /** TransactionSyncJob(S15P31F104-160) 설정({@code batch.ingest.transaction.*}). */
    public static class Transaction {

        private int chunkSize = 1000;
        /** 외부 API 호출 최대 시도 횟수(첫 호출 포함). 일시 장애(타임아웃·5xx·429·네트워크)에만 적용한다. */
        private int retryLimit = 3;
        /** 재시도 전 대기(ms). 시도마다 2배로 늘린다(기본 1s → 2s). 0이면 대기하지 않는다. */
        private long retryBackoffMs = 1000;
        /** 한 번에 실행할 수 있는 최대 계약월 수({@code fromYm~toYm} 포함 개수). */
        private int maxMonths = 240;

        public int getChunkSize() {
            return chunkSize;
        }

        public void setChunkSize(int chunkSize) {
            this.chunkSize = chunkSize;
        }

        public int getRetryLimit() {
            return retryLimit;
        }

        public void setRetryLimit(int retryLimit) {
            this.retryLimit = retryLimit;
        }

        public long getRetryBackoffMs() {
            return retryBackoffMs;
        }

        public void setRetryBackoffMs(long retryBackoffMs) {
            this.retryBackoffMs = retryBackoffMs;
        }

        public int getMaxMonths() {
            return maxMonths;
        }

        public void setMaxMonths(int maxMonths) {
            this.maxMonths = maxMonths;
        }
    }
}
