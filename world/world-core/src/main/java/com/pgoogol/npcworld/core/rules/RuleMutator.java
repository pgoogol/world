package com.pgoogol.npcworld.core.rules;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.Season;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Stage 4: random proposals. One change to the current rules: add a rule, remove one, change one
 * parameter or change when a rule applies. Every proposal goes through {@link RuleValidator}, so it is
 * always on the closed list; it is built only from the catalog in {@link Effect} and {@link Condition}.
 */
public final class RuleMutator {

    /** Stock levels a random condition may name. */
    static final int[] STOCK_LEVELS = {20, 50, 100, 200, 300};

    private final Random random;
    private final PopulationConfig population;

    public RuleMutator(long seed, PopulationConfig population) {
        this.random = new Random(seed);
        this.population = population;
    }

    /** A new version of the rules: the next version number and a justification that says what changed. */
    public RuleSet propose(RuleSet current) {
        for (int attempt = 0; attempt < 100; attempt++) {
            List<RuleDraft> drafts = new ArrayList<>(current.rules().stream().map(RuleMutator::draft).toList());
            String change = mutate(drafts);
            RuleValidator.Validation validation = RuleValidator.validate(
                    new RuleSetDraft(current.version() + 1L, "mutation: " + change, drafts), population);
            if (validation.ok()) {
                return validation.ruleSet();
            }
        }
        throw new IllegalStateException("No valid mutation of " + current);
    }

    private String mutate(List<RuleDraft> drafts) {
        EnumSet<Effect> present = EnumSet.noneOf(Effect.class);
        drafts.forEach(draft -> present.add(Effect.byJsonName((String) draft.effect()).orElseThrow()));
        boolean canAdd = present.size() < Effect.values().length && drafts.size() < RuleSet.MAX_RULES;
        double roll = random.nextDouble();
        if (drafts.isEmpty() || (canAdd && roll < 0.35)) {
            List<Effect> missing = new ArrayList<>(EnumSet.complementOf(EnumSet.copyOf(present)));
            Effect effect = missing.get(random.nextInt(missing.size()));
            RuleDraft added = new RuleDraft(effect.jsonName(), randomParams(effect), randomCondition());
            drafts.add(added);
            return "add " + describe(added);
        }
        int index = random.nextInt(drafts.size());
        RuleDraft chosen = drafts.get(index);
        Effect effect = Effect.byJsonName((String) chosen.effect()).orElseThrow();
        if (roll < 0.55) {
            drafts.remove(index);
            return "remove " + describe(chosen);
        }
        if (roll < 0.85) {
            ParamSpec spec = effect.params().get(random.nextInt(effect.params().size()));
            Map<String, Object> params = new LinkedHashMap<>(chosen.params());
            params.put(spec.name(), otherValue(effect, spec, params.get(spec.name())));
            RuleDraft changed = new RuleDraft(chosen.effect(), params, chosen.when());
            drafts.set(index, changed);
            return "change " + describe(chosen) + " to " + describe(changed);
        }
        RuleDraft changed = new RuleDraft(chosen.effect(), chosen.params(), randomCondition());
        drafts.set(index, changed);
        return "change " + describe(chosen) + " to " + describe(changed);
    }

    private Map<String, Object> randomParams(Effect effect) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : effect.params()) {
            params.put(spec.name(), randomValue(effect, spec));
        }
        return params;
    }

    private Object randomValue(Effect effect, ParamSpec spec) {
        if (spec.kind() == ParamSpec.Kind.CHOICE) {
            return spec.options().get(random.nextInt(spec.options().size()));
        }
        int min = minimum(effect, spec);
        return min + random.nextInt(spec.max() - min + 1);
    }

    private Object otherValue(Effect effect, ParamSpec spec, Object value) {
        int choices = spec.kind() == ParamSpec.Kind.CHOICE ? spec.options().size() : spec.max() - minimum(effect, spec) + 1;
        if (choices < 2) {
            return value;
        }
        Object other;
        do {
            other = randomValue(effect, spec);
        } while (other.equals(value));
        return other;
    }

    private int minimum(Effect effect, ParamSpec spec) {
        return effect == Effect.BIRTH_RESERVE ? Math.max(spec.min(), population.birthReservePerNpc()) : spec.min();
    }

    /** No condition half of the time; otherwise a season or a stock level. */
    private Map<String, Object> randomCondition() {
        double roll = random.nextDouble();
        if (roll < 0.5) {
            return Map.of();
        }
        if (roll < 0.8) {
            Season season = Season.values()[random.nextInt(Season.values().length)];
            return Map.of("season", season.name().toLowerCase(Locale.ROOT));
        }
        String key = random.nextBoolean() ? "stock_below" : "stock_above";
        return Map.of(key, STOCK_LEVELS[random.nextInt(STOCK_LEVELS.length)]);
    }

    private static RuleDraft draft(Rule rule) {
        Map<String, Object> when = new LinkedHashMap<>();
        if (rule.when().season() != null) {
            when.put("season", rule.when().season().name().toLowerCase(Locale.ROOT));
        }
        if (rule.when().stockBelow() != null) {
            when.put("stock_below", rule.when().stockBelow());
        }
        if (rule.when().stockAbove() != null) {
            when.put("stock_above", rule.when().stockAbove());
        }
        return new RuleDraft(rule.effect().jsonName(), new LinkedHashMap<>(rule.params()), when);
    }

    /** For example {@code ration(max_portions=1, period_ticks=40) when season=winter}. */
    static String describe(RuleDraft draft) {
        StringJoiner params = new StringJoiner(", ", draft.effect() + "(", ")");
        new java.util.TreeMap<>(draft.params()).forEach((name, value) -> params.add(name + "=" + value));
        if (draft.when().isEmpty()) {
            return params.toString();
        }
        StringJoiner when = new StringJoiner(", ", " when ", "");
        new java.util.TreeMap<>(draft.when()).forEach((name, value) -> when.add(name + "=" + value));
        return params + when.toString();
    }
}
