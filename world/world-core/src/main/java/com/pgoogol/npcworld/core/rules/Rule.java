package com.pgoogol.npcworld.core.rules;

import java.util.Map;
import java.util.TreeMap;

/**
 * A validated rule: an effect from the closed list, its parameters and when it applies. Only
 * {@link RuleValidator} creates rules from proposals, so every rule here is within the list.
 *
 * @param params every parameter of the effect: an {@link Integer} for {@code INT}, a {@link String} for {@code CHOICE}
 */
public record Rule(Effect effect, Map<String, Object> params, Condition when) {

    public Rule {
        params = Map.copyOf(new TreeMap<>(params));
    }

    public int intParam(String name) {
        return (Integer) params.get(name);
    }

    public String choiceParam(String name) {
        return (String) params.get(name);
    }
}
