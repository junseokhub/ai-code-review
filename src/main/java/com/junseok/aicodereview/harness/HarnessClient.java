package com.junseok.aicodereview.harness;

import com.junseok.aicodereview.harness.dto.HarnessRequest;
import com.junseok.aicodereview.harness.dto.HarnessResponse;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

@Component
public class HarnessClient {

    private final WebClient webClient;

    public HarnessClient(HarnessProperties properties, WebClient.Builder webClientBuilder) {
        if (properties.key() != null && !properties.key().isBlank()) {
            webClientBuilder.defaultHeader("X-Harness-Key", properties.key());
        }
        this.webClient = webClientBuilder
                .baseUrl(properties.url())
                .build();
    }

    public HarnessResponse review(HarnessRequest request) {
        return webClient.post()
                .uri("/api/v1/harness/run")
                .bodyValue(request)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        Mono.error(new IllegalStateException("하네스 요청 실패 " + response.statusCode())))
                .bodyToMono(HarnessResponse.class)
                .block();
    }
}
