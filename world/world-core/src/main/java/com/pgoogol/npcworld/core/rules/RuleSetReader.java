package com.pgoogol.npcworld.core.rules;

import com.pgoogol.npcworld.core.PopulationConfig;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads a rule set from a parsed tree of maps, lists and values, as any JSON or YAML library returns it.
 * Checks the shape (known fields, a list of rules, objects where objects belong) and hands the rest to
 * {@link RuleValidator}. Every problem of the shape and of the rules is reported together.
 *
 * <pre>
 * {"version": 3, "justification": "...",
 *  "rules": [{"effect": "ration", "params": {"max_portions": 1, "period_ticks": 40}, "when": {"season": "winter"}}]}
 * </pre>
 */
public final class RuleSetReader {

    private static final Set<String> SET_FIELDS = Set.of("version", "justification", "rules");
    private static final Set<String> RULE_FIELDS = Set.of("effect", "params", "when");
    /** Stands in for a rule whose shape was already reported, so that it is not reported twice. */
    private static final String SKIPPED = "\u0000skipped";

    private RuleSetReader() {
    }

    public static RuleValidator.Validation read(Object root, PopulationConfig population) {
        if (!(root instanceof Map<?, ?> top)) {
            return RuleValidator.Validation.rejected(List.of(
                    RuleError.ofSet(RuleErrorCode.WRONG_TYPE, "", "a rule set is an object")));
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

    private static RuleDraft ruleDraft(int index, Object raw, List<RuleError> errors) {
        if (!(raw instanceof Map<?, ?> map)) {
            errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, "", "a rule is an object"));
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
            errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, field, "must be an object"));
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), value));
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
}
