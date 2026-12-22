package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.WorldState;
import com.pgoogol.npcworld.core.rules.RuleSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import tools.jackson.databind.json.JsonMapper;

/** The chronicle in PostgreSQL: runs, their events and their saved world states. */
public class Chronicle {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public Chronicle(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    /** A saved state with the run it belongs to. */
    public record Save(long id, long runId, long tick, WorldState state) {
    }

    /** A run as stored in the chronicle. */
    public record Run(long id, String configPath, long seed, int seasonTicks) {
    }

    public long startRun(String configPath, long seed, int seasonTicks) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("insert into run (config_path, seed, season_ticks) values (?, ?, ?)")
                .params(configPath, seed, seasonTicks)
                .update(key, "id");
        return key.getKey().longValue();
    }

    public Optional<Run> run(long runId) {
        return jdbc.sql("select id, config_path, seed, season_ticks from run where id = ?")
                .param(runId)
                .query((rs, row) -> new Run(rs.getLong("id"), rs.getString("config_path"), rs.getLong("seed"),
                        rs.getInt("season_ticks")))
                .optional();
    }

    public List<Run> runs() {
        return jdbc.sql("select id, config_path, seed, season_ticks from run order by id")
                .query((rs, row) -> new Run(rs.getLong("id"), rs.getString("config_path"), rs.getLong("seed"),
                        rs.getInt("season_ticks")))
                .list();
    }

