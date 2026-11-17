package com.pgoogol.npcworld.core.rules;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The closed list of what a rule may do. Every effect moves items between NPCs and stores, orders
 * NPCs or limits what they may do. None of them touches the physics of the world, the rewards or the
 * settlement's score: there is no such effect, so no rule can do it.
 */
public enum Effect {

    /** A store hands an NPC at most {@code max_portions} portions per {@code period_ticks} ticks. */
    RATION("ration", ParamSpec.integer("max_portions", 0, 4), ParamSpec.integer("period_ticks", 10, 500)),

    /** An NPC that stands on a store carrying more than {@code keep} portions puts the rest in. */
    DEPOSIT_SURPLUS("deposit_surplus", ParamSpec.integer("keep", 0, 3)),

    /** The order in which a full shelter protects the NPCs standing on it. */
    SHELTER_PRIORITY("shelter_priority", ParamSpec.choice("order", "youngest", "oldest", "weakest")),

    /**
     * Births need at least {@code per_npc} portions per living NPC in the stores. The rule may only raise
     * the world's own minimum, never lower it.
     */
    BIRTH_RESERVE("birth_reserve", ParamSpec.integer("per_npc", 0, 50)),

    /** An NPC carrying at least {@code giver_min} portions gives one to a neighbour with hunger of at least {@code hunger_at_least}. */
    SHARE_FOOD("share_food", ParamSpec.integer("giver_min", 1, 4), ParamSpec.integer("hunger_at_least", 50, 100));

    private final String jsonName;
    private final List<ParamSpec> params;

    Effect(String jsonName, ParamSpec... params) {
        this.jsonName = jsonName;
        this.params = List.of(params);
    }

    /** The name used in JSON, for example {@code deposit_surplus}. */
    public String jsonName() {
        return jsonName;
    }

    public List<ParamSpec> params() {
        return params;
    }

    public Optional<ParamSpec> param(String name) {
        return params.stream().filter(spec -> spec.name().equals(name)).findFirst();
    }

    public static Optional<Effect> byJsonName(String name) {
        return Arrays.stream(values()).filter(effect -> effect.jsonName.equals(name)).findFirst();
    }
}
