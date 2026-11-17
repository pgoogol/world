package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.rules.Effect;
import com.pgoogol.npcworld.core.rules.ParamSpec;
import com.pgoogol.npcworld.core.rules.RuleSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Stage 4: the last year of a settlement as text, for a language model that proposes rules. It holds the
 * numbers of every season, what happened, what each rule did, the rules in force, the latest verdicts and
 * the closed list a proposal must come from. It reads only the chronicle.
 */
public final class ChronicleSummary {

    /** Comfortably inside the context of a small local model, with room for the answer. */
    public static final int MAX_CHARS = 6000;
    private static final int RECENT_DECISIONS = 5;
    private static final int MAX_JUSTIFICATION = 200;
    private static final String[] SEASONS = {"spring", "summer", "autumn", "winter"};

    private static final Map<Effect, String> MEANING = Map.of(
            Effect.RATION, "a store hands each NPC at most max_portions portions per period_ticks ticks",
            Effect.DEPOSIT_SURPLUS, "an NPC standing on a store keeps `keep` portions and puts the rest in",
            Effect.SHELTER_PRIORITY, "who a full shelter protects from the cold first",
            Effect.BIRTH_RESERVE, "births wait until the stores hold per_npc portions per living NPC (plus the birth cost)",
            Effect.SHARE_FOOD, "an NPC carrying at least giver_min portions gives one to a neighbour with hunger >= hunger_at_least");

    private final Chronicle chronicle;

    public ChronicleSummary(Chronicle chronicle) {
        this.chronicle = chronicle;
    }

    /** The year that ended at {@code tick} (the four seasons before it). */
    public String lastYear(long runId, long tick, RuleSet rules, PopulationConfig population) {
        int seasonTicks = chronicle.run(runId).orElseThrow(() -> new IllegalArgumentException("No run " + runId))
                .seasonTicks();
        long from = Math.max(0, tick - 4L * seasonTicks);
        StringBuilder text = new StringBuilder();
        text.append(String.format(Locale.ROOT, "SETTLEMENT REPORT, ticks %d-%d (one year = %d ticks, a season = %d ticks)%n%n",
                from, tick, 4 * seasonTicks, seasonTicks));

        text.append("Start of each season (population, food in stores):\n");
        for (Chronicle.Census census : chronicle.census(runId, from, tick + 1)) {
            long seasonIndex = (census.tick() / seasonTicks) % 4;
            text.append(String.format(Locale.ROOT, "- tick %d, %s: %d NPCs, %d portions%n",
                    census.tick(), SEASONS[(int) seasonIndex], census.population(), census.storedFood()));
        }

        Map<String, Long> counts = chronicle.counts(runId, from, tick);
        text.append(String.format(Locale.ROOT, "%nEvents this year: %d births, %d deaths from hunger, thirst or cold, "
                        + "%d deaths of old age, %d fields sown, %d fields harvested, %d shelters built, %d stores built.%n",
                count(counts, "born"), count(counts, "death"), count(counts, "old_age"), count(counts, "sown"),
                count(counts, "harvested"), count(counts, "built-shelter"), count(counts, "built-store")));

        text.append("\nRules in force: ").append(RuleSetJson.write(rules)).append('\n');
        List<Chronicle.RuleActivity> activity = chronicle.ruleActivity(runId, from, tick);
        if (!activity.isEmpty()) {
            text.append("What the rules did this year:\n");
            for (Chronicle.RuleActivity rule : activity) {
                text.append(String.format(Locale.ROOT, "- %s: %d times, %d portions%n",
                        rule.effect(), rule.times(), rule.portions()));
            }
        }

        List<Chronicle.DecisionSummary> decisions = chronicle.recentDecisions(runId, RECENT_DECISIONS);
        if (!decisions.isEmpty()) {
            text.append("\nLatest proposals (newest first) and the judge's verdicts:\n");
            for (Chronicle.DecisionSummary decision : decisions) {
                text.append(String.format(Locale.ROOT, "- tick %d: %s, better in %d of 8 trials, mean score change %+.2f: %s%n",
                        decision.tick(), decision.accepted() ? "ACCEPTED" : "rejected", decision.wins(),
                        decision.meanGain(), shorten(decision.justification())));
            }
        }

        text.append("\nThe score of the settlement is the number of living NPCs plus stored food / 100. "
                + "A proposal is tried for one year on 8 seeds against the current rules; it wins when it is worse "
                + "on at most 2 of them and better by at least 1 on average.\n");
        text.append(catalog(population));
        return text.toString();
    }

    /** The closed list in words: every effect, its parameters and ranges, the conditions and the format. */
    static String catalog(PopulationConfig population) {
        StringBuilder text = new StringBuilder("\nA rule set may use only these effects, each at most once:\n");
        for (Effect effect : Effect.values()) {
            text.append("- ").append(effect.jsonName()).append('(');
            for (int index = 0; index < effect.params().size(); index++) {
                ParamSpec spec = effect.params().get(index);
                text.append(index > 0 ? ", " : "").append(spec.name()).append(' ');
                if (spec.kind() == ParamSpec.Kind.CHOICE) {
                    text.append(String.join("|", spec.options()));
                } else {
                    int min = effect == Effect.BIRTH_RESERVE ? Math.max(spec.min(), population.birthReservePerNpc()) : spec.min();
                    text.append(min).append("..").append(spec.max());
                }
            }
            text.append("): ").append(MEANING.get(effect)).append('\n');
        }
        text.append("Each rule may have \"when\" with any of: season (spring|summer|autumn|winter), "
                + "stock_below and stock_above (food in all stores, 0..10000). All parts must hold.\n");
        text.append("Answer format: {\"version\": N, \"justification\": \"why, in at most a few sentences\", "
                + "\"rules\": [{\"effect\": \"...\", \"params\": {...}, \"when\": {...}}]}. At most 8 rules, whole numbers only.\n");
        return text.toString();
    }

    private static long count(Map<String, Long> counts, String kind) {
        return counts.getOrDefault(kind, 0L);
    }

    private static String shorten(String text) {
        String flat = text.replace('\n', ' ');
        return flat.length() <= MAX_JUSTIFICATION ? flat : flat.substring(0, MAX_JUSTIFICATION) + "...";
    }
}
