package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.rules.RuleMutator;
import com.pgoogol.npcworld.core.rules.RuleSet;

/** Stage 4: where the next version of the rules comes from. */
public interface Proposer {

    /**
     * A proposal and where it came from.
     *
     * @param note what happened on the way, for example why the model's answer was not used; empty if nothing
     */
    record Proposal(RuleSet rules, Chronicle.RuleSource source, String note) {
    }

    /** Proposes the next version of {@code current} at {@code tick} of the main world. */
    Proposal propose(RuleSet current, long tick) throws InterruptedException;

    /** Random changes (step 4.4). */
    static Proposer mutations(RuleMutator mutator) {
        return (current, tick) -> new Proposal(mutator.propose(current), Chronicle.RuleSource.MUTATION, "");
    }
}
