package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.Judge;
import com.pgoogol.npcworld.core.Simulation;
import com.pgoogol.npcworld.core.World;
import com.pgoogol.npcworld.core.WorldState;
import com.pgoogol.npcworld.core.rules.RuleSet;
import java.util.function.Consumer;

/**
 * Stage 4: the settlement improves its rules. Every round: a random proposal, the judge's trials from the
 * current state, a verdict and its record; then the main world goes on under whatever rules won.
 */
public final class Evolution {

    /** Judges one proposal. The round number lets the judge use fresh seeds every round. */
    public interface Referee {
        Judge.Verdict judge(WorldState start, RuleSet current, RuleSet candidate, int round);
    }

    /** What happened in one round. */
    public record Round(int round, long tick, Proposer.Proposal proposal, Judge.Verdict verdict, RuleSet current) {

        public RuleSet candidate() {
            return proposal.rules();
        }
    }

    private final Chronicle chronicle;
    private final long runId;
    private final Proposer proposer;
    private final Referee referee;
    private final int roundTicks;

    public Evolution(Chronicle chronicle, long runId, Proposer proposer, Referee referee, int roundTicks) {
        this.chronicle = chronicle;
        this.runId = runId;
        this.proposer = proposer;
        this.referee = referee;
        this.roundTicks = roundTicks;
    }

    /**
     * Runs up to {@code rounds} rounds on the main world (fewer when it dies out) and returns the rules it
     * ended with. The world's current rules are the starting version.
     */
    public RuleSet run(World world, Simulation simulation, int rounds, Consumer<Round> report)
            throws InterruptedException {
        RuleSet current = world.rules();
        long currentId = chronicle.saveRuleSet(runId, null, Chronicle.RuleSource.START, current);
        for (int round = 0; round < rounds && world.population() > 0; round++) {
            WorldState state = world.exportState();
            Proposer.Proposal proposal = proposer.propose(current, state.tick());
            RuleSet candidate = proposal.rules();
            long candidateId = chronicle.saveRuleSet(runId, currentId, proposal.source(), candidate);
            Judge.Verdict verdict = referee.judge(state, current, candidate, round);
            chronicle.saveDecision(runId, state.tick(), currentId, candidateId, verdict);
            if (verdict.accepted()) {
                current = candidate;
                currentId = candidateId;
                world.setRules(current);
            }
            report.accept(new Round(round, state.tick(), proposal, verdict, current));
            for (int tick = 0; tick < roundTicks && world.population() > 0; tick++) {
                simulation.tick();
            }
        }
        return current;
    }
}
