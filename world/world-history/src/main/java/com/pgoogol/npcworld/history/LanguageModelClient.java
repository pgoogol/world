package com.pgoogol.npcworld.history;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stage 4: a chat completion from a local server with the OpenAI API (LM Studio). The answer is forced into
 * a JSON schema; what comes back is still only text for {@link RuleSetJson} to check.
 */
public class LanguageModelClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * @param reasoningEffort sent as {@code reasoning_effort} for models that think before they answer; null leaves it out
     */
    public record Settings(String baseUrl, String model, Duration timeout, double temperature, long seed, int maxTokens,
            String reasoningEffort) {
    }

    /** The model did not give a usable answer: no connection, a timeout, an error status or an empty answer. */
    public static final class ModelUnavailable extends Exception {
        public ModelUnavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final Settings settings;
    private final HttpClient http;

    public LanguageModelClient(Settings settings) {
        this.settings = settings;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public Settings settings() {
        return settings;
    }

    /** The text of the model's answer to one system and one user message, shaped by {@code schema}. */
    public String complete(String system, String user, Map<String, Object> schema) throws ModelUnavailable,
            InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.model());
        body.put("temperature", settings.temperature());
        body.put("seed", settings.seed());
        body.put("max_tokens", settings.maxTokens());
        if (settings.reasoningEffort() != null) {
            body.put("reasoning_effort", settings.reasoningEffort());
        }
        body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));
        body.put("response_format", Map.of("type", "json_schema",
                "json_schema", Map.of("name", "rule_set", "strict", true, "schema", schema)));
        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.baseUrl() + "/chat/completions"))
                .timeout(settings.timeout())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new ModelUnavailable("no answer from " + settings.baseUrl() + ": " + e, e);
        }
        if (response.statusCode() != 200) {
            throw new ModelUnavailable("status " + response.statusCode() + ": " + shorten(response.body()), null);
        }
        JsonNode content = JSON.readTree(response.body()).path("choices").path(0).path("message").path("content");
        String text = content.isMissingNode() || content.isNull() ? "" : content.asString();
        if (text.isBlank()) {
            throw new ModelUnavailable("empty answer (the model may have spent its tokens thinking)", null);
        }
        return text;
    }

    private static String shorten(String text) {
        return text.length() <= 300 ? text : text.substring(0, 300) + "...";
    }
}
