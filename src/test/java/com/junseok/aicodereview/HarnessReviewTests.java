package com.junseok.aicodereview;

import com.junseok.aicodereview.config.JacksonConfig;
import com.junseok.aicodereview.harness.HarnessClient;
import com.junseok.aicodereview.harness.HarnessProperties;
import com.junseok.aicodereview.harness.LLMProvider;
import com.junseok.aicodereview.provider.GitProvider;
import com.junseok.aicodereview.provider.GitProviderRegistry;
import com.junseok.aicodereview.provider.GitProviderType;
import com.junseok.aicodereview.review.ReviewService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HarnessReviewTests {
    @Test
    void sendsWholeDiffAndKeepsCredentialsSeparate() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var received = new AtomicReference<String>();
        server.createContext("/api/v1/harness/run", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                if (!"test-key".equals(headers.getFirst("X-Harness-Key")) || headers.containsKey("Authorization")) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                received.set(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                byte[] response = """
                        {"success":true,"answer":"검토 완료","token_usage":{"input_tokens":12}}
                        """.getBytes(UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try (var context = new AnnotationConfigApplicationContext(JacksonConfig.class)) {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            context.getBean(WebClient.Builder.class).defaultHeader("Authorization", "Bearer unrelated");
            var client = new HarnessClient(new HarnessProperties(url, "test-key"), context.getBean(WebClient.Builder.class));
            var git = mock(GitProvider.class);
            when(git.getProviderType()).thenReturn(GitProviderType.GITHUB);
            String diff = "파일: sample.py\n@@ -0,0 +1,2001 @@\n" + "+pass\n".repeat(2000) + "+last\n";
            when(git.getPRDiff("repo", 1)).thenReturn(diff);
            var service = new ReviewService(new GitProviderRegistry(List.of(git)), client);

            var response = service.reviewPR(LLMProvider.from("OLLAMA"), GitProviderType.GITHUB, "repo", 1);

            var body = context.getBean(ObjectMapper.class).readTree(received.get());
            assertEquals("ollama", body.get("provider").asText());
            assertEquals("코드 리뷰", body.get("topic").asText());
            assertTrue(body.has("topic_desc"));
            assertEquals(diff, body.get("context").asText());
            assertEquals(12, response.tokenUsage().inputTokens());
            verify(git).postPRComment("repo", 1, "검토 완료");
        } finally {
            server.stop(0);
        }
    }
}
