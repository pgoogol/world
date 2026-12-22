package com.pgoogol.npcworld.core.rules;

import java.util.List;

/**
 * A proposal as it arrived, before validation. {@link RuleValidator} decides what of it is a rule set.
 * The JSON reader fills it after checking the shape of the text (known fields, a list of rules).
 */
public record RuleSetDraft(long version, String justification, List<RuleDraft> rules) {

    public RuleSetDraft {
        rules = List.copyOf(rules);
    }
}
