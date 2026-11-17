package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.rules.Condition;
import com.pgoogol.npcworld.core.rules.Rule;
import com.pgoogol.npcworld.core.rules.RuleDraft;
import com.pgoogol.npcworld.core.rules.RuleError;
import com.pgoogol.npcworld.core.rules.RuleErrorCode;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleSetDraft;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rule sets as JSON. Reading checks the shape of the text and hands the rest to {@link RuleValidator},
 * so a rule set read from JSON is always within the closed list. Writing gives one canonical text per
 * rule set: fixed field order, parameters sorted, an empty condition left out.
 *
 * <pre>
 * {"version": 3, "justification": "...",
 *  "rules": [{"effect": "ration", "params": {"max_portions": 1, "period_ticks": 40}, "when": {"season": "winter"}}]}
 * </pre>
 */
public final class RuleSetJson {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> SET_FIELDS = Set.of("version", "justification", "rules");
    private static final Set<String> RULE_FIELDS = Set.of("effect", "params", "when");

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
        if (!(root instanceof Map<?, ?> top)) {
            return RuleValidator.Validation.rejected(List.of(
                    RuleError.ofSet(RuleErrorCode.WRONG_TYPE, "", "a rule set is a JSON object")));
        }

        List<RuleError> errors = new ArrayList<>();
        for (Object key : top.keySet()) {
            if (!SET_FIELDS.contains(key)) {
                errors.add(RuleError.ofSet(RuleErrorCode.UNKNOWN_FIELD, String.valueOf(key),
                        "a rule set has only version, justification and rules"));
            }
        }
        long version = 0;
        Object rawVersion = top.get("version");
        if (rawVersion == null) {
            errors.add(RuleError.ofSet(RuleErrorCode.MISSING_FIELD, "version", "required"));
        } else if (wholeNumber(rawVersion) == null) {
            errors.add(RuleError.ofSet(RuleErrorCode.WRONG_TYPE, "version", "must be a whole number"));
        } else {
            version = wholeNumber(rawVersion);
        }
        String justification = "";
        Object rawJustification = top.get("justification");
        if (rawJustification instanceof String text) {
            justification = text;
        } else if (rawJustification != null) {
            errors.add(RuleError.ofSet(RuleErrorCode.WRONG_TYPE, "justification", "must be text"));
        }

        List<RuleDraft> drafts = new ArrayList<>();
        Object rawRules = top.get("rules");
        if (rawRules == null) {
            errors.add(RuleError.ofSet(RuleErrorCode.MISSING_FIELD, "rules", "required, may be an empty list"));
        } else if (!(rawRules instanceof List<?> list)) {
            errors.add(RuleError.ofSet(RuleErrorCode.WRONG_TYPE, "rules", "must be a list"));
        } else {
            for (int index = 0; index < list.size(); index++) {
                RuleDraft draft = ruleDraft(index, list.get(index), errors);
                // Keep the index: validator errors must point at the same rule as in the text.
                drafts.add(draft != null ? draft : new RuleDraft(SKIPPED, Map.of(), Map.of()));
            }
        }

        RuleValidator.Validation validation = RuleValidator.validate(new RuleSetDraft(version, justification, drafts),
                population);
        List<RuleError> all = new ArrayList<>(errors);
        for (RuleError error : validation.errors()) {
            boolean alreadyReported = error.rule() >= 0 && drafts.get(error.rule()).effect() == SKIPPED;
            if (!alreadyReported) {
                all.add(error);
            }
        }
        return all.isEmpty() ? validation : RuleValidator.Validation.rejected(all);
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

    /** Stands in for a rule whose shape was already reported, so that it is not reported twice. */
    private static final String SKIPPED = "\u0000skipped";

    private static RuleDraft ruleDraft(int index, Object raw, List<RuleError> errors) {
        if (!(raw instanceof Map<?, ?> map)) {
            errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, "", "a rule is a JSON object"));
            return null;
        }
        boolean ok = true;
        for (Object key : map.keySet()) {
            if (!RULE_FIELDS.contains(key)) {
                errors.add(new RuleError(RuleErrorCode.UNKNOWN_FIELD, index, String.valueOf(key),
                        "a rule has only effect, params and when"));
                ok = false;
            }
        }
        Map<String, Object> params = object(index, "params", map.get("params"), errors);
        Map<String, Object> when = object(index, "when", map.get("when"), errors);
        if (params == null || when == null || !ok) {
            return null;
        }
        return new RuleDraft(map.get("effect"), params, when);
    }

    private static Map<String, Object> object(int index, String field, Object raw, List<RuleError> errors) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, field, "must be a JSON object"));
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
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

    private static Long wholeNumber(Object value) {
        if (value instanceof Integer || value instanceof Long) {
            return ((Number) value).longValue();
        }
        if (value instanceof BigInteger big && big.bitLength() < 63) {
            return big.longValue();
        }
        if (value instanceof BigDecimal decimal) {
            try {
                return decimal.longValueExact();
            } catch (ArithmeticException notWhole) {
                return null;
            }
        }
        return null;
    }

    private static String firstLine(Exception exception) {
        String message = String.valueOf(exception.getMessage());
        int end = message.indexOf('\n');
        return end < 0 ? message : message.substring(0, end);
    }
}
