package com.pgoogol.npcworld.history;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.rules.Effect;
import com.pgoogol.npcworld.core.rules.RuleError;
import com.pgoogol.npcworld.core.rules.RuleMutator;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Stage 4: proposals from a language model. The model reads the summary of the last year from the
 * chronicle and answers with a rule set. The answer goes through the same gate as any proposal
 * ({@link RuleSetJson}); a rejected answer gets one more try with the list of errors. When the model is
 * unavailable, answers nothing usable or proposes no change, a random mutation takes its place, so the
 * settlement's year never waits on the model.
 */
public final class ModelProposer implements Proposer {

    static final String SYSTEM = "You advise a small settlement that must get through winters. You change its rules "
            + "so that more people live and more food is stored. You may only use the effects and conditions listed "
            + "in the report. Answer with one JSON rule set and nothing else.";

    private final LanguageModelClient model;
    private final ChronicleSummary summary;
    private final long runId;
    private final PopulationConfig population;
    private final RuleMutator fallback;
    private final Syncer syncer;

    /** Makes sure the chronicle holds everything up to now before the summary is read. */
    public interface Syncer {
        void sync() throws InterruptedException;
    }

    public ModelProposer(LanguageModelClient model, Chronicle chronicle, long runId, PopulationConfig population,
            RuleMutator fallback, Syncer syncer) {
        this.model = model;
        this.summary = new ChronicleSummary(chronicle);
        this.runId = runId;
        this.population = population;
        this.fallback = fallback;
        this.syncer = syncer;
    }

    @Override
    public Proposal propose(RuleSet current, long tick) throws InterruptedException {
        syncer.sync();
        String report = summary.lastYear(runId, tick, current, population);
        String ask = report + "\nThe current rules are version " + current.version() + ". Propose version "
                + (current.version() + 1) + ": keep what works, change what does not.";
        try {
            String answer = unwrap(model.complete(SYSTEM, ask, schema()));
            RuleValidator.Validation validation = RuleSetJson.read(answer, population);
            if (!validation.ok()) {
                String errors = validation.errors().stream().map(RuleError::toString).collect(Collectors.joining("\n"));
                answer = model.complete(SYSTEM, ask + "\n\nYour previous answer was rejected:\n" + errors
                        + "\nAnswer again, within the list.", schema());
                answer = unwrap(answer);
                validation = RuleSetJson.read(answer, population);
                if (!validation.ok()) {
                    return fallback(current, "model answer rejected twice: " + validation.errors().getFirst());
                }
            }
            RuleSet proposed = validation.ruleSet();
            if (proposed.rules().equals(current.rules())) {
                return fallback(current, "model proposed no change");
            }
            RuleSet next = new RuleSet(current.version() + 1, proposed.justification(), proposed.rules());
            return new Proposal(next, Chronicle.RuleSource.MODEL, "");
        } catch (LanguageModelClient.ModelUnavailable unavailable) {
            return fallback(current, "model unavailable: " + unavailable.getMessage());
        }
    }

    /** Takes the JSON out of a Markdown code fence, if the model put it in one; the text itself is untouched. */
    static String unwrap(String answer) {
        String text = answer.strip();
        if (text.startsWith("```")) {
            int firstLine = text.indexOf('\n');
            int closing = text.lastIndexOf("```");
            if (firstLine > 0 && closing > firstLine) {
                return text.substring(firstLine + 1, closing).strip();
            }
        }
        return text;
    }

    private Proposal fallback(RuleSet current, String why) {
        return new Proposal(fallback.propose(current), Chronicle.RuleSource.MUTATION, why);
    }

    /**
     * The shape of an answer. It narrows the effect names and condition keys to the closed list, which
     * helps a small model; the gate itself is still {@link RuleSetJson} and the validator.
     */
    static Map<String, Object> schema() {
        List<String> effects = Arrays.stream(Effect.values()).map(Effect::jsonName).toList();
        Map<String, Object> when = Map.of("type", "object", "additionalProperties", false, "properties", Map.of(
                "season", Map.of("type", "string", "enum", List.of("spring", "summer", "autumn", "winter")),
                "stock_below", Map.of("type", "integer"),
                "stock_above", Map.of("type", "integer")));
        Map<String, Object> rule = Map.of("type", "object", "additionalProperties", false,
                "required", List.of("effect", "params"),
                "properties", Map.of(
                        "effect", Map.of("type", "string", "enum", effects),
                        "params", Map.of("type", "object", "additionalProperties",
                                Map.of("type", List.of("integer", "string"))),
                        "when", when));
        return Map.of("type", "object", "additionalProperties", false,
                "required", List.of("version", "justification", "rules"),
                "properties", Map.of(
                        "version", Map.of("type", "integer"),
                        "justification", Map.of("type", "string"),
                        "rules", Map.of("type", "array", "maxItems", RuleSet.MAX_RULES, "items", rule)));
    }
}
