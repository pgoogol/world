package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.app.AppConfig;
import com.pgoogol.npcworld.app.Args;
import com.pgoogol.npcworld.app.ConfigLoader;
import com.pgoogol.npcworld.brain.GrpcBrain;
import com.pgoogol.npcworld.brain.GrpcTrials;
import com.pgoogol.npcworld.core.Judge;
import com.pgoogol.npcworld.core.Simulation;
import com.pgoogol.npcworld.core.World;
import com.pgoogol.npcworld.core.WorldConfig;
import com.pgoogol.npcworld.core.WorldState;
import com.pgoogol.npcworld.core.rules.RuleMutator;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.view.ShowMain;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Stage 3: runs the world with its chronicle in PostgreSQL, saves and resumes worlds, and answers
 * questions about a run. The brains server must be running for {@code run} and {@code resume}.
 *
 * <pre>
 * run    --config config/stage-3.yaml [--ticks N] [--save-every N]
 * resume --save ID [--ticks N] [--save-every N]
 * show   --save ID [--tps N]          (opens the window on the saved world; nothing is written)
 * watch  --run ID [--tps N]           (stage 4: replays a run's main world with its rules panel)
 * runs
 * npc    --run ID --npc ID
 * year   --run ID --year N            (years count from 0)
 * evolve --config config/stage-3.yaml [--proposer mutation|model] [--rounds 15] [--at 1000] [--round-ticks 500]
 *        [--trial-ticks 2000] [--mutation-seed N] [--max-losses 2] [--min-gain 1.0]
 *        (stage 4: proposals judged round by round; the model comes from the rules_model section of the config)
 * </pre>
 */
@SpringBootApplication
public class HistoryMain implements ApplicationRunner {

    private final Chronicle chronicle;

    public HistoryMain(Chronicle chronicle) {
        this.chronicle = chronicle;
    }

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(HistoryMain.class);
        // Arguments are commands for this tool, not Spring properties.
        application.setAddCommandLineProperties(false);
        application.run(args);
    }

    @Override
    public void run(ApplicationArguments arguments) throws Exception {
        String[] raw = arguments.getSourceArgs();
        if (raw.length == 0) {
            System.out.println("Commands: run, resume, show, watch, evolve, runs, npc, year (see HistoryMain)");
            return;
        }
        Args args = new Args(Arrays.copyOfRange(raw, 1, raw.length));
        switch (raw[0]) {
            case "run" -> {
                String configPath = args.get("config").orElse("config/stage-3.yaml");
                AppConfig config = ConfigLoader.load(Path.of(configPath));
                long runId = chronicle.startRun(configPath, config.world().seed(), config.world().seasons().seasonTicks());
                simulate(runId, config, new World(config.world()), args);
            }
            case "resume" -> {
                long saveId = Long.parseLong(args.get("save").orElseThrow(() -> new IllegalArgumentException("--save ID")));
                Chronicle.Save save = chronicle.load(saveId).orElseThrow(() -> new IllegalArgumentException("No save " + saveId));
                Chronicle.Run run = chronicle.run(save.runId()).orElseThrow();
                AppConfig config = ConfigLoader.load(Path.of(run.configPath()));
                System.out.printf("Resuming run %d from tick %d%n", run.id(), save.tick());
                chronicle.rewind(run.id(), save.tick());
                simulate(run.id(), config, World.restore(config.world(), save.state()), args);
            }
            case "show" -> {
                long saveId = Long.parseLong(args.get("save").orElseThrow(() -> new IllegalArgumentException("--save ID")));
                Chronicle.Save save = chronicle.load(saveId).orElseThrow(() -> new IllegalArgumentException("No save " + saveId));
                Chronicle.Run run = chronicle.run(save.runId()).orElseThrow();
                AppConfig config = ConfigLoader.load(Path.of(run.configPath()));
                System.out.printf("Showing run %d from tick %d%n", run.id(), save.tick());
                List<String> viewArgs = new ArrayList<>(List.of("--config", run.configPath()));
                for (String name : List.of("tps", "snapshot", "snapshot-tick")) {
                    args.get(name).ifPresent(value -> viewArgs.addAll(List.of("--" + name, value)));
                }
                // The window only watches: the chronicle keeps the run as it was saved.
                ShowMain.show(World.restore(config.world(), save.state()), viewArgs.toArray(String[]::new));
            }
            case "evolve" -> {
                String configPath = args.get("config").orElse("config/stage-3.yaml");
                AppConfig config = ConfigLoader.load(Path.of(configPath));
                long runId = chronicle.startRun(configPath, config.world().seed(), config.world().seasons().seasonTicks());
                evolve(runId, config, args);
            }
            case "watch" -> {
                long runId = id(args, "run");
                Chronicle.Run run = chronicle.run(runId).orElseThrow(() -> new IllegalArgumentException("No run " + runId));
                AppConfig config = ConfigLoader.load(Path.of(run.configPath()));
                RulesTimeline timeline = RulesTimeline.load(chronicle, runId, config.world().population());
                List<String> viewArgs = new ArrayList<>(List.of("--config", run.configPath()));
                for (String name : List.of("tps", "snapshot", "snapshot-tick")) {
                    args.get(name).ifPresent(value -> viewArgs.addAll(List.of("--" + name, value)));
                }
                World world = new World(config.world());
                // The replay is the run itself: same seed, same brains, the rules switched at the ticks the
                // judge accepted them. The window only shows the panel's text.
                ShowMain.show(world, viewArgs.toArray(String[]::new),
                        new ShowMain.Extras(inner -> timeline.scheduled(inner, world), timeline::panel));
            }
            case "runs" -> chronicle.runs().forEach(run -> System.out.printf("run %d: %s, seed %d%n",
                    run.id(), run.configPath(), run.seed()));
            case "npc" -> chronicle.npcHistory(id(args, "run"), (int) id(args, "npc"))
                    .forEach(event -> System.out.println(describe(event)));
            case "year" -> System.out.println(chronicle.year(id(args, "run"), id(args, "year")));
            default -> throw new IllegalArgumentException("Unknown command: " + raw[0]);
        }
    }

    /**
     * Stage 4: runs the main world to {@code --at}, then round by round proposes a random change of the
     * rules, lets the judge decide on fresh seeds and moves on one round under the rules that won. At the
     * end the rules it arrived at face the starting rules from the starting state, on seeds 1-8, which no
     * round used.
     */
    private void evolve(long runId, AppConfig config, Args args) throws Exception {
        int rounds = args.get("rounds").map(Integer::parseInt).orElse(15);
        long at = args.get("at").map(Long::parseLong).orElse(1000L);
        int roundTicks = args.get("round-ticks").map(Integer::parseInt).orElse(500);
        int trialTicks = args.get("trial-ticks").map(Integer::parseInt).orElse(Judge.Settings.DEFAULT.trialTicks());
        int maxLosses = args.get("max-losses").map(Integer::parseInt).orElse(Judge.Settings.DEFAULT.maxLosses());
        double minGain = args.get("min-gain").map(Double::parseDouble).orElse(Judge.Settings.DEFAULT.minMeanGain());
        long mutationSeed = args.get("mutation-seed").map(Long::parseLong).orElse(config.world().seed());
        WorldConfig worldConfig = config.world();

        try (GrpcBrain brain = GrpcBrain.connect(config.brainAddress());
                ChronicleWriter writer = new ChronicleWriter(chronicle, runId, 500)) {
            World world = new World(worldConfig);
            world.addListener(writer);
            Simulation simulation = new Simulation(world, brain);
            for (long tick = 0; tick < at && world.population() > 0; tick++) {
                simulation.tick();
            }
            WorldState startState = world.exportState();
            RuleSet startRules = world.rules();
            GrpcTrials trials = new GrpcTrials(brain);
            Evolution.Referee referee = (start, current, candidate, round) -> new Judge(worldConfig, trials,
                    new Judge.Settings(trialTicks, seeds(1000L * (round + 1) + 1), maxLosses, minGain))
                    .judge(start, current, candidate);
            System.out.printf(Locale.ROOT, "Run %d: start at tick %d, population %d, stored food %d%n",
                    runId, world.tick(), world.population(), world.storedFood());

            RuleMutator mutator = new RuleMutator(mutationSeed, worldConfig.population());
            String proposerName = args.get("proposer").orElse("mutation");
            Proposer proposer = switch (proposerName) {
                case "mutation" -> Proposer.mutations(mutator);
                case "model" -> new ModelProposer(new LanguageModelClient(ModelSettings.load(Path.of(configPath(args)))),
                        chronicle, runId, worldConfig.population(), mutator, writer::sync);
                default -> throw new IllegalArgumentException("--proposer is mutation or model");
            };
            RuleSet last = new Evolution(chronicle, runId, proposer, referee, roundTicks).run(world, simulation, rounds,
                    round -> System.out.printf(Locale.ROOT, "round %2d  tick %5d  %-8s  %-8s  better %d worse %d  gain %+6.2f  %s%s%n",
                            round.round(), round.tick(), round.proposal().source().name().toLowerCase(Locale.ROOT),
                            round.verdict().accepted() ? "accepted" : "rejected", round.verdict().wins(),
                            round.verdict().losses(),
                            round.verdict().meanGain(), oneLine(round.candidate().justification()),
                            round.proposal().note().isEmpty() ? "" : "  [" + round.proposal().note() + "]"));

            System.out.println("Rules at the end: " + RuleSetJson.write(last));
            // The settlement's main brains are at the end of the run now; the final comparison needs them
            // as they were at the start, so it runs from a fresh main world brought to the same tick.
            Judge.Verdict verdict = finalComparison(config, startState, startRules, last, trialTicks, maxLosses, minGain);
            System.out.printf(Locale.ROOT, "Final rules against the starting ones on unseen seeds 1-8: %s, better in %d, "
                            + "worse in %d of %d, mean gain %+.2f%n", verdict.accepted() ? "better" : "not clearly better",
                    verdict.wins(), verdict.losses(), verdict.trials().size(), verdict.meanGain());
            for (Judge.Trial trial : verdict.trials()) {
                System.out.printf(Locale.ROOT, "  seed %d  start rules %.2f  final rules %.2f%n",
                        trial.seed(), trial.currentScore(), trial.candidateScore());
            }
        }
    }

    private Judge.Verdict finalComparison(AppConfig config, WorldState startState, RuleSet startRules, RuleSet last,
            int trialTicks, int maxLosses, double minGain) throws Exception {
        try (GrpcBrain brain = GrpcBrain.connect(config.brainAddress())) {
            World world = new World(config.world());
            world.setRules(startRules);
            Simulation simulation = new Simulation(world, brain);
            while (world.tick() < startState.tick() && world.population() > 0) {
                simulation.tick();
            }
            WorldState again = world.exportState();
            if (!again.equals(startState)) {
                throw new IllegalStateException("The main world did not reach the same state again at tick "
                        + startState.tick() + ": the run is not reproducible");
            }
            return new Judge(config.world(), new GrpcTrials(brain), new Judge.Settings(trialTicks, seeds(1), maxLosses, minGain))
                    .judge(again, startRules, last);
        }
    }

    private static String configPath(Args args) {
        return args.get("config").orElse("config/stage-3.yaml");
    }

    private static String oneLine(String text) {
        String flat = text.replace('\n', ' ');
        return flat.length() <= 160 ? flat : flat.substring(0, 160) + "...";
    }

    private static List<Long> seeds(long first) {
        return java.util.stream.LongStream.range(first, first + 8).boxed().toList();
    }

    private void simulate(long runId, AppConfig config, World world, Args args) throws Exception {
        long ticks = args.get("ticks").map(Long::parseLong).orElse(config.trainingTicks());
        long saveEvery = args.get("save-every").map(Long::parseLong).orElse(0L);
        try (GrpcBrain brain = GrpcBrain.connect(config.brainAddress());
                ChronicleWriter writer = new ChronicleWriter(chronicle, runId, 500)) {
            world.addListener(writer);
            Simulation simulation = new Simulation(world, brain);
            long start = System.nanoTime();
            for (long i = 0; i < ticks && world.population() > 0; i++) {
                simulation.tick();
                if (saveEvery > 0 && world.tick() % saveEvery == 0) {
                    long saveId = chronicle.save(runId, world.exportState());
                    System.out.printf("Saved tick %d as save %d%n", world.tick(), saveId);
                }
            }
            double seconds = (System.nanoTime() - start) / 1e9;
            System.out.printf(Locale.ROOT, "Run %d: now at tick %d, population %d (%.1f s)%n",
                    runId, world.tick(), world.population(), seconds);
        }
    }

    private static long id(Args args, String name) {
        return Long.parseLong(args.get(name).orElseThrow(() -> new IllegalArgumentException("--" + name + " is required")));
    }

    private static String describe(ChronicleEvent event) {
        StringBuilder text = new StringBuilder("tick " + event.tick() + " " + event.kind());
        if (event.npcAge() != null) {
            text.append(", age ").append(event.npcAge());
        }
        if (event.value() != null) {
            text.append(", value ").append(event.value());
        }
        if (event.x() != null) {
            text.append(" at (").append(event.x()).append(", ").append(event.y()).append(')');
        }
        if (event.detail() != null) {
            text.append(", ").append(event.detail());
        }
        return text.toString();
    }
}
