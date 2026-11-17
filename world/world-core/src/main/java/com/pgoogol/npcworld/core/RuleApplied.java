package com.pgoogol.npcworld.core;

import com.pgoogol.npcworld.core.rules.Effect;

/**
 * Stage 4: a rule of the settlement did something.
 *
 * <ul>
 *   <li>{@code RATION}: a store refused the NPC a portion; amount 1,</li>
 *   <li>{@code DEPOSIT_SURPLUS}: the NPC put {@code amount} portions into the store,</li>
 *   <li>{@code SHARE_FOOD}: the NPC gave one portion to a hungry neighbour,</li>
 *   <li>{@code BIRTH_RESERVE}: a birth the world would allow waited for a bigger stock; no NPC (-1).</li>
 * </ul>
 */
public record RuleApplied(long tick, Effect effect, int npcId, int amount) {
}
