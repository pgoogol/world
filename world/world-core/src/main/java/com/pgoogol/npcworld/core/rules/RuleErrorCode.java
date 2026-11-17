package com.pgoogol.npcworld.core.rules;

/** Why a rule set was rejected. The name is part of the contract: proposals get it back as their error. */
public enum RuleErrorCode {
    /** The text is not JSON at all. */
    MALFORMED_JSON,
    /** A field that is not part of the format, at the top level or in a rule. */
    UNKNOWN_FIELD,
    /** A field the format requires is not there. */
    MISSING_FIELD,
    /** A value of the wrong kind: text instead of a whole number, a fraction, a list instead of an object. */
    WRONG_TYPE,
    /** The effect is not on the closed list. */
    UNKNOWN_EFFECT,
    /** The effect has no such parameter. */
    UNKNOWN_PARAMETER,
    /** The effect needs this parameter. */
    MISSING_PARAMETER,
    /** A number outside its range or a choice outside its options. */
    OUT_OF_RANGE,
    /** A condition that is not on the closed list. */
    UNKNOWN_CONDITION,
    /** Conditions that can never hold together. */
    CONFLICTING_CONDITIONS,
    /** The same effect twice in one set. */
    DUPLICATE_EFFECT,
    /** More rules than a set may have. */
    TOO_MANY_RULES,
    /** A text field longer than allowed. */
    TEXT_TOO_LONG
}
