package com.pgoogol.npcworld.core;

/** Receives world events. Listeners only observe: they must not change the world. */
public interface WorldListener {

    void onLifeEnded(LifeEnded event);

    default void onNpcRetired(NpcRetired event) {
    }

    default void onNpcBorn(NpcBorn event) {
    }

    default void onSeasonChanged(SeasonChanged event) {
    }

    default void onFieldSown(FieldSown event) {
    }

    default void onFieldHarvested(FieldHarvested event) {
    }

    default void onBuildingCompleted(BuildingCompleted event) {
    }

    /** Stage 4: at the start of every season. */
    default void onSettlementCensus(SettlementCensus event) {
    }

    /** Stage 4: a rule of the settlement did something. */
    default void onRuleApplied(RuleApplied event) {
    }
}
