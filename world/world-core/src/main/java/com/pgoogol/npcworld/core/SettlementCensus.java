package com.pgoogol.npcworld.core;

/** Stage 4: the settlement at the start of a season: who lives and what the stores hold. */
public record SettlementCensus(long tick, int population, int storedFood) {
}
