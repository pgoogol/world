package com.pgoogol.npcworld.core.rules;

import java.util.List;

/**
 * One parameter of an effect: a whole number in a range, or one of a few named options.
 * A parameter of kind {@code INT} has no options; one of kind {@code CHOICE} has no range.
 */
public record ParamSpec(String name, Kind kind, int min, int max, List<String> options) {

    public enum Kind {
        INT,
        CHOICE
    }

    public ParamSpec {
        options = List.copyOf(options);
    }

    public static ParamSpec integer(String name, int min, int max) {
        return new ParamSpec(name, Kind.INT, min, max, List.of());
    }

    public static ParamSpec choice(String name, String... options) {
        return new ParamSpec(name, Kind.CHOICE, 0, 0, List.of(options));
    }
}
