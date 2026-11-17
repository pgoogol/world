package com.pgoogol.npcworld.core;

/**
 * Stage 4: the settlement's score, fixed in the world. No rule can reach it: the closed list of effects
 * has nothing that reads or writes it.
 */
public final class SettlementScore {

    /** Portions in the stores that weigh as much as one living NPC. */
    public static final int PORTIONS_PER_POINT = 100;

    private SettlementScore() {
    }

    /** Living NPCs plus stored food divided by {@link #PORTIONS_PER_POINT}; a settlement that died out has zero. */
    public static double of(World world) {
        if (world.population() == 0) {
            return 0;
        }
        return world.population() + (double) world.storedFood() / PORTIONS_PER_POINT;
    }
}
