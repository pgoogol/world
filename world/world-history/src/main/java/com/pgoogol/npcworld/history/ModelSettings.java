package com.pgoogol.npcworld.history;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

/** Stage 4: the {@code rules_model} section of the stage configuration. */
final class ModelSettings {

    private ModelSettings() {
    }

    @SuppressWarnings("unchecked")
    static LanguageModelClient.Settings load(Path config) throws IOException {
        Map<String, Object> root;
        try (Reader reader = Files.newBufferedReader(config, StandardCharsets.UTF_8)) {
            root = new Yaml().load(reader);
        }
        Object section = root.get("rules_model");
        if (!(section instanceof Map<?, ?>)) {
            throw new IllegalArgumentException(config + " has no rules_model section");
        }
        Map<String, Object> model = (Map<String, Object>) section;
        Object effort = model.get("reasoning_effort");
        return new LanguageModelClient.Settings(
                (String) model.get("base_url"),
                (String) model.get("model"),
                Duration.ofSeconds(((Number) model.get("timeout_seconds")).longValue()),
                ((Number) model.get("temperature")).doubleValue(),
                ((Number) model.get("seed")).longValue(),
                ((Number) model.get("max_tokens")).intValue(),
                effort == null ? null : effort.toString());
    }
}
