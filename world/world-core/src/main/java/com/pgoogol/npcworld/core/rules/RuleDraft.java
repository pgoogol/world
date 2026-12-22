package com.pgoogol.npcworld.core.rules;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One rule as it arrived. Values are raw: whatever the source sent, for example a {@code Long}, a
 * {@code Double}, a {@code String}, a {@code Boolean}, a {@code List} or a {@code Map}.
 */
public record RuleDraft(Object effect, Map<String, Object> params, Map<String, Object> when) {

    public RuleDraft {
        params = params == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
        when = when == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(when));
    }
}
