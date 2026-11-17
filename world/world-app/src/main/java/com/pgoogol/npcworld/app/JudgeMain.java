package com.pgoogol.npcworld.app;

import com.pgoogol.npcworld.brain.GrpcBrain;
import com.pgoogol.npcworld.brain.GrpcTrials;
import com.pgoogol.npcworld.core.Judge;
import com.pgoogol.npcworld.core.Simulation;
import com.pgoogol.npcworld.core.World;
import com.pgoogol.npcworld.core.WorldState;
import com.pgoogol.npcworld.core.rules.RuleSet;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Stage 4: asks the judge whether a candidate rule set beats the current one. Needs a running brains server.
 *
 * <p>Runs the main world under the current rules up to tick {@code --at}, keeps its state and runs the
 * judge's pairs of trials from it.
 *
 * <pre>
 * java -cp world-app.jar com.pgoogol.npcworld.app.JudgeMain --config config/stage-3.yaml
 *      --candidate rules.json [--current rules.json] [--at 1000] [--trial-ticks 2000]
 *      [--seeds 1,2,3,4,5,6,7,8] [--max-losses 2] [--min-gain 1.0]
 * </pre>
 */
public final class JudgeMain {

    private JudgeMain() {
    }

    public static void main(String[] rawArgs) throws Exception {
        Args args = new Args(rawArgs);
        AppConfig config = ConfigLoader.load(Path.of(args.get("config").orElse("config/stage-3.yaml")));
        var population = config.world().population();
        RuleSet candidate = RuleFiles.read(Path.of(args.get("candidate")
                .orElseThrow(() -> new IllegalArgumentException("--candidate <rules file> is required"))), population);
        RuleSet current = args.get("current").isPresent()
                ? RuleFiles.read(Path.of(args.get("current").get()), population) : RuleSet.EMPTY;
        long at = args.get("at").map(Long::parseLong).orElse(1000L);
        Judge.Settings defaults = Judge.Settings.DEFAULT;
        Judge.Settings settings = new Judge.Settings(
                args.get("trial-ticks").map(Integer::parseInt).orElse(defaults.trialTicks()),
                args.get("seeds").map(JudgeMain::seeds).orElse(defaults.seeds()),
                args.get("max-losses").map(Integer::parseInt).orElse(defaults.maxLosses()),
                args.get("min-gain").map(Double::parseDouble).orElse(defaults.minMeanGain()));

        try (GrpcBrain brain = GrpcBrain.connect(config.brainAddress())) {
            World world = new World(config.world());
            world.setRules(current);
            Simulation simulation = new Simulation(world, brain);
            for (long tick = 0; tick < at && world.population() > 0; tick++) {
                simulation.tick();
            }
            WorldState start = world.exportState();
            System.out.printf(Locale.ROOT, "Start: tick %d, population %d, stored food %d%n",
                    world.tick(), world.population(), world.storedFood());

            long began = System.nanoTime();
            Judge.Verdict verdict = new Judge(config.world(), new GrpcTrials(brain), settings)
                    .judge(start, current, candidate);
            double seconds = (System.nanoTime() - began) / 1e9;

            System.out.printf(Locale.ROOT, "%6s  %13s  %15s  %7s%n", "seed", "current score", "candidate score", "gain");
            for (Judge.Trial trial : verdict.trials()) {
                System.out.printf(Locale.ROOT, "%6d  %13.2f  %15.2f  %+7.2f%n",
                        trial.seed(), trial.currentScore(), trial.candidateScore(), trial.gain());
            }
            System.out.printf(Locale.ROOT, "Verdict: %s (candidate better in %d, worse in %d of %d pairs, mean gain %+.2f; "
                            + "allowed %d worse, needs %+.2f) in %.0f s%n",
                    verdict.accepted() ? "accepted" : "rejected", verdict.wins(), verdict.losses(), verdict.trials().size(),
                    verdict.meanGain(), settings.maxLosses(), settings.minMeanGain(), seconds);
        }
    }

    private static List<Long> seeds(String text) {
        return Arrays.stream(text.split(",")).map(String::trim).map(Long::parseLong).toList();
    }
}
