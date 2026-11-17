package com.pgoogol.npcworld.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Step 4.6: the client of the local model server, against a stand-in server. */
class LanguageModelClientTest {

    private HttpServer server;
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsTheModelTheMessagesAndTheSchemaAndReturnsTheAnswer() throws Exception {
        LanguageModelClient client = client(200, """
                {"choices": [{"message": {"role": "assistant", "content": "{\\"version\\": 1, \\"rules\\": []}"}}]}""");

        String answer = client.complete("system text", "user text", Map.of("type", "object"));

        assertThat(answer).isEqualTo("{\"version\": 1, \"rules\": []}");
        JsonNode sent = JsonMapper.builder().build().readTree(lastBody.get());
        assertThat(sent.path("model").asString()).isEqualTo("test-model");
        assertThat(sent.path("messages").path(0).path("content").asString()).isEqualTo("system text");
        assertThat(sent.path("messages").path(1).path("content").asString()).isEqualTo("user text");
        assertThat(sent.path("response_format").path("type").asString()).isEqualTo("json_schema");
        assertThat(sent.path("response_format").path("json_schema").path("schema").path("type").asString()).isEqualTo("object");
        assertThat(sent.path("reasoning_effort").asString()).isEqualTo("low");
        assertThat(sent.path("seed").asLong()).isEqualTo(7);
    }

    @Test
    void anEmptyAnswerOrAnErrorStatusMeansTheModelIsUnavailable() throws Exception {
        LanguageModelClient thinking = client(200, "{\"choices\": [{\"message\": {\"content\": \"\"}}]}");
        assertThatThrownBy(() -> thinking.complete("s", "u", Map.of()))
                .isInstanceOf(LanguageModelClient.ModelUnavailable.class).hasMessageContaining("empty answer");
        stop();

        LanguageModelClient failing = client(500, "{\"error\": \"model not loaded\"}");
        assertThatThrownBy(() -> failing.complete("s", "u", Map.of()))
                .isInstanceOf(LanguageModelClient.ModelUnavailable.class).hasMessageContaining("status 500");
    }

    @Test
    void aCodeFenceAroundTheAnswerIsTakenOff() {
        assertThat(ModelProposer.unwrap("```json\n{\"version\": 1}\n```")).isEqualTo("{\"version\": 1}");
        assertThat(ModelProposer.unwrap("  {\"version\": 1}  ")).isEqualTo("{\"version\": 1}");
        assertThat(ModelProposer.unwrap("```\n[1]\n```")).isEqualTo("[1]");
    }

    @Test
    void noServerMeansTheModelIsUnavailable() {
        LanguageModelClient nobody = new LanguageModelClient(new LanguageModelClient.Settings("http://127.0.0.1:1",
                "m", Duration.ofSeconds(2), 0, 0, 10, null));

        assertThatThrownBy(() -> nobody.complete("s", "u", Map.of()))
                .isInstanceOf(LanguageModelClient.ModelUnavailable.class).hasMessageContaining("no answer");
    }

    private LanguageModelClient client(int status, String response) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return new LanguageModelClient(new LanguageModelClient.Settings(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "test-model", Duration.ofSeconds(5),
                0.2, 7, 100, "low"));
    }
}
