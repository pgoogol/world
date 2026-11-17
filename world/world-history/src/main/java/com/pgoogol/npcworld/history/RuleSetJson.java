package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.rules.Condition;
import com.pgoogol.npcworld.core.rules.Rule;
import com.pgoogol.npcworld.core.rules.RuleError;
import com.pgoogol.npcworld.core.rules.RuleErrorCode;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleSetReader;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rule sets as JSON. Reading parses the text and hands the tree to {@link RuleSetReader}, so a rule set
 * read from JSON is always within the closed list. Writing gives one canonical text per rule set: fixed
 * field order, parameters sorted, an empty condition left out.
 */
public final class RuleSetJson {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private RuleSetJson() {
    }

    /** Reads and validates a rule set. Every problem of the text and of its rules is reported. */
    public static RuleValidator.Validation read(String json, PopulationConfig population) {
        Object root;
        try {
            root = JSON.readValue(json, Object.class);
        } catch (JacksonException malformed) {
            return RuleValidator.Validation.rejected(List.of(
                    RuleError.ofSet(RuleErrorCode.MALFORMED_JSON, "", "not valid JSON: " + firstLine(malformed))));
        }
        return RuleSetReader.read(root, population);
    }

    /** The canonical JSON of a rule set. */
    public static String write(RuleSet set) {
        Map<String, Object> top = new LinkedHashMap<>();
        top.put("version", set.version());
        top.put("justification", set.justification());
        List<Map<String, Object>> rules = new ArrayList<>();
        for (Rule rule : set.rules()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("effect", rule.effect().jsonName());
            entry.put("params", new TreeMap<>(rule.params()));
            Map<String, Object> when = condition(rule.when());
            if (!when.isEmpty()) {
                entry.put("when", when);
            }
            rules.add(entry);
        }
        top.put("rules", rules);
        return JSON.writeValueAsString(top);
    }

    private static Map<String, Object> condition(Condition when) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (when.season() != null) {
            result.put("season", when.season().name().toLowerCase(Locale.ROOT));
        }
        if (when.stockAbove() != null) {
            result.put("stock_above", when.stockAbove());
        }
        if (when.stockBelow() != null) {
            result.put("stock_below", when.stockBelow());
        }
        return result;
    }

    private static String firstLine(Exception exception) {
        String message = String.valueOf(exception.getMessage());
        int end = message.indexOf('\n');
        return end < 0 ? message : message.substring(0, end);
    }
}
