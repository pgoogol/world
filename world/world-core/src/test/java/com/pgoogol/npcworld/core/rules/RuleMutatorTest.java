package com.pgoogol.npcworld.core.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgoogol.npcworld.core.PopulationConfig;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Step 4.4: random proposals are single changes that always stay on the closed list. */
class RuleMutatorTest {

    private static final PopulationConfig POPULATION = new PopulationConfig(true, false, 4, 50, 10, 5, 200);

    @Test
    void fromNoRulesTheOnlyChangeIsAddingOne() {
        RuleSet proposal = new RuleMutator(1, POPULATION).propose(RuleSet.EMPTY);

        assertThat(proposal.rules()).hasSize(1);
        assertThat(proposal.version()).isEqualTo(1);
        assertThat(proposal.justification()).startsWith("mutation: add ");
    }

    @Test
    void aLongChainOfProposalsStaysValidAndChangesOneThingAtATime() {
        RuleMutator mutator = new RuleMutator(7, POPULATION);
        RuleSet current = RuleSet.EMPTY;
        Set<String> kinds = new java.util.HashSet<>();
        for (int round = 0; round < 500; round++) {
            RuleSet proposal = mutator.propose(current);

            assertThat(proposal.version()).isEqualTo(current.version() + 1);
            assertThat(Math.abs(proposal.rules().size() - current.rules().size())).isLessThanOrEqualTo(1);
            assertThat(proposal.rules().stream().map(Rule::effect).distinct().count())
                    .isEqualTo(proposal.rules().size());
            proposal.rules().stream().filter(rule -> rule.effect() == Effect.BIRTH_RESERVE)
                    .forEach(rule -> assertThat(rule.intParam("per_npc")).isBetween(5, 50));
            kinds.add(proposal.justification().split(" ")[1]);
            current = proposal;
        }

        assertThat(kinds).containsExactlyInAnyOrder("add", "remove", "change");
    }

    @Test
    void everyEffectAndConditionShowsUp() {
        RuleMutator mutator = new RuleMutator(3, POPULATION);
        Set<Effect> effects = EnumSet.noneOf(Effect.class);
        List<Condition> conditions = new ArrayList<>();
        RuleSet current = RuleSet.EMPTY;
        for (int round = 0; round < 300; round++) {
            current = mutator.propose(current);
            current.rules().forEach(rule -> {
                effects.add(rule.effect());
                conditions.add(rule.when());
            });
        }

        assertThat(effects).containsExactlyInAnyOrder(Effect.values());
        assertThat(conditions).anyMatch(Condition::isAlways);
        assertThat(conditions).anyMatch(when -> when.season() != null);
        assertThat(conditions).anyMatch(when -> when.stockBelow() != null);
        assertThat(conditions).anyMatch(when -> when.stockAbove() != null);
    }

    @Test
    void theSameSeedProposesTheSameChain() {
        assertThat(chain(11)).isEqualTo(chain(11));
        assertThat(chain(11)).isNotEqualTo(chain(12));
    }

    @Test
    void justificationDescribesTheChange() {
        RuleDraft draft = new RuleDraft("ration", java.util.Map.of("period_ticks", 40, "max_portions", 1),
                java.util.Map.of("season", "winter"));

        assertThat(RuleMutator.describe(draft)).isEqualTo("ration(max_portions=1, period_ticks=40) when season=winter");
    }

    private static List<RuleSet> chain(long seed) {
        RuleMutator mutator = new RuleMutator(seed, POPULATION);
        List<RuleSet> chain = new ArrayList<>();
        RuleSet current = RuleSet.EMPTY;
        for (int round = 0; round < 20; round++) {
            current = mutator.propose(current);
            chain.add(current);
        }
        return chain;
    }
}
