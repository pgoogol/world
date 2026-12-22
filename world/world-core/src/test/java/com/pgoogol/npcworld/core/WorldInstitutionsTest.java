package com.pgoogol.npcworld.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgoogol.npcworld.core.rules.RuleDraft;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleSetDraft;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Step 4.2: every effect and condition of the closed list, carried out by the world. */
class WorldInstitutionsTest {

    private static final Position STORE = new Position(2, 2);
    /** Births: cost 5, reserve 2 per NPC, 10 ticks apart, at most 6. */
    private static final PopulationConfig BIRTHS = new PopulationConfig(true, false, 0, 6, 5, 2, 10);

    // --- ration -----------------------------------------------------------------------------------

    @Test
    void rationLimitsWhatAStoreHandsOutPerWindow() {
        World world = oneNpcOnAStore(5, rules(rule("ration", Map.of("max_portions", 1, "period_ticks", 10))));

        step(world, Action.WITHDRAW);
        step(world, Action.WITHDRAW);
        assertThat(world.npc(0).food).isEqualTo(1);
        assertThat(world.storedFood()).isEqualTo(4);

        stay(world, 8);                          // tick 10 starts the next window
        step(world, Action.WITHDRAW);
        assertThat(world.npc(0).food).isEqualTo(2);
    }

    @Test
    void eatingStraightFromAStoreCountsTowardsTheRation() {
        World world = oneNpcOnAStore(5, rules(rule("ration", Map.of("max_portions", 1, "period_ticks", 10))));
        world.npc(0).hunger = 70;

        step(world, Action.CONSUME);
        step(world, Action.CONSUME);
        step(world, Action.WITHDRAW);

        assertThat(world.storedFood()).isEqualTo(4);
        assertThat(world.npc(0).food).isZero();
    }

    @Test
    void rationZeroClosesTheStores() {
        World world = oneNpcOnAStore(5, rules(rule("ration", Map.of("max_portions", 0, "period_ticks", 10))));

        step(world, Action.WITHDRAW);

        assertThat(world.storedFood()).isEqualTo(5);
    }

    @Test
    void rationCounterIsPartOfTheSavedWorld() {
        RuleSet ration = rules(rule("ration", Map.of("max_portions", 1, "period_ticks", 10)));
        World world = oneNpcOnAStore(5, ration);
        step(world, Action.WITHDRAW);

        World restored = World.restore(storeConfig(TestConfigs.emptyBoard()), world.exportState());
        restored.setRules(ration);
        restored.step(Map.of(0, Action.WITHDRAW));

        assertThat(restored.storedFood()).isEqualTo(4);
    }

    // --- deposit_surplus --------------------------------------------------------------------------

    @Test
    void surplusGoesIntoTheStoreTheNpcStandsOn() {
        World world = oneNpcOnAStore(0, rules(rule("deposit_surplus", Map.of("keep", 1))));
        world.npc(0).food = 3;

        stay(world, 1);

        assertThat(world.npc(0).food).isEqualTo(1);
        assertThat(world.storedFood()).isEqualTo(2);
    }

    @Test
    void surplusStopsAtTheStoresCapacity() {
        World world = oneNpcOnAStore(9, rules(rule("deposit_surplus", Map.of("keep", 0))));   // capacity 10
        world.npc(0).food = 3;

        stay(world, 1);

        assertThat(world.storedFood()).isEqualTo(10);
        assertThat(world.npc(0).food).isEqualTo(2);
    }

    @Test
    void surplusAppliesOnlyOnAStore() {
        World world = oneNpcOnAStore(0, rules(rule("deposit_surplus", Map.of("keep", 0))));
        world.npc(0).food = 3;
        world.npc(0).position = new Position(1, 1);

        stay(world, 1);

        assertThat(world.npc(0).food).isEqualTo(3);
    }

    // --- share_food -------------------------------------------------------------------------------

    @Test
    void aNpcWithFoodGivesOnePortionToAHungryNeighbour() {
        World world = twoNpcs(rules(rule("share_food", Map.of("giver_min", 2, "hunger_at_least", 70))));
        world.npc(0).food = 2;
        world.npc(1).hunger = 75;

        stay(world, 1);

        assertThat(world.npc(0).food).isEqualTo(1);
        assertThat(world.npc(1).food).isEqualTo(1);
    }

