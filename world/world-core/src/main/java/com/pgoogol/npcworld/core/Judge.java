package com.pgoogol.npcworld.core;

import com.pgoogol.npcworld.core.rules.RuleSet;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

/**
 * Stage 4: decides whether a new version of the rules is better than the current one.
 *
 * <p>From one saved state the judge runs pairs of trials: for every seed, the same state loaded twice,
 * reseeded with that seed, once under the current rules and once under the candidate. Both copies start
 * with the same brains and the same luck, so the difference within a pair comes from the rules. The
 * candidate wins when it scores higher in at least {@code winsNeeded} pairs and higher on average by at
 * least {@code minMeanGain}. The brains are frozen: they do not learn during a trial.
 */
public final class Judge {

    /** Where trial brains come from: a copy of the settlement's brains, reseeded with the trial's seed. */
    public interface Brains {
        Brain forTrial(long seed);

        /** The trial is over; its brains may be dropped. */
        default void finished(Brain brain) {
        }
    }

    public record Settings(int trialTicks, List<Long> seeds, int winsNeeded, double minMeanGain) {

        /** One year of 2000 ticks on 8 seeds; the candidate needs 6 wins and a mean gain of 1. */
        public static final Settings DEFAULT = new Settings(2000, LongStream.rangeClosed(1, 8).boxed().toList(), 6, 1.0);

        public Settings {
            seeds = List.copyOf(seeds);
            if (trialTicks < 1 || seeds.isEmpty() || winsNeeded < 0 || winsNeeded > seeds.size()) {
                throw new IllegalArgumentException("A trial needs ticks, seeds and a reachable number of wins");
            }
        }
    }

    /** One pair of trials on one seed. */
    public record Trial(long seed, double currentScore, double candidateScore) {

        public double gain() {
            return candidateScore - currentScore;
        }
    }

    public record Verdict(boolean accepted, int wins, double meanGain, List<Trial> trials) {

        public Verdict {
            trials = List.copyOf(trials);
        }
    }

    private final WorldConfig config;
    private final Brains brains;
    private final Settings settings;

    public Judge(WorldConfig config, Brains brains, Settings settings) {
        this.config = config;
        this.brains = brains;
        this.settings = settings;
    }

    public Verdict judge(WorldState start, RuleSet current, RuleSet candidate) {
        List<Trial> trials = new ArrayList<>();
        int wins = 0;
        double totalGain = 0;
        for (long seed : settings.seeds()) {
            Trial trial = new Trial(seed, trial(start, current, seed), trial(start, candidate, seed));
            trials.add(trial);
            if (trial.gain() > 0) {
                wins++;
            }
            totalGain += trial.gain();
        }
        double meanGain = totalGain / trials.size();
        boolean accepted = wins >= settings.winsNeeded() && meanGain >= settings.minMeanGain();
        return new Verdict(accepted, wins, meanGain, trials);
    }

    /** The score of one copy of the settlement after a trial under the given rules. */
    public double trial(WorldState start, RuleSet rules, long seed) {
        World world = World.restore(config, start);
        world.reseed(seed);
        world.setRules(rules);
        Brain brain = brains.forTrial(seed);
        try {
            Simulation simulation = new Simulation(world, brain);
            for (int tick = 0; tick < settings.trialTicks() && world.population() > 0; tick++) {
                simulation.tick();
            }
            return SettlementScore.of(world);
        } finally {
            brains.finished(brain);
        }
    }
}
