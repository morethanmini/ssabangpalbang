package com.ssafy.ssabangpalbang.inquiry;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@WebMvcTest(controllers={InquiryWorkflowController.class,AdminInquiryWorkflowController.class})
@Import({AuthSecurityConfiguration.class,AdminSecurityConfiguration.class,GlobalExceptionHandler.class})
class InquiryWorkflowHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean InquiryWorkflowService service;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminAccountRepository accounts;
    @MockitoBean AdminSessionStore sessions;
    @Test void listingTermsRequiresAppJwtAndNeverCaches() throws Exception {
        mvc.perform(get("/api/v1/advertising/inquiries/listing/411/terms")).andExpect(status().isUnauthorized());
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(get("/api/v1/advertising/inquiries/listing/411/terms").header("Authorization","Bearer app-token"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        verify(service).listingTerms(411L);
    }
    @Test void appTokenCannotReadAdminContacts() throws Exception {
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(get("/api/v1/admin/bm/inquiries/01234567-89ab-cdef-0123-456789abcdef/contact").header("Authorization","Bearer app-token")).andExpect(status().isUnauthorized());
    }
    @Test void ownStatusRequiresJwtAndIsNeverCached() throws Exception {
        mvc.perform(get("/api/v1/advertising/inquiries")).andExpect(status().isUnauthorized());
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(get("/api/v1/advertising/inquiries").header("Authorization","Bearer app-token")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void malformedPhoneIsRejectedWithoutEchoingContact() throws Exception {
        when(tokens.parseAccessToken("app-token")).thenReturn(7L);
        mvc.perform(post("/api/v1/advertising/inquiries").header("Authorization","Bearer app-token").contentType("application/json")
            .content("{\"requestId\":\"01234567-89ab-cdef-0123-456789abcdef\",\"kind\":\"MOVING\",\"resourceId\":1,\"recipientBusinessId\":1,\"consentVersion\":\"test-v1\",\"agreed\":true,\"contactConfirmed\":true,\"displayName\":\"synthetic\",\"phone\":\"not-a-phone\",\"desiredDistrict\":\"11680\"}"))
            .andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("not-a-phone"))));
    }
}