    /** Writes a batch of events in one round trip. */
    public void append(long runId, List<ChronicleEvent> events) {
        template.batchUpdate(
                "insert into event (run_id, tick, kind, npc_id, generation, npc_age, value, x, y, detail) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                events, events.size(), (statement, event) -> {
                    statement.setLong(1, runId);
                    statement.setLong(2, event.tick());
                    statement.setString(3, event.kind());
                    statement.setObject(4, event.npcId());
                    statement.setObject(5, event.generation());
                    statement.setObject(6, event.npcAge());
                    statement.setObject(7, event.value());
                    statement.setObject(8, event.x());
                    statement.setObject(9, event.y());
                    statement.setString(10, event.detail());
                });
    }

    /** Everything that happened to one NPC, in order. */
    public List<ChronicleEvent> npcHistory(long runId, int npcId) {
        return jdbc.sql("select tick, kind, npc_id, generation, npc_age, value, x, y, detail from event "
                        + "where run_id = ? and npc_id = ? order by tick, id")
                .params(runId, npcId)
                .query(Chronicle::event)
                .list();
    }

    /** Counts of what happened in one year (years count from 0). */
    public YearSummary year(long runId, long year) {
        int seasonTicks = run(runId).orElseThrow(() -> new IllegalArgumentException("No run " + runId)).seasonTicks();
        long from = year * 4L * seasonTicks;
        long to = from + 4L * seasonTicks;
        Map<String, Long> counts = new java.util.HashMap<>();
        jdbc.sql("select case when kind = 'built' then 'built-' || detail else kind end as k, count(*) as n "
                        + "from event where run_id = ? and tick >= ? and tick < ? group by k")
                .params(runId, from, to)
                .query((rs, row) -> counts.put(rs.getString("k"), rs.getLong("n")))
                .list();
        return new YearSummary(year, from, to, count(counts, "born"), count(counts, "death"),
                count(counts, "old_age"), count(counts, "sown"), count(counts, "harvested"),
                count(counts, "built-shelter"), count(counts, "built-store"));
    }

    /**
     * Loading a save works like in a game: what the run recorded after the saved tick never happened.
     * Removes the events and saves of the run that come after {@code tick}.
     */
    public void rewind(long runId, long tick) {
        jdbc.sql("delete from event where run_id = ? and tick > ?").params(runId, tick).update();
        jdbc.sql("delete from world_save where run_id = ? and tick > ?").params(runId, tick).update();
    }

    public long save(long runId, WorldState state) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("insert into world_save (run_id, tick, state) values (?, ?, cast(? as jsonb))")
                .params(runId, state.tick(), JSON.writeValueAsString(state))
                .update(key, "id");
        return key.getKey().longValue();
    }

    public Optional<Save> load(long saveId) {
        return jdbc.sql("select id, run_id, tick, state from world_save where id = ?")
                .param(saveId)
                .query((rs, row) -> new Save(rs.getLong("id"), rs.getLong("run_id"), rs.getLong("tick"),
                        JSON.readValue(rs.getString("state"), WorldState.class)))
                .optional();
    }

    /** Where a version of the rules came from. */
    public enum RuleSource {
        START,
        MUTATION,
        MODEL,
        MANUAL;

        String column() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * A stored version of the rules. {@code json} is what the database returns; read it with
     * {@link RuleSetJson#read} to get the rule set back.
     */
    public record StoredRuleSet(long id, Long runId, Long parentId, int version, RuleSource source, String json) {
    }

    /**
     * Stores one version of a settlement's rules. Only a {@link RuleSet} can be stored, and a rule set
     * exists only after validation, so the history never holds a rule from outside the closed list.
     *
     * @param runId    the run the rules belong to; null for a set kept outside any run
     * @param parentId the version this one was proposed from; null for a starting set
     */
    public long saveRuleSet(Long runId, Long parentId, RuleSource source, RuleSet set) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("insert into rule_set (run_id, parent_id, version, source, justification, rules) "
                        + "values (?, ?, ?, ?, ?, cast(? as jsonb))")
                .params(runId, parentId, set.version(), source.column(), set.justification(), RuleSetJson.write(set))
                .update(key, "id");
        return key.getKey().longValue();
    }

    public Optional<StoredRuleSet> ruleSet(long id) {
        return jdbc.sql("select id, run_id, parent_id, version, source, rules from rule_set where id = ?")
                .param(id)
                .query(Chronicle::storedRuleSet)
                .optional();
    }

    /** Every version of a run's rules, oldest first. */
    public List<StoredRuleSet> ruleHistory(long runId) {
        return jdbc.sql("select id, run_id, parent_id, version, source, rules from rule_set "
                        + "where run_id = ? order by version, id")
                .param(runId)
                .query(Chronicle::storedRuleSet)
                .list();
    }

    /** The settlement at the start of a season (stage 4 census events). */
    public record Census(long tick, int population, long storedFood) {
    }

    /** What one rule did within a stretch of ticks: how many times and with how many portions. */
    public record RuleActivity(String effect, long times, long portions) {
    }

    /** A verdict with the justification of the proposal it judged. */
    public record DecisionSummary(long tick, boolean accepted, int wins, double meanGain, String justification) {
    }

    public List<Census> census(long runId, long fromTick, long toTick) {
        return jdbc.sql("select tick, value, detail from event where run_id = ? and kind = 'census' "
                        + "and tick >= ? and tick < ? order by tick")
                .params(runId, fromTick, toTick)
                .query((rs, row) -> new Census(rs.getLong("tick"), Integer.parseInt(rs.getString("detail")),
                        rs.getLong("value")))
                .list();
    }

    /** How many events of every kind (buildings by type: built-shelter, built-store) fall in the stretch. */
    public Map<String, Long> counts(long runId, long fromTick, long toTick) {
        Map<String, Long> counts = new java.util.TreeMap<>();
        jdbc.sql("select case when kind = 'built' then 'built-' || detail else kind end as k, count(*) as n "
                        + "from event where run_id = ? and tick >= ? and tick < ? and kind <> 'rule' group by k")
                .params(runId, fromTick, toTick)
                .query((rs, row) -> counts.put(rs.getString("k"), rs.getLong("n")))
                .list();
        return counts;
    }

    public List<RuleActivity> ruleActivity(long runId, long fromTick, long toTick) {
        return jdbc.sql("select detail, count(*) as times, coalesce(sum(value), 0) as portions from event "
                        + "where run_id = ? and kind = 'rule' and tick >= ? and tick < ? group by detail order by detail")
                .params(runId, fromTick, toTick)
                .query((rs, row) -> new RuleActivity(rs.getString("detail"), rs.getLong("times"), rs.getLong("portions")))
                .list();
    }

    /** The latest verdicts of a run, newest first, with what each proposal said about itself. */
    public List<DecisionSummary> recentDecisions(long runId, int limit) {
        return jdbc.sql("select d.tick, d.accepted, d.wins, d.mean_gain, r.justification from rule_decision d "
                        + "join rule_set r on r.id = d.candidate_id where d.run_id = ? order by d.tick desc, d.id desc limit ?")
                .params(runId, limit)
                .query((rs, row) -> new DecisionSummary(rs.getLong("tick"), rs.getBoolean("accepted"), rs.getInt("wins"),
                        rs.getDouble("mean_gain"), rs.getString("justification")))
                .list();
    }

    /** A verdict with everything about the proposal it judged: where it came from, why, and its rules (JSON). */
    public record DecisionDetail(long tick, boolean accepted, int wins, double meanGain, RuleSource source,
            String justification, String rulesJson) {
    }

    /** Every verdict of a run in order, with its proposal. */
    public List<DecisionDetail> decisionDetails(long runId) {
        return jdbc.sql("select d.tick, d.accepted, d.wins, d.mean_gain, r.source, r.justification, r.rules "
                        + "from rule_decision d join rule_set r on r.id = d.candidate_id where d.run_id = ? "
                        + "order by d.tick, d.id")
                .param(runId)
                .query((rs, row) -> new DecisionDetail(rs.getLong("tick"), rs.getBoolean("accepted"), rs.getInt("wins"),
                        rs.getDouble("mean_gain"), RuleSource.valueOf(rs.getString("source").toUpperCase(java.util.Locale.ROOT)),
                        rs.getString("justification"), rs.getString("rules")))
                .list();
    }

    /** A verdict of the judge as stored. */
    public record Decision(long id, long tick, long currentId, long candidateId, boolean accepted, int wins,
            double meanGain) {
    }

    /** Stores a verdict about two stored versions of the rules, with the scores of every trial. */
    public long saveDecision(long runId, long tick, long currentId, long candidateId,
            com.pgoogol.npcworld.core.Judge.Verdict verdict) {
        List<Map<String, Object>> trials = verdict.trials().stream()
                .map(trial -> Map.<String, Object>of("seed", trial.seed(), "current", trial.currentScore(),
                        "candidate", trial.candidateScore()))
                .toList();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("insert into rule_decision (run_id, tick, current_id, candidate_id, accepted, wins, losses, mean_gain, "
                        + "trials) values (?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb))")
                .params(runId, tick, currentId, candidateId, verdict.accepted(), verdict.wins(), verdict.losses(),
                        verdict.meanGain(), JSON.writeValueAsString(trials))
                .update(key, "id");
        return key.getKey().longValue();
    }

    /** Every verdict of a run, in order. */
    public List<Decision> decisions(long runId) {
        return jdbc.sql("select id, tick, current_id, candidate_id, accepted, wins, mean_gain from rule_decision "
                        + "where run_id = ? order by tick, id")
                .param(runId)
                .query((rs, row) -> new Decision(rs.getLong("id"), rs.getLong("tick"), rs.getLong("current_id"),
                        rs.getLong("candidate_id"), rs.getBoolean("accepted"), rs.getInt("wins"),
                        rs.getDouble("mean_gain")))
                .list();
    }

    private static StoredRuleSet storedRuleSet(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new StoredRuleSet(rs.getLong("id"), rs.getObject("run_id", Long.class),
                rs.getObject("parent_id", Long.class), rs.getInt("version"),
                RuleSource.valueOf(rs.getString("source").toUpperCase(java.util.Locale.ROOT)), rs.getString("rules"));
    }

    private static int count(Map<String, Long> counts, String key) {
        return counts.getOrDefault(key, 0L).intValue();
    }

    private static ChronicleEvent event(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new ChronicleEvent(rs.getLong("tick"), rs.getString("kind"),
                rs.getObject("npc_id", Integer.class), rs.getObject("generation", Integer.class),
                rs.getObject("npc_age", Long.class), rs.getObject("value", Long.class),
                rs.getObject("x", Integer.class), rs.getObject("y", Integer.class), rs.getString("detail"));
    }
}
