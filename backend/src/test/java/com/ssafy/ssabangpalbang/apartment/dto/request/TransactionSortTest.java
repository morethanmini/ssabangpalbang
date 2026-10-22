package com.ssafy.ssabangpalbang.apartment.dto.request;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionSortTest {

    @Test
    void createsSortForEveryAllowedValueWithIdTieBreaker() {
        assertDealDateSort("DEAL_DATE_DESC", Sort.Direction.DESC);
        assertDealDateSort("DEAL_DATE_ASC", Sort.Direction.ASC);
        assertSort("PRICE_DESC", "price", Sort.Direction.DESC);
        assertSort("PRICE_ASC", "price", Sort.Direction.ASC);
        assertSort("AREA_DESC", "exclusiveArea", Sort.Direction.DESC);
        assertSort("AREA_ASC", "exclusiveArea", Sort.Direction.ASC);
    }

    @Test
    void rejectsUnknownEmptyAndLowercaseValues() {
        assertInvalid("deal_date_desc");
        assertInvalid("UNKNOWN");
        assertInvalid("");
    }

    @Test
    void usesDealDateDescendingByDefault() {
        assertThat(TransactionSort.from(null)).isEqualTo(TransactionSort.DEAL_DATE_DESC);
    }

    private void assertSort(String value, String property, Sort.Direction direction) {
        Sort sort = TransactionSort.from(value).toSort();
        assertThat(sort.stream()).extracting(Sort.Order::getProperty)
                .containsExactly(property, "id");
        assertThat(sort.getOrderFor(property).getDirection()).isEqualTo(direction);
        assertThat(sort.getOrderFor("id").getDirection()).isEqualTo(direction);
    }

    // BE-004: 같은 거래일은 최신 거래 요약 쿼리와 같은 순서(수집 시각 → id)로 정렬한다.
    private void assertDealDateSort(String value, Sort.Direction direction) {
        Sort sort = TransactionSort.from(value).toSort();
        assertThat(sort.stream()).extracting(Sort.Order::getProperty)
                .containsExactly("dealDate", "collectedAt", "id");
        assertThat(sort.stream()).extracting(Sort.Order::getDirection)
                .containsOnly(direction);
    }

    private void assertInvalid(String value) {
        assertThatThrownBy(() -> TransactionSort.from(value))
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getErrorCode())
                            .isEqualTo(ErrorCode.APARTMENT_TRANSACTION_SORT_INVALID);
                    assertThat(exception.getData()).containsEntry("field", "sort");
                });
    }
}
