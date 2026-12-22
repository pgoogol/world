package com.pgoogol.npcworld.core.rules;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.Season;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The only gate between a proposal and the world. A draft becomes a {@link RuleSet} only when every
 * effect, parameter and condition is on the closed list and within its range; otherwise the result
 * names every error it found.
 */
public final class RuleValidator {

    private RuleValidator() {
    }

    /** Either a rule set or the reasons it was rejected, never both. */
    public record Validation(RuleSet ruleSet, List<RuleError> errors) {

        public Validation {
            errors = List.copyOf(errors);
        }

        public static Validation rejected(List<RuleError> errors) {
            return new Validation(null, errors);
        }

        public boolean ok() {
            return ruleSet != null;
        }
    }

    /**
     * @param population the world's own population settings: {@code birth_reserve} may only raise its minimum
     */
    public static Validation validate(RuleSetDraft draft, PopulationConfig population) {
        List<RuleError> errors = new ArrayList<>();
        if (draft.version() < 0 || draft.version() > Integer.MAX_VALUE) {
            errors.add(RuleError.ofSet(RuleErrorCode.OUT_OF_RANGE, "version", "the version must be 0 or more"));
        }
        String justification = draft.justification() == null ? "" : draft.justification();
        if (justification.length() > RuleSet.MAX_JUSTIFICATION) {
            errors.add(RuleError.ofSet(RuleErrorCode.TEXT_TOO_LONG, "justification",
                    "at most " + RuleSet.MAX_JUSTIFICATION + " characters"));
        }
        if (draft.rules().size() > RuleSet.MAX_RULES) {
            errors.add(RuleError.ofSet(RuleErrorCode.TOO_MANY_RULES, "rules", "at most " + RuleSet.MAX_RULES + " rules"));
        }

        List<Rule> rules = new ArrayList<>();
        Set<Effect> seen = EnumSet.noneOf(Effect.class);
        for (int index = 0; index < draft.rules().size(); index++) {
            Rule rule = validateRule(index, draft.rules().get(index), population, errors);
            if (rule == null) {
                continue;
            }
            if (!seen.add(rule.effect())) {
                errors.add(new RuleError(RuleErrorCode.DUPLICATE_EFFECT, index, "effect",
                        rule.effect().jsonName() + " appears more than once"));
            }
            rules.add(rule);
        }
        if (!errors.isEmpty()) {
            return Validation.rejected(errors);
        }
        return new Validation(new RuleSet((int) draft.version(), justification, rules), List.of());
    }

    private static Rule validateRule(int index, RuleDraft draft, PopulationConfig population, List<RuleError> errors) {
        int before = errors.size();
        if (!(draft.effect() instanceof String name)) {
            errors.add(new RuleError(draft.effect() == null ? RuleErrorCode.MISSING_FIELD : RuleErrorCode.WRONG_TYPE,
                    index, "effect", "the effect must be a name from the list"));
            return null;
        }
        Effect effect = Effect.byJsonName(name).orElse(null);
        if (effect == null) {
            errors.add(new RuleError(RuleErrorCode.UNKNOWN_EFFECT, index, "effect", "no effect named '" + name + "'"));
            return null;
        }

        Map<String, Object> params = new HashMap<>();
        for (Map.Entry<String, Object> entry : draft.params().entrySet()) {
            if (effect.param(entry.getKey()).isEmpty()) {
                errors.add(new RuleError(RuleErrorCode.UNKNOWN_PARAMETER, index, "params." + entry.getKey(),
                        effect.jsonName() + " has no parameter '" + entry.getKey() + "'"));
            }
        }
        for (ParamSpec spec : effect.params()) {
            String field = "params." + spec.name();
            if (!draft.params().containsKey(spec.name())) {
                errors.add(new RuleError(RuleErrorCode.MISSING_PARAMETER, index, field, "required"));
                continue;
            }
            Object value = draft.params().get(spec.name());
            if (spec.kind() == ParamSpec.Kind.INT) {
                Long number = wholeNumber(value);
                if (number == null) {
                    errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, field, "must be a whole number"));
                    continue;
                }
                int min = spec.min();
                if (effect == Effect.BIRTH_RESERVE) {
                    // A rule may make births stricter than the world does, never easier.
                    min = Math.max(min, population.birthReservePerNpc());
                }
                if (number < min || number > spec.max()) {
                    errors.add(new RuleError(RuleErrorCode.OUT_OF_RANGE, index, field,
                            "must be between " + min + " and " + spec.max()));
                    continue;
                }
                params.put(spec.name(), number.intValue());
            } else {
                if (!(value instanceof String option)) {
                    errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, field, "must be one of " + spec.options()));
                    continue;
                }
                if (!spec.options().contains(option)) {
                    errors.add(new RuleError(RuleErrorCode.OUT_OF_RANGE, index, field, "must be one of " + spec.options()));
                    continue;
                }
                params.put(spec.name(), option);
            }
        }

        Condition when = validateCondition(index, draft.when(), errors);
        return errors.size() == before ? new Rule(effect, params, when) : null;
    }

    private static Condition validateCondition(int index, Map<String, Object> when, List<RuleError> errors) {
        Season season = null;
        Integer stockBelow = null;
        Integer stockAbove = null;
        for (Map.Entry<String, Object> entry : when.entrySet()) {
            String field = "when." + entry.getKey();
            Object value = entry.getValue();
            switch (entry.getKey()) {
                case "season" -> {
                    if (!(value instanceof String name)) {
                        errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, field, "must be a season name"));
                    } else {
                        season = season(name);
                        if (season == null) {
                            errors.add(new RuleError(RuleErrorCode.OUT_OF_RANGE, index, field,
                                    "must be one of spring, summer, autumn, winter"));
                        }
                    }
                }
                case "stock_below", "stock_above" -> {
                    Long number = wholeNumber(value);
                    if (number == null) {
                        errors.add(new RuleError(RuleErrorCode.WRONG_TYPE, index, field, "must be a whole number"));
                    } else if (number < 0 || number > Condition.MAX_STOCK) {
                        errors.add(new RuleError(RuleErrorCode.OUT_OF_RANGE, index, field,
                                "must be between 0 and " + Condition.MAX_STOCK));
                    } else if (entry.getKey().equals("stock_below")) {
                        stockBelow = number.intValue();
                    } else {
                        stockAbove = number.intValue();
                    }
                }
                default -> errors.add(new RuleError(RuleErrorCode.UNKNOWN_CONDITION, index, field,
                        "conditions are " + Condition.NAMES));
            }
        }
        if (stockBelow != null && stockAbove != null && stockBelow <= stockAbove + 1) {
            errors.add(new RuleError(RuleErrorCode.CONFLICTING_CONDITIONS, index, "when",
                    "no stock is both below " + stockBelow + " and above " + stockAbove));
        }
        return new Condition(season, stockBelow, stockAbove);
    }

    private static Season season(String name) {
        for (Season season : Season.values()) {
            if (season.name().toLowerCase(Locale.ROOT).equals(name)) {
                return season;
            }
        }
        return null;
    }

    /** A whole number from any of the number types a JSON reader produces; null for anything else. */
    private static Long wholeNumber(Object value) {
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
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
