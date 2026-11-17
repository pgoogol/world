package com.pgoogol.npcworld.brain;

import com.pgoogol.npcworld.core.Brain;
import com.pgoogol.npcworld.core.Judge;

/**
 * Stage 4: trial brains for the judge from one brains server. Every trial is a new run that starts as a
 * copy of the main world's brains (run 0) at the moment of its first request.
 */
public final class GrpcTrials implements Judge.Brains {

    private final GrpcBrain main;
    private long nextRunId = 1;

    public GrpcTrials(GrpcBrain main) {
        this.main = main;
    }

    @Override
    public Brain forTrial(long seed) {
        return main.trial(nextRunId++, main.runId(), seed);
    }

    @Override
    public void finished(Brain brain) {
        ((GrpcBrain) brain).finish();
    }
}
