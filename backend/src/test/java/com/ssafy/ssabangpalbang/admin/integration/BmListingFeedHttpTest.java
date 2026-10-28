package com.ssafy.ssabangpalbang.admin.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real controller/JWT/admin-session/database boundary; private management fixtures stay private. */
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:listing_feed_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
class BmListingFeedHttpTest extends ListingAdminHttpContract {
    static final String APP="/api/v1/advertising/listings";
    static final String VIEW="?placement=MAP&west=127&south=37.5&east=127.1&north=37.6";
    void appUser() { when(appTokens.parseAccessToken("listing-user")).thenReturn(999L); }

    @Test void everyScreenGetsOnlyDisabledContractWithNoCache() throws Exception {
        appUser();long aid=apartment("11680");
        for(String query:List.of(VIEW,VIEW.replace("MAP","LIST"),"?placement=DETAIL&apartmentId="+aid,"?placement=FAVORITES")) {
            var response=mvc.perform(get(APP+query).header("Authorization","Bearer listing-user"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(jsonPath("$.code").value("LISTING_FEED_SUCCESS"))
                    .andExpect(jsonPath("$.data.mode").value("DISABLED"))
                    .andExpect(jsonPath("$.data.displayEnabled").value(false))
                    .andExpect(jsonPath("$.data.items.length()").value(0))
                    .andExpect(jsonPath("$.data.nextCursor").isEmpty()).andExpect(jsonPath("$.data.hasMore").value(false))
                    .andExpect(jsonPath("$.data.policy.maxCount").isEmpty()).andExpect(jsonPath("$.data.policy.minRepeatMs").isEmpty())
                    .andReturn();
            assertThat(data(response).toString()).doesNotContain("sourceEvidence","actorAdminId","businessId","officeId","memberId","apartmentIds","publicContact");
            assertThat(data(response).path("asOf").asText()).startsWith("2026-");
        }
    }
    @Test void authenticatedFilterAmountsStayExactStringsAndAreaIsCanonical() throws Exception {
        appUser();
        mvc.perform(get(APP+VIEW+"&tradeType=SALE&minSaleWon=9007199254740993&maxSaleWon=999999999999999999&minAreaM2=84.00")
                        .header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.context.filters.minSaleWon").value("9007199254740993"))
                .andExpect(jsonPath("$.data.context.filters.maxSaleWon").value("999999999999999999"))
                .andExpect(jsonPath("$.data.context.filters.minAreaM2").value("84"))
                .andExpect(jsonPath("$.data.context.bounds.west").value(127.0));
        mvc.perform(get(APP+"?placement=FAVORITES&tradeType=MONTHLY_RENT&minDepositWon=0&maxMonthlyRentWon=1500000")
                        .header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.context.filters.minDepositWon").value("0"))
                .andExpect(jsonPath("$.data.context.apartmentId").isEmpty());
    }
    @Test void anonymousAndAdminCookieAloneCannotUseTheAppRoute() throws Exception {
        mvc.perform(get(APP+VIEW)).andExpect(status().isUnauthorized());
        var admin=loginBm();
        mvc.perform(get(APP+VIEW).secure(true).cookie(admin.session())).andExpect(status().isUnauthorized());
        mvc.perform(get(APP+"/1").secure(true).cookie(admin.session())).andExpect(status().isUnauthorized());
    }
    @Test void guessedOrRealApprovedPrivateListingAlwaysHasTheSameNotFoundResponse() throws Exception {
        appUser();var admin=loginBm();var request=request(admin);long id=create(admin,request).path("listingId").asLong();
        var pending=pending(admin,id);
        mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),admin).content(review(pending).toString())).andExpect(status().isOk());
        long rows=count("property_listing"),audits=count("property_listing_audit");
        for(long target:List.of(id,9223372036854775807L))
            mvc.perform(get(APP+"/"+target).header("Authorization","Bearer listing-user"))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
        mvc.perform(get(APP+"/0").header("Authorization","Bearer listing-user")).andExpect(status().isBadRequest());
        mvc.perform(get(APP+VIEW).header("Authorization","Bearer listing-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
        assertThat(count("property_listing")).isEqualTo(rows);assertThat(count("property_listing_audit")).isEqualTo(audits);
    }
    @Test void mixedUnknownDuplicateAndActivationParametersAreRejected() throws Exception {
        appUser();
        for(String query:List.of("",VIEW+"&apartmentId=1","?placement=DETAIL","?placement=FAVORITES&west=127",
                VIEW+"&preview=true",VIEW+"&enabled=true",VIEW+"&mode=ACTIVE",VIEW+"&memberId=1",VIEW+"&apartmentIds=1,2",
                VIEW+"&deviceLatitude=37.5",VIEW+"&tradeType=SALE&tradeType=JEONSE",VIEW+"&size=20&size=20",
                VIEW+"&tradeType=SALE&minDepositWon=1",VIEW+"&minSaleWon=1",VIEW+"&minAreaM2=84.001",VIEW+"&size=0",
                VIEW+"&beforeId=0",VIEW+"&maxSaleWon=1000000000000000000&tradeType=SALE"))
            mvc.perform(get(APP+query).header("Authorization","Bearer listing-user")).andExpect(status().isBadRequest());
    }
    @Test void detailContextRejectsNonSeoulOrMissingApartments() throws Exception {
        appUser();long outside=apartment("26110");
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+outside).header("Authorization","Bearer listing-user"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId=9223372036854775807").header("Authorization","Bearer listing-user"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("APARTMENT_NOT_FOUND"));
        long missingDistrict=apartment("11680");jdbc.update("UPDATE apartment SET district_code=NULL WHERE id=?",missingDistrict);
        mvc.perform(get(APP+"?placement=DETAIL&apartmentId="+missingDistrict).header("Authorization","Bearer listing-user"))
                .andExpect(status().isBadRequest());
    }
}
