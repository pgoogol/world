package com.pgoogol.npcworld.core.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.Season;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Step 4.1: the closed list is the only gate between a proposal and the world. */
class RuleValidatorTest {

    /** Stage 3 population: births need 5 portions per NPC. */
    private static final PopulationConfig POPULATION = new PopulationConfig(true, false, 4, 50, 10, 5, 200);

    @Test
    void everyEffectOnTheListPasses() {
        RuleValidator.Validation result = validate(
                rule("ration", Map.of("max_portions", 1, "period_ticks", 40), Map.of("season", "winter")),
                rule("deposit_surplus", Map.of("keep", 1), Map.of()),
                rule("shelter_priority", Map.of("order", "youngest"), Map.of()),
                rule("birth_reserve", Map.of("per_npc", 8), Map.of("stock_above", 50)),
                rule("share_food", Map.of("giver_min", 2, "hunger_at_least", 70), Map.of("stock_below", 20)));

        assertThat(result.errors()).isEmpty();
        RuleSet set = result.ruleSet();
        assertThat(set.version()).isEqualTo(3);
        assertThat(set.rules()).extracting(Rule::effect).containsExactly(Effect.RATION, Effect.DEPOSIT_SURPLUS,
                Effect.SHELTER_PRIORITY, Effect.BIRTH_RESERVE, Effect.SHARE_FOOD);
        Rule ration = set.rule(Effect.RATION).orElseThrow();
        assertThat(ration.intParam("max_portions")).isEqualTo(1);
        assertThat(ration.when()).isEqualTo(new Condition(Season.WINTER, null, null));
        assertThat(set.rule(Effect.SHELTER_PRIORITY).orElseThrow().choiceParam("order")).isEqualTo("youngest");
    }

    @Test
    void emptySetIsValidAndAppliesAlways() {
        RuleValidator.Validation result = validate();

        assertThat(result.ok()).isTrue();
        assertThat(result.ruleSet().rules()).isEmpty();
        assertThat(rule("deposit_surplus", Map.of("keep", 1), Map.of()).when()).isEmpty();
    }

    @Test
    void effectOffTheListIsRejectedByName() {
        assertThat(codes(validate(rule("set_score", Map.of("value", 100), Map.of()))))
                .containsExactly(RuleErrorCode.UNKNOWN_EFFECT);
        assertThat(codes(validate(rule("ration_more_food", Map.of(), Map.of()))))
                .containsExactly(RuleErrorCode.UNKNOWN_EFFECT);
    }

