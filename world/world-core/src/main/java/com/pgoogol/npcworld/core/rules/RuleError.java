package com.pgoogol.npcworld.core.rules;

/**
 * One reason a rule set was rejected.
 *
 * @param rule  index of the rule in the set, or -1 when the error concerns the whole set
 * @param field where the problem is, for example {@code params.max_portions} or {@code when.season}
 */
public record RuleError(RuleErrorCode code, int rule, String field, String message) {

    public static RuleError ofSet(RuleErrorCode code, String field, String message) {
        return new RuleError(code, -1, field, message);
    }

    @Override
    public String toString() {
        String where = rule < 0 ? field : "rules[" + rule + "]." + field;
        return code + " at " + where + ": " + message;
    }
}
