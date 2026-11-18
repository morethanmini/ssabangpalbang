package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import java.time.Duration;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:listing_live_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false",
        "ssabangpalbang.advertising.listing.delivery-enabled=true"})
class BmListingLiveHttpTest extends ListingAdminHttpContract {
    static final String APP="/api/v1/advertising/listings";
    void appUser(){when(appTokens.parseAccessToken("listing-user")).thenReturn(999L);}
    long approve(AdminCookies c,ObjectNode r)throws Exception{
        long id=create(c,r).path("listingId").asLong();var p=pending(c,id);
        mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),c).content(review(p).toString())).andExpect(status().isOk());return id;
    }
    @Test void detailFeedReturnsOnlyApprovedSameApartmentPublicFields()throws Exception{
        appUser();var c=loginBm();var r=request(c);long id=approve(c,r),aid=r.path("details").path("apartmentId").asLong();
        var response=mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+aid).header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.data.mode").value("LIVE"))
                .andExpect(jsonPath("$.data.displayEnabled").value(true))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].listingId").value(id))
                .andExpect(jsonPath("$.data.items[0].apartmentId").value(aid))
                .andExpect(jsonPath("$.data.items[0].officeName").value("가상 중개사무소"))
                .andExpect(jsonPath("$.data.items[0].priceType").value("ASKING"))
                .andExpect(jsonPath("$.data.items[0].price.saleWon").value("900000000"))
                .andExpect(jsonPath("$.data.items[0].exclusiveArea").value("84.95"))
                .andExpect(jsonPath("$.data.policy.maxCount").isEmpty()).andReturn();
        assertThat(data(response).toString()).doesNotContain("publicContact","sourceEvidence","rightsEvidence","sourceReference",
                "businessId","officeId","actorAdminId","private-","contactName","contactPhone","representativeName");
        long other=apartment("11680");
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+other).header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
    }
    @Test void publicDetailRevalidatesCurrentOfficeAndExpiry()throws Exception{
        appUser();var c=loginBm();var r=request(c);long id=approve(c,r);
        mvc.perform(get(APP+"/"+id).header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("LISTING_DETAIL_SUCCESS"))
                .andExpect(jsonPath("$.data.item.listingId").value(id))
                .andExpect(jsonPath("$.data.photos.length()").value(0));
        clock.advance(Duration.ofSeconds(60));
        mvc.perform(get(APP+"/"+id).header("Authorization","Bearer listing-user"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    }
    @Test void databaseBusinessChangeAndRemappingRevokePublicAccess()throws Exception{
        appUser();var c=loginBm();var r=request(c);long id=approve(c,r);
        long aid=r.path("details").path("apartmentId").asLong();
        jdbc.update("UPDATE apartment SET address='서울특별시 변경로 9' WHERE id=?",aid);
        mvc.perform(get(APP+"/"+id).header("Authorization","Bearer listing-user")).andExpect(status().isNotFound());
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+aid).header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
    }
    @Test void nonDetailPlacementsStayDisabledEvenWithServerGateEnabled()throws Exception{
        appUser();for(String query:List.of("?placement=MAP&west=127&south=37.5&east=127.1&north=37.6",
                "?placement=LIST&west=127&south=37.5&east=127.1&north=37.6","?placement=FAVORITES"))
            mvc.perform(get(APP+query).header("Authorization","Bearer listing-user"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("DISABLED"))
                    .andExpect(jsonPath("$.data.items.length()").value(0));
    }
    @Test void publicDetailNeverAcceptsAdminCookieOrQueryActivation()throws Exception{
        var c=loginBm();var r=request(c);long id=approve(c,r);
        mvc.perform(get(APP+"/"+id).secure(true).cookie(c.session())).andExpect(status().isUnauthorized());
        String photo=APP+"/"+id+"/photos/"+java.util.UUID.randomUUID()+"/content";
        mvc.perform(get(photo)).andExpect(status().isUnauthorized());
        mvc.perform(get(photo).secure(true).cookie(c.session())).andExpect(status().isUnauthorized());
        appUser();mvc.perform(get(APP+"/"+id+"?enabled=true").header("Authorization","Bearer listing-user"))
                .andExpect(status().isBadRequest());
    }
    @Test void publicAskingAmountsRemainExactAndFiltersDoNotCoerceToDouble()throws Exception{
        appUser();var c=loginBm();var r=request(c);long aid=r.path("details").path("apartmentId").asLong();
        ((ObjectNode)r.path("details").path("content").path("price")).put("saleWon","9007199254740993");long id=approve(c,r);
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+aid+"&tradeType=SALE&minSaleWon=9007199254740993&maxSaleWon=9007199254740993")
                        .header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].listingId").value(id))
                .andExpect(jsonPath("$.data.items[0].price.saleWon").value("9007199254740993"));
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+aid+"&tradeType=SALE&minSaleWon=9007199254740994")
                        .header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
    }
}