    @Test
    void nobodyGivesBelowTheThresholdsOrToSomeoneFarAway() {
        RuleSet share = rules(rule("share_food", Map.of("giver_min", 2, "hunger_at_least", 70)));

        World tooLittle = twoNpcs(share);
        tooLittle.npc(0).food = 1;
        tooLittle.npc(1).hunger = 75;
        stay(tooLittle, 1);
        assertThat(tooLittle.npc(1).food).isZero();

        World notHungry = twoNpcs(share);
        notHungry.npc(0).food = 2;
        notHungry.npc(1).hunger = 60;
        stay(notHungry, 1);
        assertThat(notHungry.npc(1).food).isZero();

        World farAway = twoNpcs(share);
        farAway.npc(0).food = 2;
        farAway.npc(1).hunger = 75;
        farAway.npc(1).position = new Position(4, 4);
        stay(farAway, 1);
        assertThat(farAway.npc(1).food).isZero();

        World fullHands = twoNpcs(share);
        fullHands.npc(0).food = 2;
        fullHands.npc(1).hunger = 75;
        fullHands.npc(1).wood = 4;
        stay(fullHands, 1);
        assertThat(fullHands.npc(1).food).isZero();
    }

    @Test
    void sharingMovesFoodAndNeverMakesIt() {
        World world = twoNpcs(rules(rule("share_food", Map.of("giver_min", 1, "hunger_at_least", 50))));
        world.npc(0).food = 3;
        world.npc(0).hunger = 90;
        world.npc(1).food = 1;
        world.npc(1).hunger = 90;

        stay(world, 1);

        assertThat(world.npc(0).food + world.npc(1).food).isEqualTo(4);
    }

    // --- shelter_priority -------------------------------------------------------------------------

    @Test
    void shelterPriorityDecidesWhoStaysWarm() {
        // Three NPCs on one shelter with two places, in winter. Slot order would protect NPCs 0 and 1.
        World slotOrder = threeOnAShelterInWinter(RuleSet.EMPTY);
        World youngestFirst = threeOnAShelterInWinter(rules(rule("shelter_priority", Map.of("order", "youngest"))));
        World oldestFirst = threeOnAShelterInWinter(rules(rule("shelter_priority", Map.of("order", "oldest"))));
        World weakestFirst = threeOnAShelterInWinter(rules(rule("shelter_priority", Map.of("order", "weakest"))));

        for (World world : List.of(slotOrder, youngestFirst, oldestFirst, weakestFirst)) {
            stay(world, 1);
        }

        assertThat(cold(slotOrder)).containsExactly(2);
        assertThat(cold(youngestFirst)).containsExactly(0);   // NPC 0 is the oldest
        assertThat(cold(oldestFirst)).containsExactly(2);     // NPC 2 is the youngest
        assertThat(cold(weakestFirst)).containsExactly(1);    // NPC 1 has the most energy
    }

    // --- birth_reserve ----------------------------------------------------------------------------

    @Test
    void birthReserveMakesBirthsWaitForABiggerStock() {
        World plain = settlementWithStock(30, RuleSet.EMPTY);
        World stricter = settlementWithStock(30, rules(BIRTHS, rule("birth_reserve", Map.of("per_npc", 20))));

        stay(plain, 1);
        stay(stricter, 1);

        assertThat(plain.population()).isEqualTo(3);            // 5 + 2 * 2 = 9 needed, 30 in store
        assertThat(stricter.population()).isEqualTo(2);         // 5 + 20 * 2 = 45 needed
    }

    // --- conditions -------------------------------------------------------------------------------

    @Test
    void conditionsOnTheStockAreReadAtTheStartOfTheTick() {
        Map<String, Object> keepNothing = Map.of("keep", 0);
        World below = oneNpcOnAStore(5, rules(rule("deposit_surplus", keepNothing, Map.of("stock_below", 6))));
        World notBelow = oneNpcOnAStore(5, rules(rule("deposit_surplus", keepNothing, Map.of("stock_below", 5))));
        World above = oneNpcOnAStore(5, rules(rule("deposit_surplus", keepNothing, Map.of("stock_above", 4))));
        World notAbove = oneNpcOnAStore(5, rules(rule("deposit_surplus", keepNothing, Map.of("stock_above", 5))));
        for (World world : List.of(below, notBelow, above, notAbove)) {
            world.npc(0).food = 2;
            stay(world, 1);
        }

        assertThat(below.storedFood()).isEqualTo(7);
        assertThat(notBelow.storedFood()).isEqualTo(5);
        assertThat(above.storedFood()).isEqualTo(7);
        assertThat(notAbove.storedFood()).isEqualTo(5);
    }

