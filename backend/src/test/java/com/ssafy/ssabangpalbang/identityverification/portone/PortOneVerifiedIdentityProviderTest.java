package com.ssafy.ssabangpalbang.identityverification.portone;

import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings.Mode;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.ProviderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PortOneVerifiedIdentityProviderTest {
    static final String STORE="store-00000000-0000-4000-8000-000000000001";
    static final String CHANNEL="channel-key-00000000-0000-4000-8000-000000000002";
    private String body(String mode,String customer) {
        return """
          {"status":"VERIFIED","id":"f104-test","version":"V2",
           "channel":{"type":"%s","key":"%s","pgProvider":"INICIS_UNIFIED"},
           "requestedAt":"2026-11-05T01:00:00Z","verifiedAt":"2026-11-05T01:01:00Z",
           "updatedAt":"2026-11-05T01:01:00Z","statusChangedAt":"2026-11-05T01:01:00Z",
           "pgTxId":"synthetic-pg-id","pgRawResponse":"synthetic-only",
           "verifiedCustomer":%s}
          """.formatted(mode,CHANNEL,customer);
    }
    @ParameterizedTest @ValueSource(strings={"TEST","LIVE"})
    void returnsOnlyVerifiedNameAndMetadataFromExactMode(String mode) {
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var provider=new PortOneVerifiedIdentityProvider(builder,STORE,CHANNEL,"synthetic-portone-secret",Mode.valueOf(mode));
        server.expect(requestTo("https://api.portone.io/identity-verifications/f104-test?storeId="+STORE))
                .andExpect(header("Authorization","PortOne synthetic-portone-secret"))
                .andRespond(withSuccess(body(mode,"{\"name\":\"테스트사용자\",\"ci\":\"synthetic-ci\",\"phoneNumber\":\"01000000000\"}"),MediaType.APPLICATION_JSON));
        var result=provider.lookupIdentity("f104-test");
        assertThat(result.metadata().status()).isEqualTo(ProviderStatus.SUCCEEDED);
        assertThat(result.metadata().providerCode()).isEqualTo("PORTONE_V2_"+mode);
        assertThat(result.verifiedName()).isEqualTo("테스트사용자");
        assertThat(result.toString()).doesNotContain("테스트사용자","synthetic-ci","01000000000","f104-test");
        server.verify();
    }
    @ParameterizedTest @ValueSource(strings={"null","{}","{\"name\":\"\"}","{\"name\":17}","{\"name\":\"line\\nlog\"}"})
    void verifiedWithoutValidNameCannotBecomeIdentity(String customer) {
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var provider=new PortOneVerifiedIdentityProvider(builder,STORE,CHANNEL,"synthetic-portone-secret",Mode.LIVE);
        server.expect(anything()).andRespond(withSuccess(body("LIVE",customer),MediaType.APPLICATION_JSON));
        var result=provider.lookupIdentity("f104-test");
        assertThat(result.metadata().status()).isEqualTo(ProviderStatus.FAILED);assertThat(result.verifiedName()).isNull();
    }
    @Test void liveAdapterRejectsTestSuccessAndReadyDoesNotLeakName() {
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var provider=new PortOneVerifiedIdentityProvider(builder,STORE,CHANNEL,"synthetic-portone-secret",Mode.LIVE);
        server.expect(anything()).andRespond(withSuccess(body("TEST","{\"name\":\"테스트사용자\"}"),MediaType.APPLICATION_JSON));
        server.expect(anything()).andRespond(withSuccess(body("LIVE","{\"name\":\"테스트사용자\"}").replace("\"VERIFIED\"","\"READY\""),MediaType.APPLICATION_JSON));
        assertThat(provider.lookupIdentity("f104-test").metadata().status()).isEqualTo(ProviderStatus.FAILED);
        var ready=provider.lookupIdentity("f104-test");assertThat(ready.metadata().status()).isEqualTo(ProviderStatus.PENDING);
        assertThat(ready.verifiedName()).isNull();
    }
    @ParameterizedTest @ValueSource(ints={429,500,503})
    void temporaryLookupFailureIsNotAnAuthoritativeIdentityFailure(int status) {
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var provider=new PortOneVerifiedIdentityProvider(builder,STORE,CHANNEL,"synthetic-portone-secret",Mode.LIVE);
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).body("synthetic-private-provider-detail"));
        assertThatThrownBy(()->provider.lookupIdentity("f104-test")).isInstanceOf(RuntimeException.class)
                .hasMessage("Identity provider temporarily unavailable").hasNoCause();
        server.verify();
    }
    @Test void networkTimeoutIsRetryableAndHasNoRawProviderCause() {
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var provider=new PortOneVerifiedIdentityProvider(builder,STORE,CHANNEL,"synthetic-portone-secret",Mode.LIVE);
        server.expect(anything()).andRespond(withException(new java.net.SocketTimeoutException("synthetic-private-transport-detail")));
        assertThatThrownBy(()->provider.lookupIdentity("f104-test")).isInstanceOf(RuntimeException.class)
                .hasMessage("Identity provider temporarily unavailable").hasNoCause();
        server.verify();
    }
}
