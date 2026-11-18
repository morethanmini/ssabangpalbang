package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** FastAPI 음성 분배 제안 호출. 어떤 실패든 {@link VoiceDistributionUnavailableException}으로 바꾼다. */
@RequiredArgsConstructor
public class RestVoiceDistributionAiClient implements VoiceDistributionAiClient {

    private final RestClient restClient;
    private final String path;

    @Override
    public VoiceDistributionAiResponse distribute(VoiceDistributionAiRequest request) {
        VoiceDistributionAiResponse response;
        try {
            response = restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(VoiceDistributionAiResponse.class);
        } catch (HttpClientErrorException exception) {
            throw new VoiceDistributionUnavailableException(
                    "FastAPI distribution rejected the request: HTTP " + exception.getStatusCode().value(),
                    exception,
                    true
            );
        } catch (RestClientException exception) {
            throw new VoiceDistributionUnavailableException("FastAPI distribution call failed", exception, false);
        }
        if (response == null || response.spans() == null) {
            throw new VoiceDistributionUnavailableException("FastAPI distribution returned no spans");
        }
        return response;
    }
}