    @Test
    void seasonConditionHoldsOnlyInThatSeason() {
        RuleSet winterRation = rules(rule("ration", Map.of("max_portions", 0, "period_ticks", 10), Map.of("season", "winter")));
        World world = oneNpcOnAStore(TestConfigs.emptyBoard().seasons(20), 50, winterRation);

        step(world, Action.WITHDRAW);                 // spring: the store is open
        assertThat(world.npc(0).food).isEqualTo(1);
        world.npc(0).food = 0;
        stay(world, 59);                              // tick 60 is the first day of winter
        step(world, Action.WITHDRAW);

        assertThat(world.npc(0).food).isZero();
    }

    // --- events (step 4.5) ------------------------------------------------------------------------

    @Test
    void everyRuleThatActsIsHeard() {
        World ration = oneNpcOnAStore(5, rules(rule("ration", Map.of("max_portions", 0, "period_ticks", 10))));
        World surplus = oneNpcOnAStore(0, rules(rule("deposit_surplus", Map.of("keep", 1))));
        surplus.npc(0).food = 3;
        World share = twoNpcs(rules(rule("share_food", Map.of("giver_min", 2, "hunger_at_least", 70))));
        share.npc(0).food = 2;
        share.npc(1).hunger = 75;
        World births = settlementWithStock(30, rules(BIRTHS, rule("birth_reserve", Map.of("per_npc", 20))));

        List<RuleApplied> heard = new java.util.ArrayList<>();
        for (World world : List.of(ration, surplus, share, births)) {
            world.addListener(new WorldListener() {
                @Override
                public void onLifeEnded(LifeEnded event) {
                }

                @Override
                public void onRuleApplied(RuleApplied event) {
                    heard.add(event);
                }
            });
        }
        step(ration, Action.WITHDRAW);
        stay(surplus, 1);
        stay(share, 1);
        stay(births, 1);

        assertThat(heard).containsExactly(
                new RuleApplied(1, com.pgoogol.npcworld.core.rules.Effect.RATION, 0, 1),
                new RuleApplied(1, com.pgoogol.npcworld.core.rules.Effect.DEPOSIT_SURPLUS, 0, 2),
                new RuleApplied(1, com.pgoogol.npcworld.core.rules.Effect.SHARE_FOOD, 0, 1),
                new RuleApplied(1, com.pgoogol.npcworld.core.rules.Effect.BIRTH_RESERVE, -1, 0));
    }

    @Test
    void aCensusComesWithEveryNewSeason() {
        World world = oneNpcOnAStore(TestConfigs.emptyBoard().seasons(20), 7, RuleSet.EMPTY);
        List<SettlementCensus> census = new java.util.ArrayList<>();
        world.addListener(new WorldListener() {
            @Override
            public void onLifeEnded(LifeEnded event) {
            }

            @Override
            public void onSettlementCensus(SettlementCensus event) {
                census.add(event);
            }
        });

        stay(world, 40);

        assertThat(census).containsExactly(new SettlementCensus(20, 1, 7), new SettlementCensus(40, 1, 7));
    }

    // --- without rules: stage 3 -------------------------------------------------------------------

    @Test
    void aRuleThatNeverHoldsLeavesTheWorldExactlyAsWithoutRules() {
        RuleSet never = rules(rule("ration", Map.of("max_portions", 0, "period_ticks", 10), Map.of("stock_above", 9999)),
                rule("shelter_priority", Map.of("order", "weakest"), Map.of("stock_above", 9999)),
                rule("share_food", Map.of("giver_min", 1, "hunger_at_least", 50), Map.of("stock_above", 9999)));

        WorldState withoutRules = randomRun(RuleSet.EMPTY);
        WorldState withIdleRules = randomRun(never);

        assertThat(withIdleRules).isEqualTo(withoutRules);
    }

    @Test
    void emptyRulesAreTheDefault() {
        assertThat(new World(TestConfigs.emptyBoard().build()).rules()).isEqualTo(RuleSet.EMPTY);
    }

    // --- helpers ----------------------------------------------------------------------------------

    private static RuleDraft rule(String effect, Map<String, Object> params) {
        return new RuleDraft(effect, params, Map.of());
    }

    private static RuleDraft rule(String effect, Map<String, Object> params, Map<String, Object> when) {
        return new RuleDraft(effect, params, when);
    }

    private static RuleSet rules(RuleDraft... drafts) {
        return rules(PopulationConfig.CLASSIC, drafts);
    }

    private static RuleSet rules(PopulationConfig population, RuleDraft... drafts) {
        RuleValidator.Validation validation = RuleValidator.validate(new RuleSetDraft(1, "", List.of(drafts)), population);
        assertThat(validation.errors()).isEmpty();
        return validation.ruleSet();
    }

    private static World oneNpcOnAStore(int stored, RuleSet rules) {
        return oneNpcOnAStore(TestConfigs.emptyBoard(), stored, rules);
    }

