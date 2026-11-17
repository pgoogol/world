package com.pgoogol.npcworld.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgoogol.npcworld.core.rules.RuleDraft;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleSetDraft;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Step 4.3: the judge compares two versions of the rules on pairs of trials from one saved state. */
class JudgeTest {

    private static final Position STORE = new Position(3, 3);
    private static final Position WATER = new Position(4, 3);
    private static final PopulationConfig FINAL_DEATH = new PopulationConfig(true, false, 0, 0, 0, 0, 0);
    private static final Judge.Settings SETTINGS = new Judge.Settings(300, List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L), 2, 1.0);

    private static final RuleSet CLOSED_STORES = rules(new RuleDraft("ration",
            Map.of("max_portions", 0, "period_ticks", 10), Map.of()));

    @Test
    void aClearlyHarmfulRuleIsRejected() {
        Judge.Verdict verdict = judge().judge(settlementAt(100), RuleSet.EMPTY, CLOSED_STORES);

        assertThat(verdict.accepted()).isFalse();
        assertThat(verdict.wins()).isZero();
        assertThat(verdict.losses()).isEqualTo(8);
        assertThat(verdict.trials()).hasSize(8);
        assertThat(verdict.trials()).allSatisfy(trial -> {
            assertThat(trial.candidateScore()).isZero();          // nobody can eat: the settlement dies out
            assertThat(trial.currentScore()).isGreaterThan(3);    // three NPCs and food left in the store
        });
    }

    @Test
    void undoingAHarmfulRuleIsAccepted() {
        Judge.Verdict verdict = judge().judge(settlementAt(100), CLOSED_STORES, RuleSet.EMPTY);

        assertThat(verdict.accepted()).isTrue();
        assertThat(verdict.wins()).isEqualTo(8);
        assertThat(verdict.meanGain()).isGreaterThan(3);
    }

    @Test
    void theSameRulesNeverWin() {
        Judge.Verdict verdict = judge().judge(settlementAt(100), RuleSet.EMPTY, RuleSet.EMPTY);

        assertThat(verdict.accepted()).isFalse();
        assertThat(verdict.meanGain()).isZero();
    }

    @Test
    void tiesAreNotLossesButAGainNeedsToBeBigEnough() {
        Judge.Settings settings = new Judge.Settings(300, List.of(1L, 2L, 3L, 4L), 1, 1.0);
        Judge judge = new Judge(config(), seed -> new Eater(), settings);

        // Undoing closed stores helps everywhere: no losses, a big gain.
        assertThat(judge.judge(settlementAt(100), CLOSED_STORES, RuleSet.EMPTY).accepted()).isTrue();
        // The same rules: all ties, no gain.
        Judge.Verdict level = judge.judge(settlementAt(100), RuleSet.EMPTY, RuleSet.EMPTY);
        assertThat(level.losses()).isZero();
        assertThat(level.accepted()).isFalse();
    }

    @Test
    void theSameQuestionGetsTheSameVerdict() {
        WorldState start = settlementAt(100);
        RuleSet share = rules(new RuleDraft("share_food", Map.of("giver_min", 1, "hunger_at_least", 60), Map.of()));

        Judge.Verdict first = judge().judge(start, RuleSet.EMPTY, share);
        Judge.Verdict second = judge().judge(start, RuleSet.EMPTY, share);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void aTrialStartsFromTheSavedStateAndLeavesItUntouched() {
        WorldState start = settlementAt(100);
        WorldState copy = settlementAt(100);

        judge().judge(start, RuleSet.EMPTY, CLOSED_STORES);

        assertThat(start).isEqualTo(copy);
        assertThat(start.tick()).isEqualTo(100);
    }

    @Test
    void theBrainsOfEveryTrialAreFinished() {
        List<Long> started = new java.util.ArrayList<>();
        List<Brain> finished = new java.util.ArrayList<>();
        Judge judge = new Judge(config(), new Judge.Brains() {
            @Override
            public Brain forTrial(long seed) {
                started.add(seed);
                return new Eater();
            }

            @Override
            public void finished(Brain brain) {
                finished.add(brain);
            }
        }, SETTINGS);

        judge.judge(settlementAt(100), RuleSet.EMPTY, CLOSED_STORES);

        assertThat(started).hasSize(16).containsOnly(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
        assertThat(finished).hasSize(16);
    }

    @Test
    void scoreIsLivingNpcsPlusStoredFoodAndZeroForADeadSettlement() {
        World world = World.restore(config(), settlementAt(100));

        assertThat(SettlementScore.of(world)).isEqualTo(3 + world.storedFood() / 100.0);
    }

    // --- helpers ----------------------------------------------------------------------------------

    private static Judge judge() {
        return new Judge(config(), seed -> new Eater(), SETTINGS);
    }

    private static WorldConfig config() {
        return TestConfigs.emptyBoard().size(7).npcs(3).lifeLimit(0).energyRegen(1)
                .economy(TestConfigs.economy()).population(FINAL_DEATH).build();
    }

    /** Three NPCs on a store with 100 portions, run for {@code ticks} ticks without rules. */
    private static WorldState settlementAt(int ticks) {
        Board board = new Board(7, 7);
        board.replace(STORE, CellType.STORE);
        board.setAmount(STORE, 100);
        board.set(WATER.x(), WATER.y(), CellType.WATER);
        World world = new World(config(), board);
        for (int slot = 0; slot < 3; slot++) {
            world.npc(slot).position = STORE;
        }
        new Simulation(world, new Eater()).run(ticks);
        return world.exportState();
    }

    private static RuleSet rules(RuleDraft... drafts) {
        RuleValidator.Validation validation = RuleValidator.validate(new RuleSetDraft(1, "", List.of(drafts)), FINAL_DEATH);
        assertThat(validation.errors()).isEmpty();
        return validation.ruleSet();
    }

    /** Lives between the store and the water next to it: drinks, eats from the store, otherwise waits. */
    private static final class Eater implements Brain {
        @Override
        public Map<Integer, Action> decide(long tick, List<NpcView> views) {
            Map<Integer, Action> actions = new HashMap<>();
            for (NpcView view : views) {
                Observation seen = view.observation();
                Action action;
                if (seen.position().equals(WATER)) {
                    action = seen.thirst() > 10 ? Action.CONSUME : Action.LEFT;
                } else if (seen.thirst() >= 50) {
                    action = Action.RIGHT;
                } else {
                    action = seen.hunger() >= 50 ? Action.CONSUME : Action.STAY;
                }
                actions.put(view.npcId(), action);
            }
            return actions;
        }
    }
}
