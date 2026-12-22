package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.Action;
import com.pgoogol.npcworld.core.Brain;
import com.pgoogol.npcworld.core.NpcView;
import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.World;
import com.pgoogol.npcworld.core.rules.Rule;
import com.pgoogol.npcworld.core.rules.RuleSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Stage 4: the rules of one run over time, read from the chronicle. Says which rules held at a tick,
 * switches them in a replay of the run at the ticks they were accepted, and writes the text of the rules
 * panel of the window: the rules in force, the history of versions and the latest proposal with its verdict.
 */
public final class RulesTimeline {

    private static final int MAX_JUSTIFICATION = 300;

    /** One verdict with its proposal read back through the closed list. */
    record Entry(Chronicle.DecisionDetail decision, RuleSet rules) {
    }

    private final RuleSet start;
    private final List<Entry> entries;

    RulesTimeline(RuleSet start, List<Entry> entries) {
        this.start = start;
        this.entries = List.copyOf(entries);
    }

    public static RulesTimeline load(Chronicle chronicle, long runId, PopulationConfig population) {
        RuleSet start = chronicle.ruleHistory(runId).stream()
                .filter(stored -> stored.source() == Chronicle.RuleSource.START)
                .findFirst()
                .map(stored -> read(stored.json(), population))
                .orElse(RuleSet.EMPTY);
        List<Entry> entries = new ArrayList<>();
        for (Chronicle.DecisionDetail decision : chronicle.decisionDetails(runId)) {
            entries.add(new Entry(decision, read(decision.rulesJson(), population)));
        }
        return new RulesTimeline(start, entries);
    }

    private static RuleSet read(String json, PopulationConfig population) {
        var validation = RuleSetJson.read(json, population);
        if (!validation.ok()) {
            throw new IllegalStateException("The chronicle holds a rule set outside the list: " + validation.errors());
        }
        return validation.ruleSet();
    }

    /** The rules in force at {@code tick}: a version accepted at tick T holds from tick T on. */
    public RuleSet rulesAt(long tick) {
        RuleSet rules = start;
        for (Entry entry : entries) {
            if (entry.decision().tick() > tick) {
                break;
            }
            if (entry.decision().accepted()) {
                rules = entry.rules();
            }
        }
        return rules;
    }

    /** Wraps the brains of a replay so that the world runs every tick under the rules it had then. */
    public Brain scheduled(Brain inner, World world) {
        return new Brain() {
            @Override
            public Map<Integer, Action> decide(long tick, List<NpcView> views) {
                RuleSet rules = rulesAt(tick);
                if (!rules.equals(world.rules())) {
                    world.setRules(rules);
                }
                return inner.decide(tick, views);
            }

            @Override
            public void npcsRetired(List<Integer> npcIds) {
                inner.npcsRetired(npcIds);
            }
        };
    }

    /** The text of the rules panel for the tick on screen. */
    public String panel(long tick) {
        RuleSet rules = rulesAt(tick);
        StringBuilder text = new StringBuilder("Reguły osady, wersja " + rules.version() + ":\n");
        if (rules.rules().isEmpty()) {
            text.append("  brak reguł\n");
        }
        for (Rule rule : rules.rules()) {
            text.append("  ").append(describe(rule)).append('\n');
        }

        text.append("\nHistoria wersji:\n  v").append(start.version()).append(" na starcie\n");
        Entry latest = null;
        for (Entry entry : entries) {
            if (entry.decision().tick() > tick) {
                break;
            }
            latest = entry;
            if (entry.decision().accepted()) {
                text.append(String.format(Locale.ROOT, "  v%d od tury %d (%s)%n", entry.rules().version(),
                        entry.decision().tick(), source(entry.decision().source())));
            }
        }

        if (latest == null) {
            text.append("\nŻadnej propozycji jeszcze nie było.");
        } else {
            Chronicle.DecisionDetail decision = latest.decision();
            text.append(String.format(Locale.ROOT, "%nOstatnia propozycja (tura %d, %s):%n  %s%n",
                    decision.tick(), source(decision.source()), shorten(decision.justification())));
            for (Rule rule : latest.rules().rules()) {
                text.append("    ").append(describe(rule)).append('\n');
            }
            text.append(String.format(Locale.ROOT, "  Werdykt: %s, lepsza w %d z 8 prób, średnio %+.2f",
                    decision.accepted() ? "przyjęta" : "odrzucona", decision.wins(), decision.meanGain()));
        }
        return text.toString();
    }

    static String describe(Rule rule) {
        StringJoiner params = new StringJoiner(", ", rule.effect().jsonName() + "(", ")");
        new java.util.TreeMap<>(rule.params()).forEach((name, value) -> params.add(name + "=" + value));
        StringJoiner when = new StringJoiner(", ", " gdy ", "");
        when.setEmptyValue("");
        if (rule.when().season() != null) {
            when.add(rule.when().season().name().toLowerCase(Locale.ROOT));
        }
        if (rule.when().stockBelow() != null) {
            when.add("zapas < " + rule.when().stockBelow());
        }
        if (rule.when().stockAbove() != null) {
            when.add("zapas > " + rule.when().stockAbove());
        }
        return params + when.toString();
    }

    private static String source(Chronicle.RuleSource source) {
        return switch (source) {
            case START -> "start";
            case MUTATION -> "losowa mutacja";
            case MODEL -> "model językowy";
            case MANUAL -> "ręcznie";
        };
    }

    private static String shorten(String text) {
        String flat = text.replace('\n', ' ');
        return flat.length() <= MAX_JUSTIFICATION ? flat : flat.substring(0, MAX_JUSTIFICATION) + "...";
    }
}