    /** One NPC standing on a store (capacity 10) on a 5x5 board. */
    private static World oneNpcOnAStore(TestConfigs configs, int stored, RuleSet rules) {
        WorldConfig config = storeConfig(configs);
        Board board = new Board(5, 5);
        board.replace(STORE, CellType.STORE);
        board.setAmount(STORE, stored);
        World world = new World(config, board);
        world.npc(0).position = STORE;
        world.setRules(rules);
        return world;
    }

    private static WorldConfig storeConfig(TestConfigs configs) {
        return configs.size(5).npcs(1).lifeLimit(0).energyRegen(1).economy(TestConfigs.economy()).build();
    }

    /** Two NPCs next to each other on an empty 5x5 board. */
    private static World twoNpcs(RuleSet rules) {
        WorldConfig config = TestConfigs.emptyBoard().size(5).npcs(2).lifeLimit(0).economy(TestConfigs.economy()).build();
        World world = new World(config, new Board(5, 5));
        world.npc(0).position = new Position(2, 2);
        world.npc(1).position = new Position(3, 2);
        world.setRules(rules);
        return world;
    }

    /** Three NPCs on one shelter (two places) on the first day of winter; NPC 0 oldest, NPC 1 strongest. */
    private static World threeOnAShelterInWinter(RuleSet rules) {
        WorldConfig config = TestConfigs.emptyBoard().size(5).npcs(3).lifeLimit(0).seasons(20)
                .economy(TestConfigs.economy()).build();
        Board board = new Board(5, 5);
        board.replace(STORE, CellType.SHELTER);
        World world = new World(config, board);
        for (int slot = 0; slot < 3; slot++) {
            world.npc(slot).position = STORE;
            world.npc(slot).energy = 50;
            world.npc(slot).totalAge = 300 - 100L * slot;
        }
        world.npc(1).energy = 90;
        world.setRules(RuleSet.EMPTY);
        stay(world, 60);                               // to the first day of winter, no rules yet
        for (int slot = 0; slot < 3; slot++) {
            world.npc(slot).energy = slot == 1 ? 90 : 50;
            world.npc(slot).hunger = 0;
            world.npc(slot).thirst = 0;
        }
        world.setRules(rules);
        return world;
    }

    /** Ids of the NPCs that lost energy to the cold in the last tick (they started at 50 or 90). */
    private static List<Integer> cold(World world) {
        return world.snapshot().npcs().stream()
                .filter(npc -> npc.energy() == 49 || npc.energy() == 89)
                .map(NpcSnapshot::id)
                .toList();
    }

    /** Two NPCs and a store with 30 portions, two shelters: a birth is due unless a rule stops it. */
    private static World settlementWithStock(int stored, RuleSet rules) {
        WorldConfig config = TestConfigs.emptyBoard().size(7).npcs(2).lifeLimit(0).energyRegen(1)
                .economy(TestConfigs.economy()).population(BIRTHS).build();
        Board board = new Board(7, 7);
        board.replace(new Position(3, 3), CellType.STORE);
        board.setAmount(new Position(3, 3), stored);
        board.replace(new Position(1, 1), CellType.SHELTER);
        board.replace(new Position(2, 1), CellType.SHELTER);
        World world = new World(config, board);
        world.setRules(rules);
        return world;
    }

    /** 600 ticks of a small stage 3 settlement with random actions. */
    private static WorldState randomRun(RuleSet rules) {
        WorldConfig config = TestConfigs.stage1().seed(7).npcs(6).seasons(30).lifeLimit(0).energyRegen(1)
                .lifespan(400, 0.2).economy(new EconomyConfig(0.05, 10, 4, 10, 4, 3, 2, 2, 2, 1, 10))
                .population(new PopulationConfig(true, false, 2, 10, 2, 1, 5)).build();
        World world = new World(config);
        world.setRules(rules);
        Random choices = new Random(7);
        Action[] palette = Action.values();
        Brain brain = (tick, views) -> {
            Map<Integer, Action> actions = new HashMap<>();
            views.forEach(view -> actions.put(view.npcId(), palette[choices.nextInt(palette.length)]));
            return actions;
        };
        new Simulation(world, brain).run(600);
        return world.exportState();
    }

    private static void step(World world, Action action) {
        world.step(Map.of(world.npc(0).id, action));
    }

    private static void stay(World world, int ticks) {
        for (int i = 0; i < ticks; i++) {
            Map<Integer, Action> actions = new HashMap<>();
            world.snapshot().npcs().forEach(npc -> actions.put(npc.id(), Action.STAY));
            world.step(actions);
        }
    }
}
