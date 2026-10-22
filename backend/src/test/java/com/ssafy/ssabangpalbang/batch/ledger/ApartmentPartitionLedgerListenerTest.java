package com.ssafy.ssabangpalbang.batch.ledger;

import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener.LedgerError;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApartmentPartitionLedgerListenerTest {

    private static final String LEAKY_MESSAGE =
            "I/O error on GET request for \"https://apis.data.go.kr/x?serviceKey=SECRET-KEY\": Read timed out";

    @Test
    void 외부_API_예외는_오류_코드와_안전한_메시지를_쓴다() {
        ExternalApiException exception = ExternalApiException.from(
                ErrorCode.LIST_FETCH_FAILED, "단지목록 API", new ResourceAccessException(LEAKY_MESSAGE)
        );

        LedgerError error = ApartmentPartitionLedgerListener.classify(
                List.of(new ItemStreamException("open 실패", exception))
        );

        assertThat(error.code()).isEqualTo("LIST_FETCH_FAILED");
        assertThat(error.message()).doesNotContain("serviceKey").doesNotContain("SECRET-KEY");
    }

    @Test
    void DB_예외는_DB_ERROR와_예외_클래스만_쓴다() {
        LedgerError error = ApartmentPartitionLedgerListener.classify(
                List.of(new DataIntegrityViolationException("value too long: 비공개 값"))
        );

        assertThat(error.code()).isEqualTo("DB_ERROR");
        assertThat(error.message()).contains("DataIntegrityViolationException").doesNotContain("비공개");
    }

    @Test
    void 분류할_수_없는_예외는_UNKNOWN과_예외_클래스만_쓴다() {
        LedgerError error = ApartmentPartitionLedgerListener.classify(
                List.of(new ResourceAccessException(LEAKY_MESSAGE))
        );

        assertThat(error.code()).isEqualTo("UNKNOWN");
        assertThat(error.message()).isEqualTo("처리 실패(exception=ResourceAccessException)");
    }

    @Test
    void 오류_메시지는_1000자로_자른다() {
        assertThat(IngestTaskLedgerRepository.truncate("가".repeat(1500))).hasSize(1000);
        assertThat(IngestTaskLedgerRepository.truncate(null)).isNull();
    }
}
