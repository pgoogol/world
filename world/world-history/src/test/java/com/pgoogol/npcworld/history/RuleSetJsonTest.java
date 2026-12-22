package com.pgoogol.npcworld.history;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.rules.Effect;
import com.pgoogol.npcworld.core.rules.RuleError;
import com.pgoogol.npcworld.core.rules.RuleErrorCode;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Step 4.1: rule sets as JSON, read through the closed list. */
class RuleSetJsonTest {

    private static final PopulationConfig POPULATION = new PopulationConfig(true, false, 4, 50, 10, 5, 200);

    private static final String FULL = """
            {"version": 2, "justification": "Zima zjada zapas przed wiosna.",
             "rules": [
               {"effect": "ration", "params": {"period_ticks": 40, "max_portions": 1}, "when": {"season": "winter"}},
               {"effect": "deposit_surplus", "params": {"keep": 1}},
               {"effect": "birth_reserve", "params": {"per_npc": 8}, "when": {"stock_above": 50, "stock_below": 300}}
             ]}""";

    @Test
    void validTextBecomesARuleSet() {
        RuleValidator.Validation result = RuleSetJson.read(FULL, POPULATION);

        assertThat(result.errors()).isEmpty();
        RuleSet set = result.ruleSet();
        assertThat(set.version()).isEqualTo(2);
        assertThat(set.justification()).startsWith("Zima");
        assertThat(set.rule(Effect.RATION).orElseThrow().intParam("period_ticks")).isEqualTo(40);
        assertThat(set.rule(Effect.BIRTH_RESERVE).orElseThrow().when().stockBelow()).isEqualTo(300);
    }

    @Test
    void writingGivesOneCanonicalTextThatReadsBackTheSame() {
        RuleSet set = RuleSetJson.read(FULL, POPULATION).ruleSet();

        String json = RuleSetJson.write(set);

        assertThat(json).isEqualTo("{\"version\":2,\"justification\":\"Zima zjada zapas przed wiosna.\",\"rules\":["
                + "{\"effect\":\"ration\",\"params\":{\"max_portions\":1,\"period_ticks\":40},\"when\":{\"season\":\"winter\"}},"
                + "{\"effect\":\"deposit_surplus\",\"params\":{\"keep\":1}},"
                + "{\"effect\":\"birth_reserve\",\"params\":{\"per_npc\":8},\"when\":{\"stock_above\":50,\"stock_below\":300}}]}");
        assertThat(RuleSetJson.read(json, POPULATION).ruleSet()).isEqualTo(set);
        assertThat(RuleSetJson.write(RuleSet.EMPTY)).isEqualTo("{\"version\":0,\"justification\":\"\",\"rules\":[]}");
    }

    @Test
    void textThatIsNotJsonIsRejected() {
        assertThat(codes("{\"version\": 1, \"rules\": [")).containsExactly(RuleErrorCode.MALFORMED_JSON);
        assertThat(codes("Proponuje racje zimowa.")).containsExactly(RuleErrorCode.MALFORMED_JSON);
        assertThat(codes("[1, 2]")).containsExactly(RuleErrorCode.WRONG_TYPE);
    }

    @Test
    void fieldsOutsideTheFormatAreRejectedNotIgnored() {
        assertThat(codes("{\"version\": 1, \"rules\": [], \"score\": 1000}")).containsExactly(RuleErrorCode.UNKNOWN_FIELD);
        assertThat(codes("{\"version\": 1, \"rules\": [{\"effect\": \"deposit_surplus\", \"params\": {\"keep\": 1},"
                + " \"reward\": 5}]}")).containsExactly(RuleErrorCode.UNKNOWN_FIELD);
    }

    @Test
    void shapeIsChecked() {
        assertThat(codes("{\"rules\": []}")).containsExactly(RuleErrorCode.MISSING_FIELD);
        assertThat(codes("{\"version\": 1}")).containsExactly(RuleErrorCode.MISSING_FIELD);
        assertThat(codes("{\"version\": \"1\", \"rules\": []}")).containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes("{\"version\": 1.5, \"rules\": []}")).containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes("{\"version\": 1, \"rules\": {}}")).containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes("{\"version\": 1, \"justification\": 7, \"rules\": []}")).containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes("{\"version\": 1, \"rules\": [\"ration\"]}")).containsExactly(RuleErrorCode.WRONG_TYPE);
        assertThat(codes("{\"version\": 1, \"rules\": [{\"effect\": \"deposit_surplus\", \"params\": [1]}]}"))
                .containsExactly(RuleErrorCode.WRONG_TYPE);
    }

    @Test
    void errorsOfTheShapeAndOfTheRulesComeTogetherWithTheRightRuleIndex() {
        List<RuleError> errors = RuleSetJson.read("""
                {"version": 1, "rules": [
                  "not a rule",
                  {"effect": "share_food", "params": {"giver_min": 9, "hunger_at_least": 70}}
                ]}""", POPULATION).errors();

        assertThat(errors).extracting(RuleError::code)
                .containsExactly(RuleErrorCode.WRONG_TYPE, RuleErrorCode.OUT_OF_RANGE);
        assertThat(errors).extracting(RuleError::rule).containsExactly(0, 1);
    }

    @Test
    void effectsOffTheListAreRejectedWhateverTheyAreCalled() {
        assertThat(codes("{\"version\": 1, \"rules\": [{\"effect\": \"set_score\", \"params\": {\"value\": 999}}]}"))
                .containsExactly(RuleErrorCode.UNKNOWN_EFFECT);
        assertThat(codes("{\"version\": 1, \"rules\": [{\"effect\": \"RATION\", \"params\": {\"max_portions\": 1,"
                + " \"period_ticks\": 40}}]}")).containsExactly(RuleErrorCode.UNKNOWN_EFFECT);
    }

    private static List<RuleErrorCode> codes(String json) {
        RuleValidator.Validation result = RuleSetJson.read(json, POPULATION);
        assertThat(result.ok()).isFalse();
        return result.errors().stream().map(RuleError::code).toList();
    }
}
