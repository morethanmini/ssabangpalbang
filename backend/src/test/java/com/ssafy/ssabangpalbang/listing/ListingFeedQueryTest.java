package com.ssafy.ssabangpalbang.listing;

import com.ssafy.ssabangpalbang.listing.dto.ListingFeedQuery;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ListingFeedQueryTest {
    static ListingFeedQuery q(Map<String,Object> values) {
        var m=new HashMap<String,Object>();m.put("placement","FAVORITES");m.putAll(values);
        return new ListingFeedQuery((String)m.get("placement"),(Long)m.get("apartmentId"),
                (Double)m.get("west"),(Double)m.get("south"),(Double)m.get("east"),(Double)m.get("north"),
                (String)m.get("tradeType"),(String)m.get("minSaleWon"),(String)m.get("maxSaleWon"),
                (String)m.get("minDepositWon"),(String)m.get("maxDepositWon"),(String)m.get("minMonthlyRentWon"),
                (String)m.get("maxMonthlyRentWon"),(String)m.get("minAreaM2"),(String)m.get("maxAreaM2"),
                (Long)m.get("beforeId"),(Integer)m.get("size"));
    }
    @Test void exactMoneyAndCanonicalAreaSurviveNormalization() {
        var c=q(Map.of("tradeType","SALE","minSaleWon","9007199254740993","maxSaleWon","999999999999999999","minAreaM2","84.00")).normalize();
        assertThat(c.placement()).isEqualTo("FAVORITES");assertThat(c.apartmentId()).isNull();assertThat(c.bounds()).isNull();
        assertThat(c.filters().minSaleWon()).isEqualTo("9007199254740993");assertThat(c.filters().maxSaleWon()).isEqualTo("999999999999999999");
        assertThat(c.filters().minAreaM2()).isEqualTo("84");assertThat(c.filters().minDepositWon()).isNull();
    }
    @Test void blankFiltersRemainAbsentAndMonthlyZeroDepositIsNotAbsent() {
        assertThat(q(Map.of("tradeType","SALE","maxSaleWon","")).normalize().filters().maxSaleWon()).isNull();
        var f=q(Map.of("tradeType","MONTHLY_RENT","minDepositWon","0","maxMonthlyRentWon","1500000")).normalize().filters();
        assertThat(f.minDepositWon()).isEqualTo("0");assertThat(f.minMonthlyRentWon()).isNull();
    }
    @ParameterizedTest @ValueSource(strings={"-1","1.2","1e5","01"," 1","1 ","1000000000000000000","NaN","+1"})
    void nonCanonicalOrOverflowMoneyIsRejected(String amount) {
        assertThatThrownBy(()->q(Map.of("tradeType","SALE","minSaleWon",amount)).normalize()).isInstanceOf(BusinessException.class);
    }
    @ParameterizedTest @ValueSource(strings={"0","-1","84.001","84.000","1e2","01.5","9999999999.99"," 84"})
    void invalidAreaIsRejected(String area) {
        assertThatThrownBy(()->q(Map.of("minAreaM2",area)).normalize()).isInstanceOf(BusinessException.class);
    }
    @Test void priceRangesMustMatchOneTradeTypeAndCannotReverse() {
        for(Map<String,Object> m:List.<Map<String,Object>>of(Map.of("minSaleWon","1"),Map.of("tradeType","JEONSE","minSaleWon","1"),
                Map.of("tradeType","SALE","minDepositWon","1"),Map.of("tradeType","MONTHLY_RENT","maxSaleWon","1"),
                Map.of("tradeType","OTHER"),Map.of("tradeType","SALE","minSaleWon","20","maxSaleWon","19"),
                Map.of("minAreaM2","85","maxAreaM2","84.99")))
            assertThatThrownBy(()->q(m).normalize()).isInstanceOf(BusinessException.class);
    }
    @Test void mapAndListRequireOnlyOrderedFiniteViewport() {
        for(String placement:List.of("MAP","LIST")) {
            var m=new HashMap<String,Object>(Map.of("placement",placement,"west",127.0,"south",37.5,"east",127.1,"north",37.6));
            assertThat(q(m).normalize().bounds().west()).isEqualTo(127.0);
            for(Map<String,Object> invalid:List.<Map<String,Object>>of(Map.of("east",127.0),Map.of("north",Double.NaN),Map.of("west",-181.0),Map.of("apartmentId",1L))) {
                var changed=new HashMap<>(m);changed.putAll(invalid);
                assertThatThrownBy(()->q(changed).normalize()).isInstanceOf(BusinessException.class);
            }
            m.remove("west");assertThatThrownBy(()->q(m).normalize()).isInstanceOf(BusinessException.class);
        }
    }
    @Test void detailAndFavoritesCannotMixContextOrInvalidPagination() {
        assertThat(q(Map.of("placement","DETAIL","apartmentId",1L)).normalize().apartmentId()).isEqualTo(1L);
        assertThatCode(()->q(Map.of("size",100,"beforeId",1L)).normalize()).doesNotThrowAnyException();
        for(Map<String,Object> m:List.<Map<String,Object>>of(Map.of("placement","DETAIL"),Map.of("placement","DETAIL","apartmentId",0L),
                Map.of("placement","DETAIL","apartmentId",1L,"west",127.0),Map.of("apartmentId",1L),Map.of("west",127.0),
                Map.of("placement","UNKNOWN"),Map.of("size",0),Map.of("size",101),Map.of("beforeId",0L)))
            assertThatThrownBy(()->q(m).normalize()).isInstanceOf(BusinessException.class);
    }
}
