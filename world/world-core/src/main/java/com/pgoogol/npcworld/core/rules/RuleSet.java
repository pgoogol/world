package com.pgoogol.npcworld.core.rules;

import java.util.List;
import java.util.Optional;

/**
 * A settlement's rules at one version. The justification is kept for the history and shown to people;
 * the world never reads it.
 */
public record RuleSet(int version, String justification, List<Rule> rules) {

    /** At most this many rules in one set. */
    public static final int MAX_RULES = 8;
    /** At most this many characters of justification. */
    public static final int MAX_JUSTIFICATION = 2000;

    /** No rules at all: the settlement of stage 3. */
    public static final RuleSet EMPTY = new RuleSet(0, "", List.of());

    public RuleSet {
        rules = List.copyOf(rules);
    }

    public Optional<Rule> rule(Effect effect) {
        return rules.stream().filter(rule -> rule.effect() == effect).findFirst();
    }
}
