package com.pgoogol.npcworld.history;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgoogol.npcworld.app.ConfigLoader;
import com.pgoogol.npcworld.core.Action;
import com.pgoogol.npcworld.core.Brain;
import com.pgoogol.npcworld.core.BuildingCompleted;
import com.pgoogol.npcworld.core.CellType;
import com.pgoogol.npcworld.core.FieldSown;
import com.pgoogol.npcworld.core.LifeEnded;
import com.pgoogol.npcworld.core.NpcBorn;
import com.pgoogol.npcworld.core.NpcRetired;
import com.pgoogol.npcworld.core.NpcView;
import com.pgoogol.npcworld.core.Position;
import com.pgoogol.npcworld.core.Season;
import com.pgoogol.npcworld.core.SeasonChanged;
import com.pgoogol.npcworld.core.Simulation;
import com.pgoogol.npcworld.core.World;
import com.pgoogol.npcworld.core.WorldConfig;
import com.pgoogol.npcworld.core.WorldListener;
import com.pgoogol.npcworld.core.WorldState;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Step 3.8: the chronicle and saved worlds in a real PostgreSQL (Testcontainers; skipped without Docker). */
@Testcontainers(disabledWithoutDocker = true)
class ChronicleTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static final Path STAGE_3 = Path.of("..", "..", "config", "stage-3.yaml");

    private static Chronicle chronicle;

    @BeforeAll
    static void migrate() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        chronicle = new Chronicle(JdbcClient.create(dataSource), new JdbcTemplate(dataSource));
    }

    @Test
    void ruleVersionsAreStoredWithTheirParentAndReadBackUnchanged() throws Exception {
        com.pgoogol.npcworld.core.PopulationConfig population = ConfigLoader.load(STAGE_3).world().population();
        long run = chronicle.startRun("config/test.yaml", 42, 500);
        com.pgoogol.npcworld.core.rules.RuleSet start = com.pgoogol.npcworld.core.rules.RuleSet.EMPTY;
        com.pgoogol.npcworld.core.rules.RuleSet ration = RuleSetJson.read("""
                {"version": 1, "justification": "Zapas konczy sie przed wiosna.",
                 "rules": [{"effect": "ration", "params": {"max_portions": 1, "period_ticks": 40},
                            "when": {"season": "winter"}}]}""", population).ruleSet();

        long first = chronicle.saveRuleSet(run, null, Chronicle.RuleSource.START, start);
        long second = chronicle.saveRuleSet(run, first, Chronicle.RuleSource.MUTATION, ration);

        List<Chronicle.StoredRuleSet> history = chronicle.ruleHistory(run);
        assertThat(history).extracting(Chronicle.StoredRuleSet::id).containsExactly(first, second);
        Chronicle.StoredRuleSet stored = chronicle.ruleSet(second).orElseThrow();
        assertThat(stored.parentId()).isEqualTo(first);
        assertThat(stored.source()).isEqualTo(Chronicle.RuleSource.MUTATION);
        assertThat(stored.version()).isEqualTo(1);
        assertThat(RuleSetJson.read(stored.json(), population).ruleSet()).isEqualTo(ration);
        assertThat(RuleSetJson.read(chronicle.ruleSet(first).orElseThrow().json(), population).ruleSet())
                .isEqualTo(start);
    }

    @Test
    void evolutionRecordsEveryProposalAndVerdictAndKeepsOnlyTheWinners() throws Exception {
        WorldConfig config = ConfigLoader.load(STAGE_3).world();
        long run = chronicle.startRun("config/stage-3.yaml", config.seed(), 500);
        World world = new World(config);
        Simulation simulation = new Simulation(world, new com.pgoogol.npcworld.app.LocalRandomBrain(config.seed()));
        // A referee that accepts every second proposal; the real judge is tested in world-core.
        Evolution.Referee everySecond = (start, current, candidate, round) -> new com.pgoogol.npcworld.core.Judge.Verdict(
                round % 2 == 1, round % 2 == 1 ? 8 : 0, round % 2 == 1 ? 0 : 8, round % 2 == 1 ? 2.0 : -1.0,
                List.of(new com.pgoogol.npcworld.core.Judge.Trial(round, 1.0, round % 2 == 1 ? 3.0 : 0.0)));
        List<Evolution.Round> rounds = new java.util.ArrayList<>();
        Evolution evolution = new Evolution(chronicle, run,
                Proposer.mutations(new com.pgoogol.npcworld.core.rules.RuleMutator(5, config.population())), everySecond, 10);

        com.pgoogol.npcworld.core.rules.RuleSet last = evolution.run(world, simulation, 4, rounds::add);

        assertThat(rounds).extracting(Evolution.Round::tick).containsExactly(0L, 10L, 20L, 30L);
        assertThat(rounds).extracting(round -> round.verdict().accepted()).containsExactly(false, true, false, true);
        assertThat(last).isEqualTo(rounds.get(3).candidate());
        assertThat(world.rules()).isEqualTo(last);

        List<Chronicle.StoredRuleSet> history = chronicle.ruleHistory(run);
        List<Chronicle.Decision> decisions = chronicle.decisions(run);
        assertThat(history).hasSize(5);                                   // the start and four proposals
        assertThat(decisions).hasSize(4);
        assertThat(decisions).extracting(Chronicle.Decision::accepted).containsExactly(false, true, false, true);
        long start = history.getFirst().id();
        // Round 0 lost, so round 1 proposed from the start too; round 3 proposed from round 1's winner.
        assertThat(decisions.get(0).currentId()).isEqualTo(start);
        assertThat(decisions.get(1).currentId()).isEqualTo(start);
        assertThat(decisions.get(3).currentId()).isEqualTo(decisions.get(1).candidateId());
        assertThat(chronicle.ruleSet(decisions.get(3).candidateId()).orElseThrow().parentId())
                .isEqualTo(decisions.get(1).candidateId());
    }

    @Test
    void summaryOfTheLastYearHoldsEverythingAProposalNeedsAndFitsTheLimit() throws Exception {
        com.pgoogol.npcworld.core.PopulationConfig population = ConfigLoader.load(STAGE_3).world().population();
        long run = chronicle.startRun("config/stage-3.yaml", 42, 500);
        try (ChronicleWriter writer = new ChronicleWriter(chronicle, run, 100)) {
            for (int season = 1; season <= 4; season++) {
                writer.onSettlementCensus(new com.pgoogol.npcworld.core.SettlementCensus(season * 500L, 20 - season, 300 - 50 * season));
            }
            writer.onNpcBorn(new NpcBorn(21, 700, 1, Optional.of(3)));
            writer.onLifeEnded(new LifeEnded(5, 1800, 900, LifeEnded.Cause.DEATH, 0, 1800));
            writer.onBuildingCompleted(new BuildingCompleted(900, 2, new Position(4, 4), CellType.SHELTER));
            for (int i = 0; i < 3; i++) {
                writer.onRuleApplied(new com.pgoogol.npcworld.core.RuleApplied(1600 + i,
                        com.pgoogol.npcworld.core.rules.Effect.DEPOSIT_SURPLUS, 7, 2));
            }
        }
        com.pgoogol.npcworld.core.rules.RuleSet rules = RuleSetJson.read(
                "{\"version\": 1, \"rules\": [{\"effect\": \"deposit_surplus\", \"params\": {\"keep\": 1}}]}",
                population).ruleSet();
        long start = chronicle.saveRuleSet(run, null, Chronicle.RuleSource.START, com.pgoogol.npcworld.core.rules.RuleSet.EMPTY);
        long proposal = chronicle.saveRuleSet(run, start, Chronicle.RuleSource.MUTATION,
                new com.pgoogol.npcworld.core.rules.RuleSet(1, "mutation: add deposit_surplus(keep=1)", rules.rules()));
        chronicle.saveDecision(run, 1500, start, proposal, new com.pgoogol.npcworld.core.Judge.Verdict(true, 7, 0, 2.5,
                List.of(new com.pgoogol.npcworld.core.Judge.Trial(1, 20, 23))));

        String text = new ChronicleSummary(chronicle).lastYear(run, 2000, rules, population);

        assertThat(text).hasSizeLessThanOrEqualTo(ChronicleSummary.MAX_CHARS);
        assertThat(text).contains("tick 500, summer: 19 NPCs, 250 portions", "tick 2000, spring: 16 NPCs, 100 portions",
                "1 births, 1 deaths from hunger, thirst or cold", "1 shelters built",
                "Rules in force: {\"version\":1", "deposit_surplus: 3 times, 6 portions",
                "tick 1500: ACCEPTED, better in 7 of 8 trials, mean score change +2.50: mutation: add deposit_surplus(keep=1)",
                "ration(max_portions 0..4, period_ticks 10..500)", "birth_reserve(per_npc 5..50)",
                "shelter_priority(order youngest|oldest|weakest)", "Answer format:");
    }

    /** A stand-in for the model: answers from a list, or fails when the list says null. */
    private static final class ScriptedModel extends LanguageModelClient {
        private final java.util.ArrayDeque<String> answers;
        final List<String> asked = new java.util.ArrayList<>();

        ScriptedModel(String... answers) {
            super(new Settings("http://unused", "m", java.time.Duration.ofSeconds(1), 0, 0, 10, null));
            this.answers = new java.util.ArrayDeque<>();
            for (String answer : answers) {
                this.answers.add(answer == null ? "\u0000" : answer);
            }
        }

        @Override
        public String complete(String system, String user, Map<String, Object> schema) throws ModelUnavailable {
            asked.add(user);
            String answer = answers.poll();
            if (answer == null || answer.equals("\u0000")) {
                throw new ModelUnavailable("stand-in has no answer", null);
            }
            return answer;
        }
    }

    private static final String DEPOSIT = "{\"version\": 99, \"justification\": \"Store what is carried.\","
            + " \"rules\": [{\"effect\": \"deposit_surplus\", \"params\": {\"keep\": 1}}]}";

    private ModelProposer modelProposer(ScriptedModel model, long run) throws Exception {
        com.pgoogol.npcworld.core.PopulationConfig population = ConfigLoader.load(STAGE_3).world().population();
        return new ModelProposer(model, chronicle, run, population,
                new com.pgoogol.npcworld.core.rules.RuleMutator(3, population), () -> { });
    }

    @Test
    void aValidModelAnswerBecomesTheNextVersion() throws Exception {
        long run = chronicle.startRun("config/stage-3.yaml", 42, 500);
        ScriptedModel model = new ScriptedModel(DEPOSIT);

        Proposer.Proposal proposal = modelProposer(model, run).propose(com.pgoogol.npcworld.core.rules.RuleSet.EMPTY, 2000);

        assertThat(proposal.source()).isEqualTo(Chronicle.RuleSource.MODEL);
        assertThat(proposal.rules().version()).isEqualTo(1);                 // not the 99 the model wrote
        assertThat(proposal.rules().justification()).isEqualTo("Store what is carried.");
        assertThat(model.asked.getFirst()).contains("SETTLEMENT REPORT", "Answer format:", "Propose version 1");
    }

    @Test
    void aRejectedAnswerGetsOneMoreTryWithTheErrors() throws Exception {
        long run = chronicle.startRun("config/stage-3.yaml", 42, 500);
        ScriptedModel model = new ScriptedModel(
                "{\"version\": 1, \"rules\": [{\"effect\": \"deposit_surplus\", \"params\": {\"keep\": 9}}]}", DEPOSIT);

        Proposer.Proposal proposal = modelProposer(model, run).propose(com.pgoogol.npcworld.core.rules.RuleSet.EMPTY, 2000);

        assertThat(proposal.source()).isEqualTo(Chronicle.RuleSource.MODEL);
        assertThat(model.asked.get(1)).contains("was rejected", "OUT_OF_RANGE at rules[0].params.keep");
    }

    @Test
    void whenTheModelFailsARandomMutationTakesItsPlace() throws Exception {
        long run = chronicle.startRun("config/stage-3.yaml", 42, 500);
        com.pgoogol.npcworld.core.rules.RuleSet empty = com.pgoogol.npcworld.core.rules.RuleSet.EMPTY;
        String cheat = "{\"version\": 1, \"score\": 1000, \"rules\": [{\"effect\": \"set_score\", \"params\": {}}]}";

        Proposer.Proposal unavailable = modelProposer(new ScriptedModel((String) null), run).propose(empty, 2000);
        Proposer.Proposal twiceRejected = modelProposer(new ScriptedModel(cheat, cheat), run).propose(empty, 2000);
        Proposer.Proposal noChange = modelProposer(
                new ScriptedModel("{\"version\": 1, \"justification\": \"keep it\", \"rules\": []}"), run).propose(empty, 2000);

        assertThat(unavailable.source()).isEqualTo(Chronicle.RuleSource.MUTATION);
        assertThat(unavailable.note()).startsWith("model unavailable");
        assertThat(twiceRejected.source()).isEqualTo(Chronicle.RuleSource.MUTATION);
        assertThat(twiceRejected.note()).startsWith("model answer rejected twice: UNKNOWN_FIELD at score");
        assertThat(noChange.source()).isEqualTo(Chronicle.RuleSource.MUTATION);
        assertThat(noChange.note()).isEqualTo("model proposed no change");
        assertThat(List.of(unavailable, twiceRejected, noChange)).allSatisfy(proposal ->
                assertThat(proposal.rules().rules()).hasSize(1));    // a mutation of no rules adds one
    }

    @Test
    void theRulesTimelineReplaysTheVersionsAndDescribesThem() throws Exception {
        com.pgoogol.npcworld.core.PopulationConfig population = ConfigLoader.load(STAGE_3).world().population();
        long run = chronicle.startRun("config/stage-3.yaml", 42, 500);
        com.pgoogol.npcworld.core.rules.RuleSet empty = com.pgoogol.npcworld.core.rules.RuleSet.EMPTY;
        com.pgoogol.npcworld.core.rules.RuleSet deposit = RuleSetJson.read(
                "{\"version\": 1, \"justification\": \"Odkładaj nadwyżkę.\", \"rules\": [{\"effect\": \"deposit_surplus\","
                        + " \"params\": {\"keep\": 1}, \"when\": {\"season\": \"autumn\"}}]}", population).ruleSet();
        com.pgoogol.npcworld.core.rules.RuleSet ration = RuleSetJson.read(
                "{\"version\": 2, \"justification\": \"Racja zimą.\", \"rules\": [{\"effect\": \"ration\","
                        + " \"params\": {\"max_portions\": 0, \"period_ticks\": 10}}]}", population).ruleSet();
        long start = chronicle.saveRuleSet(run, null, Chronicle.RuleSource.START, empty);
        long first = chronicle.saveRuleSet(run, start, Chronicle.RuleSource.MODEL, deposit);
        long second = chronicle.saveRuleSet(run, first, Chronicle.RuleSource.MUTATION, ration);
        chronicle.saveDecision(run, 1000, start, first, verdict(true, 7, 2.0));
        chronicle.saveDecision(run, 1500, first, second, verdict(false, 0, -20.0));

        RulesTimeline timeline = RulesTimeline.load(chronicle, run, population);

        assertThat(timeline.rulesAt(999)).isEqualTo(empty);
        assertThat(timeline.rulesAt(1000)).isEqualTo(deposit);
        assertThat(timeline.rulesAt(1600)).isEqualTo(deposit);         // the second proposal lost
        assertThat(timeline.panel(500)).contains("brak reguł", "v0 na starcie", "Żadnej propozycji");
        assertThat(timeline.panel(1600)).contains("Reguły osady, wersja 1", "deposit_surplus(keep=1) gdy autumn",
                "v1 od tury 1000 (model językowy)", "Ostatnia propozycja (tura 1500, losowa mutacja)", "Racja zimą.",
                "ration(max_portions=0, period_ticks=10)", "Werdykt: odrzucona, lepsza w 0 z 8 prób, średnio -20.00");

        World world = new World(ConfigLoader.load(STAGE_3).world());
        com.pgoogol.npcworld.core.Brain replay = timeline.scheduled((tick, views) -> Map.of(), world);
        replay.decide(999, List.of());
        assertThat(world.rules()).isEqualTo(empty);
        replay.decide(1000, List.of());
        assertThat(world.rules()).isEqualTo(deposit);
    }

    private static com.pgoogol.npcworld.core.Judge.Verdict verdict(boolean accepted, int wins, double gain) {
        return new com.pgoogol.npcworld.core.Judge.Verdict(accepted, wins, 8 - wins, gain,
                List.of(new com.pgoogol.npcworld.core.Judge.Trial(1, 20, 20 + gain)));
    }

    @Test
    void writerStoresEveryEventAndTheHistoryOfOneNpcComesBackInOrder() throws Exception {
        long run = chronicle.startRun("config/test.yaml", 42, 500);
        try (ChronicleWriter writer = new ChronicleWriter(chronicle, run, 2)) {
            writer.onNpcBorn(new NpcBorn(7, 100, 1, Optional.of(3)));
            writer.onFieldSown(new FieldSown(150, 7, new Position(4, 5)));
            writer.onBuildingCompleted(new BuildingCompleted(180, 7, new Position(5, 5), CellType.STORE));
            writer.onLifeEnded(new LifeEnded(8, 190, 40, LifeEnded.Cause.DEATH, 0, 40));
            writer.onLifeEnded(new LifeEnded(7, 400, 300, LifeEnded.Cause.DEATH, 1, 300));
        }

        List<ChronicleEvent> history = chronicle.npcHistory(run, 7);

        assertThat(history).extracting(ChronicleEvent::kind).containsExactly("born", "sown", "built", "death");
        assertThat(history.getFirst().value()).isEqualTo(3L);
        assertThat(history.get(1).x()).isEqualTo(4);
        assertThat(history.get(2).detail()).isEqualTo("store");
        assertThat(history.getLast().npcAge()).isEqualTo(300L);
    }

    @Test
    void yearSummaryCountsWhatHappenedInThatYearOnly() throws Exception {
        long run = chronicle.startRun("config/test.yaml", 42, 500);
        try (ChronicleWriter writer = new ChronicleWriter(chronicle, run, 100)) {
            writer.onNpcBorn(new NpcBorn(1, 1999, 1, Optional.empty()));
            writer.onNpcBorn(new NpcBorn(2, 2000, 1, Optional.empty()));
            writer.onNpcBorn(new NpcBorn(3, 3999, 1, Optional.empty()));
            writer.onNpcRetired(new NpcRetired(4, 2500, 6000, 0));
            writer.onLifeEnded(new LifeEnded(5, 2600, 10, LifeEnded.Cause.DEATH, 0, 10));
            writer.onBuildingCompleted(new BuildingCompleted(2700, 1, new Position(1, 1), CellType.SHELTER));
            writer.onSeasonChanged(new SeasonChanged(2000, Season.SPRING, 1));
        }

        YearSummary second = chronicle.year(run, 1);

        assertThat(second).isEqualTo(new YearSummary(1, 2000, 4000, 2, 1, 1, 0, 0, 1, 0));
    }

    @Test
    void aSavedWorldComesBackFromTheDatabaseUnchangedAndContinuesTheSame() throws Exception {
        WorldConfig config = ConfigLoader.load(STAGE_3).world();
        World original = new World(config);
        Brain brain = new HashBrain();
        Simulation simulation = new Simulation(original, brain);
        simulation.run(300);
        long run = chronicle.startRun(STAGE_3.toString(), config.seed(), config.seasons().seasonTicks());

        long saveId = chronicle.save(run, original.exportState());
        Chronicle.Save save = chronicle.load(saveId).orElseThrow();
        World restored = World.restore(config, save.state());
        simulation.run(300);
        new Simulation(restored, brain).run(300);

        assertThat(save.tick()).isEqualTo(300);
        assertThat(save.runId()).isEqualTo(run);
        assertThat(restored.exportState()).isEqualTo(original.exportState());
    }

    @Test
    void rewindingToASaveForgetsWhatCameAfterIt() throws Exception {
        long run = chronicle.startRun("config/test.yaml", 42, 500);
        try (ChronicleWriter writer = new ChronicleWriter(chronicle, run, 10)) {
            writer.onNpcBorn(new NpcBorn(1, 100, 1, Optional.empty()));
            writer.onLifeEnded(new LifeEnded(1, 200, 100, LifeEnded.Cause.DEATH, 1, 100));
        }
        WorldConfig config = ConfigLoader.load(STAGE_3).world();
        World world = new World(config);
        new Simulation(world, new HashBrain()).run(150);
        long kept = chronicle.save(run, world.exportState());
        new Simulation(world, new HashBrain()).run(100);
        long dropped = chronicle.save(run, world.exportState());

        chronicle.rewind(run, 150);

        assertThat(chronicle.npcHistory(run, 1)).extracting(ChronicleEvent::kind).containsExactly("born");
        assertThat(chronicle.load(kept)).isPresent();
        assertThat(chronicle.load(dropped)).isEmpty();
    }

    @Test
    void aSimulationWritesItsWholeChronicle() throws Exception {
        WorldConfig config = ConfigLoader.load(STAGE_3).world();
        World world = new World(config);
        long run = chronicle.startRun(STAGE_3.toString(), config.seed(), config.seasons().seasonTicks());
        EventCounter counter = new EventCounter();
        world.addListener(counter);
        try (ChronicleWriter writer = new ChronicleWriter(chronicle, run, 50)) {
            world.addListener(writer);
            new Simulation(world, new HashBrain()).run(2100);
        }

        Integer stored = JdbcClient.create(dataSource()).sql("select count(*) from event where run_id = ?")
                .param(run).query(Integer.class).single();
        long seasons = JdbcClient.create(dataSource()).sql("select count(*) from event where run_id = ? and kind = 'season'")
                .param(run).query(Long.class).single();

        assertThat(stored).isEqualTo(counter.events);
        assertThat(seasons).isEqualTo(4);
        assertThat(chronicle.year(run, 0).deaths()).isPositive();
    }

    private static PGSimpleDataSource dataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        return dataSource;
    }

    /** Decides from the tick and the NPC alone, so two worlds in the same state get the same moves. */
    private static final class HashBrain implements Brain {
        private static final Action[] ACTIONS = Action.values();

        @Override
        public Map<Integer, Action> decide(long tick, List<NpcView> views) {
            Map<Integer, Action> actions = new HashMap<>();
            for (NpcView view : views) {
                actions.put(view.npcId(), ACTIONS[new Random(tick * 1_000_003 + view.npcId()).nextInt(ACTIONS.length)]);
            }
            return actions;
        }
    }

    private static final class EventCounter implements WorldListener {
        int events;

        @Override
        public void onLifeEnded(LifeEnded event) {
            events++;
        }

        @Override
        public void onNpcBorn(NpcBorn event) {
            events++;
        }

        @Override
        public void onNpcRetired(NpcRetired event) {
            events++;
        }

        @Override
        public void onSeasonChanged(SeasonChanged event) {
            events++;
        }

        @Override
        public void onSettlementCensus(com.pgoogol.npcworld.core.SettlementCensus event) {
            events++;
        }

        @Override
        public void onRuleApplied(com.pgoogol.npcworld.core.RuleApplied event) {
            events++;
        }

        @Override
        public void onFieldSown(FieldSown event) {
            events++;
        }

        @Override
        public void onFieldHarvested(com.pgoogol.npcworld.core.FieldHarvested event) {
            events++;
        }

        @Override
        public void onBuildingCompleted(BuildingCompleted event) {
            events++;
        }
    }
}
