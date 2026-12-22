package com.pgoogol.npcworld.core.rules;

import com.pgoogol.npcworld.core.Season;
import java.util.List;

/**
 * When a rule applies. Every part is optional and they all have to hold; an empty condition always holds.
 *
 * @param season     only in this season; null = every season
 * @param stockBelow only while the stores hold fewer portions than this; null = no limit
 * @param stockAbove only while the stores hold more portions than this; null = no limit
 */
public record Condition(Season season, Integer stockBelow, Integer stockAbove) {

    /** The closed list of condition names in JSON. */
    public static final List<String> NAMES = List.of("season", "stock_below", "stock_above");
    /** The largest stock a condition may name: more than any settlement can hold. */
    public static final int MAX_STOCK = 10_000;

    public static final Condition ALWAYS = new Condition(null, null, null);

    public boolean isAlways() {
        return season == null && stockBelow == null && stockAbove == null;
    }
}