    @Test
    void effectMustBeAName() {
        assertThat(codes(validate(new RuleDraft(7L, Map.of(), Map.of())))).containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes(validate(new RuleDraft(null, Map.of(), Map.of())))).containsExactly(RuleErrorCode.MISSING_FIELD);
    }

    @Test
    void parametersAreCheckedForNameTypeAndRange() {
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1, "reward", 5), Map.of()))))
                .containsExactly(RuleErrorCode.UNKNOWN_PARAMETER);
        assertThat(codes(validate(rule("ration", Map.of("max_portions", 1), Map.of()))))
                .containsExactly(RuleErrorCode.MISSING_PARAMETER);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", "1"), Map.of()))))
                .containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1.5), Map.of()))))
                .containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 9), Map.of()))))
                .containsExactly(RuleErrorCode.OUT_OF_RANGE);
        assertThat(codes(validate(rule("ration", Map.of("max_portions", -1, "period_ticks", 40), Map.of()))))
                .containsExactly(RuleErrorCode.OUT_OF_RANGE);
        assertThat(codes(validate(rule("shelter_priority", Map.of("order", "richest"), Map.of()))))
                .containsExactly(RuleErrorCode.OUT_OF_RANGE);
        assertThat(codes(validate(rule("shelter_priority", Map.of("order", 1L), Map.of()))))
                .containsExactly(RuleErrorCode.WRONG_TYPE);
    }

    @Test
    void wholeNumbersFromAnyReaderAreAccepted() {
        assertThat(validate(rule("deposit_surplus", Map.of("keep", 2L), Map.of())).ok()).isTrue();
        assertThat(validate(rule("deposit_surplus", Map.of("keep", new BigDecimal("2")), Map.of())).ok()).isTrue();
        assertThat(validate(rule("deposit_surplus", Map.of("keep", new BigDecimal("2.5")), Map.of())).ok()).isFalse();
    }

    @Test
    void birthReserveMayOnlyRaiseTheWorldsMinimum() {
        RuleValidator.Validation lower = validate(rule("birth_reserve", Map.of("per_npc", 4), Map.of()));

        assertThat(codes(lower)).containsExactly(RuleErrorCode.OUT_OF_RANGE);
        assertThat(lower.errors().getFirst().message()).contains("between 5 and 50");
        assertThat(validate(rule("birth_reserve", Map.of("per_npc", 5), Map.of())).ok()).isTrue();
    }

    @Test
    void conditionsComeFromTheClosedListToo() {
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1), Map.of("score_below", 10)))))
                .containsExactly(RuleErrorCode.UNKNOWN_CONDITION);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1), Map.of("season", "monsoon")))))
                .containsExactly(RuleErrorCode.OUT_OF_RANGE);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1), Map.of("stock_below", "many")))))
                .containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1), Map.of("stock_above", 20_000)))))
                .containsExactly(RuleErrorCode.OUT_OF_RANGE);
        assertThat(codes(validate(rule("deposit_surplus", Map.of("keep", 1), Map.of("stock_below", 30, "stock_above", 29)))))
                .containsExactly(RuleErrorCode.CONFLICTING_CONDITIONS);
        assertThat(validate(rule("deposit_surplus", Map.of("keep", 1), Map.of("stock_below", 30, "stock_above", 28))).ok())
                .isTrue();
    }

    @Test
    void setLimitsAreEnforced() {
        RuleDraft keep = rule("deposit_surplus", Map.of("keep", 1), Map.of());
        assertThat(codes(validate(keep, keep))).containsExactly(RuleErrorCode.DUPLICATE_EFFECT);

        List<RuleDraft> many = new ArrayList<>(Collections.nCopies(RuleSet.MAX_RULES + 1, keep));
        assertThat(codes(RuleValidator.validate(new RuleSetDraft(1, "", many), POPULATION)))
                .contains(RuleErrorCode.TOO_MANY_RULES);

        String long_ = "x".repeat(RuleSet.MAX_JUSTIFICATION + 1);
        assertThat(codes(RuleValidator.validate(new RuleSetDraft(1, long_, List.of()), POPULATION)))
                .containsExactly(RuleErrorCode.TEXT_TOO_LONG);
        assertThat(codes(RuleValidator.validate(new RuleSetDraft(-1, "", List.of()), POPULATION)))
                .containsExactly(RuleErrorCode.OUT_OF_RANGE);
    }

    @Test
    void everyErrorIsReportedNotJustTheFirst() {
        RuleValidator.Validation result = validate(
                rule("set_score", Map.of(), Map.of()),
                rule("deposit_surplus", Map.of("keep", 9), Map.of("weather", "rain")));

        assertThat(result.ok()).isFalse();
        assertThat(result.ruleSet()).isNull();
        assertThat(codes(result)).containsExactly(RuleErrorCode.UNKNOWN_EFFECT, RuleErrorCode.OUT_OF_RANGE,
                RuleErrorCode.UNKNOWN_CONDITION);
        assertThat(result.errors().get(1).rule()).isEqualTo(1);
        assertThat(result.errors().get(1).toString()).isEqualTo(
                "OUT_OF_RANGE at rules[1].params.keep: must be between 0 and 3");
    }

    private static RuleValidator.Validation validate(RuleDraft... rules) {
        return RuleValidator.validate(new RuleSetDraft(3, "why", List.of(rules)), POPULATION);
    }

    private static RuleDraft rule(String effect, Map<String, Object> params, Map<String, Object> when) {
        return new RuleDraft(effect, params, when);
    }

    private static List<RuleErrorCode> codes(RuleValidator.Validation result) {
        return result.errors().stream().map(RuleError::code).toList();
    }
}
