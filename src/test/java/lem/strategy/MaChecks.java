package lem.strategy;

import lem.DailySimulation;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.market.ReferenceMarket;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Participant;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.observation.MarketHistory;
import lem.strategy.ma.MaHousehold;
import lem.strategy.ma.MarketRegime;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R4: the upstream MA as strategy of the other households. Hand sequences of the price rule (start 0.22, steps 0.02,
 * patience, market situation, own limits), and whole weeks in the main-case setting (EEG groups, the clearing,
 * lots): MA never bids beyond its own limits, same seed = same run, and every MA price can be recomputed
 * independently from the interval results. The comparison with the upstream unchanged original classes is the separate
 * difference test tools/ma_differenztest.ps1 (needs the clone next to this repository).
 */
public final class MaChecks {
    private static final double EPS = 1e-9;
    private static final int BALANCED_B = 5, BALANCED_S = 5;   // 5 buy and 5 sell bids: balanced
    private static final int SCARCE_B = 10, SCARCE_S = 2;      // 2 < 10 * 0.5: sellers scarce

    private MaChecks() { }

    public static void run(Path data) throws Exception {
        checkSellerSequence();
        checkBuyerSequence();
        checkBuyFloorSequence();
        checkNoBidAndThresholds();
        checkWeeks(data);
    }

    /** Seller: profit test after 3 successes, immediate raise when sellers are scarce, patience, floor = own cost. */
    private static void checkSellerSequence() {
        MaHousehold h = new MaHousehold(0.0794, 0.345, MaHousehold.BUY_FLOOR);
        checkClose(0.22, h.price(Role.SELL), "Start price 0.22 (upstream DEFAULT_START).");
        sellMiss(h, 1);
        checkClose(0.22, h.price(Role.SELL), "One miss with patience 3: no change.");
        sellHit(h, BALANCED_B, BALANCED_S); // waited before: patience 3 -> 4
        sellHit(h, BALANCED_B, BALANCED_S);
        checkClose(0.22, h.price(Role.SELL), "Two successes in a row: no change yet.");
        sellHit(h, BALANCED_B, BALANCED_S);
        checkClose(0.24, h.price(Role.SELL), "Third success in a row: +0.02 (profit test).");
        sellHit(h, SCARCE_B, SCARCE_S);
        check(h.regime() == MarketRegime.Regime.SELLER_SCARCE, "10 buy bids against 2 sell bids: sellers scarce.");
        checkClose(0.26, h.price(Role.SELL), "Success while sellers are scarce: +0.02 at once.");
        sellMiss(h, 3);
        checkClose(0.26, h.price(Role.SELL), "Patience is 4 after waiting once: 3 misses do not lower the price.");
        sellMiss(h, 1);
        checkClose(0.24, h.price(Role.SELL), "4th miss reaches patience 4: -0.02, patience 3.");
        sellMiss(h, 3);
        checkClose(0.22, h.price(Role.SELL), "Patience 3: -0.02 after 3 misses, patience 2.");
        sellMiss(h, 2);
        checkClose(0.20, h.price(Role.SELL), "Patience 2: -0.02 after 2 misses, patience 1.");
        double[] expected = {0.18, 0.16, 0.14, 0.12, 0.10, 0.08, 0.0794, 0.0794};
        for (double e : expected) {
            sellMiss(h, 1);
            checkClose(e, h.price(Role.SELL), "Patience 1: -0.02 per miss, never below the own cost 0.0794.");
        }
        check(h.price(Role.SELL) >= 0.0794, "The sell price never falls below the own cost.");
    }

    /** Buyer: -0.02 at once after a success (market situation irrelevant), patience, cap = own willingness to pay. */
    private static void checkBuyerSequence() {
        MaHousehold h = new MaHousehold(0.0794, 0.345, MaHousehold.BUY_FLOOR);
        checkClose(0.22, h.price(Role.BUY), "Start price 0.22.");
        h.afterOwnBid(Role.BUY, 1.0, SCARCE_B, SCARCE_S);
        checkClose(0.20, h.price(Role.BUY), "Buyer success: -0.02 at once, also when sellers are scarce.");
        buyMiss(h, 3);
        checkClose(0.22, h.price(Role.BUY), "Patience 3: +0.02 after 3 misses, patience 2.");
        buyMiss(h, 2);
        checkClose(0.24, h.price(Role.BUY), "Patience 2: +0.02 after 2 misses, patience 1.");
        double[] expected = {0.26, 0.28, 0.30, 0.32, 0.34, 0.345, 0.345};
        for (double e : expected) {
            buyMiss(h, 1);
            checkClose(e, h.price(Role.BUY), "Patience 1: +0.02 per miss, never above the own willingness to pay 0.345.");
        }
        h.afterOwnBid(Role.BUY, 1.0, BALANCED_B, BALANCED_S);
        checkClose(0.325, h.price(Role.BUY), "Success at the cap: -0.02.");
        checkClose(0.22, h.price(Role.SELL), "Buying never changes the sell price.");
    }

    /** buyer with repeated successes falls 0.22, 0.20, ..., 0.10, 0.08, 0.077 and stays there; with floor 0.08 it stops at 0.08. */
    private static void checkBuyFloorSequence() {
        check(MaHousehold.BUY_FLOOR == 0.077, "Buy floor of our world is 0.077 (lowest EEG tariff).");
        check(MaHousehold.UPSTREAM_BUY_FLOOR == 0.08, "the upstream buy floor is 0.08.");
        double[] expected = {0.22, 0.20, 0.18, 0.16, 0.14, 0.12, 0.10, 0.08, 0.077, 0.077};
        MaHousehold ours = new MaHousehold(0.0794, 0.345, 0.077);
        MaHousehold baseline = new MaHousehold(0.0794, 0.345, 0.08);
        check(ours.buyFloor() == 0.077 && baseline.buyFloor() == 0.08, "The buy floor is returned as given.");
        for (int i = 0; i < expected.length; i++) {
            checkClose(expected[i], ours.price(Role.BUY), "Buy floor 0.077: price before success " + i + ".");
            double rExpected = Math.max(0.08, expected[i] == 0.077 ? 0.08 : expected[i]);
            checkClose(rExpected, baseline.price(Role.BUY), "Buy floor 0.08: price before success " + i + ".");
            ours.afterOwnBid(Role.BUY, 1.0, BALANCED_B, BALANCED_S);
            baseline.afterOwnBid(Role.BUY, 1.0, BALANCED_B, BALANCED_S);
        }
        expectFailure(() -> new MaHousehold(0.08, 0.36, 0.23), "A buy floor above the start price must be rejected.");
        expectFailure(() -> new MaHousehold(0.08, 0.36, -0.01), "A negative buy floor must be rejected.");
    }

    /** No bid: both sides count as missed. Matched exactly 0.001 kWh is not "matched" (upstream: > 0.001). */
    private static void checkNoBidAndThresholds() {
        MaHousehold h = new MaHousehold(0.08, 0.36, MaHousehold.BUY_FLOOR);
        h.afterNoBid(BALANCED_B, BALANCED_S);
        h.afterNoBid(BALANCED_B, BALANCED_S);
        h.afterNoBid(BALANCED_B, BALANCED_S);
        checkClose(0.20, h.price(Role.SELL), "Three slots without bid: sell price -0.02.");
        checkClose(0.24, h.price(Role.BUY), "Three slots without bid: buy price +0.02.");

        MaHousehold t = new MaHousehold(0.08, 0.36, MaHousehold.BUY_FLOOR);
        for (int i = 0; i < 3; i++) t.afterOwnBid(Role.SELL, MaHousehold.MATCHED_THRESHOLD_KWH, BALANCED_B, BALANCED_S);
        checkClose(0.20, t.price(Role.SELL), "Matched exactly 0.001 kWh counts as not matched (upstream: > 0.001).");
        MaHousehold u = new MaHousehold(0.08, 0.36, MaHousehold.BUY_FLOOR);
        for (int i = 0; i < 3; i++) u.afterOwnBid(Role.SELL, 0.0011, BALANCED_B, BALANCED_S);
        checkClose(0.24, u.price(Role.SELL), "Matched 0.0011 kWh counts as matched.");

        MaHousehold r = new MaHousehold(0.08, 0.36, MaHousehold.BUY_FLOOR);
        r.afterNoBid(SCARCE_B, SCARCE_S);
        r.afterNoBid(0, 0);
        check(r.regime() == MarketRegime.Regime.SELLER_SCARCE, "A slot without any bid leaves the market situation unchanged.");

        expectFailure(() -> new MaHousehold(0.25, 0.36, MaHousehold.BUY_FLOOR), "A sell floor above the start price must be rejected.");
        expectFailure(() -> new MaHousehold(0.08, 0.37, MaHousehold.BUY_FLOOR),"A buy cap above the grid price must be rejected.");
    }

    /**
     * Whole weeks, main-case setting (EEG groups, the clearing, lots), all households MA, three seasons.
     */
    private static void checkWeeks(Path data) throws Exception {
        List<Participant> community = CommunityFactory.community(Composition.Z0);
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        Map<Season, PvProfile> pv = new EnumMap<>(Season.class);
        for (Season s : Season.values()) pv.put(s, PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), s.weekStart()));
        DailySimulation simulation = new DailySimulation(community, baseLoad, pv, heatPump,
                TruePriceModel.EEG_GROUPS, lem.forecast.ForecastSetup.OFF);
        Map<String, Double> cost = new HashMap<>();
        Map<String, Double> value = new HashMap<>();
        for (Participant p : community) {
            cost.put(p.id(), TruePriceModel.EEG_GROUPS.sellerCost(p));
            value.put(p.id(), TruePriceModel.EEG_GROUPS.buyerValue(p));
        }
        MaBackgroundStrategy reused = new MaBackgroundStrategy();
        long weeksBuyBidsBelowOldFloor = 0;
        long weeksBuyBidsAtFloor = 0;
        for (Season season : Season.values()) {
            DailyResult run = simulation.runWithStrategy(season, market(7L), ManipulationScenario.MA_REFERENCE, Set.of(),
                    MaBackgroundStrategy::new);
            DailyResult again = simulation.runWithStrategy(season, market(7L), ManipulationScenario.MA_REFERENCE, Set.of(),
                    MaBackgroundStrategy::new);
            check(run.intervals().equals(again.intervals()), "Same seed, fresh MA: identical run (" + season + ").");
            DailyResult first = simulation.runWithStrategy(season, market(7L), ManipulationScenario.MA_REFERENCE, Set.of(), reused);
            DailyResult second = simulation.runWithStrategy(season, market(7L), ManipulationScenario.MA_REFERENCE, Set.of(), reused);
            check(first.intervals().equals(run.intervals()) && second.intervals().equals(run.intervals()),
                    "One MA instance used for two runs must start anew each time (" + season + ").");

            Set<Double> prices = new HashSet<>();
            int bids = 0;
            int buyBidsBelowOldFloor = 0;
            int buyBidsAtFloor = 0;
            for (IntervalResult r : run.intervals()) {
                for (Bid bid : r.bids()) {
                    bids++;
                    prices.add(bid.reportedPriceEURPerKWh());
                    String id = bid.participantId();
                    check(!bid.strategicPriceDeviation() && !bid.capacityWithholding(),
                            "MA bids carry no manipulation flag (" + id + ", slot " + r.slot() + ").");
                    check(bid.reportedQuantityKWh() == bid.trueQuantityKWh() && bid.reportedQuantityKWh() >= MaBackgroundStrategy.MIN_BID_KWH,
                            "MA bids its own quantity, at least 0.001 kWh (" + id + ", slot " + r.slot() + ").");
                    double price = bid.reportedPriceEURPerKWh();
                    if (bid.role() == Role.SELL) {
                        check(price >= cost.get(id) && price <= SimulationConfig.GRID_BUY_PRICE,
                                "MA seller " + id + " bids " + price + " below its own cost " + cost.get(id) + " (slot " + r.slot() + ").");
                    } else {
                        check(price <= value.get(id) && price >= MaHousehold.BUY_FLOOR,
                                "MA buyer " + id + " bids " + price + " above its own value " + value.get(id) + " or below 0.077 (slot " + r.slot() + ").");
                        if (price < 0.08) buyBidsBelowOldFloor++;
                        if (price <= MaHousehold.BUY_FLOOR + 1e-9) buyBidsAtFloor++;
                    }
                    if (r.slot() == 0) checkClose(MaHousehold.START_PRICE, price, "In slot 0 every MA bid is 0.22.");
                }
            }
            check(bids > 0 && prices.size() > 5, "MA prices must move during the week (" + season + ": " + prices.size() + " prices).");
            weeksBuyBidsBelowOldFloor += buyBidsBelowOldFloor;
            weeksBuyBidsAtFloor += buyBidsAtFloor;
            System.out.println(season + ": MA buy bids in [0.077, 0.08) " + buyBidsBelowOldFloor
                    + ", at or below 0.077 " + buyBidsAtFloor);
            checkReplay(run, community, cost, value, season);
        }
        check(weeksBuyBidsBelowOldFloor > 0, "INCONCLUSIVE: no MA buy bid in [0.077, 0.08) in any week; the new buy floor would have no effect.");
        check(weeksBuyBidsAtFloor > 0, "INCONCLUSIVE: no MA buy bid at 0.077 in any week; the floor is never reached.");
        checkHistoryGuard(simulation);
    }

    /**
     * Recomputes every MA bid price of the week directly from the interval results (bid counts, own bid and own
     * matched quantity of the previous slot), without the adapter and without MarketHistory.
     */
    private static void checkReplay(DailyResult run, List<Participant> community, Map<String, Double> cost,
            Map<String, Double> value, Season season) {
        Map<String, MaHousehold> replay = new HashMap<>();
        for (Participant p : community) replay.put(p.id(), new MaHousehold(cost.get(p.id()), value.get(p.id()), MaHousehold.BUY_FLOOR));
        for (IntervalResult r : run.intervals()) {
            Map<String, Bid> byId = new HashMap<>();
            for (Bid bid : r.bids()) {
                byId.put(bid.participantId(), bid);
                double expected = replay.get(bid.participantId()).price(bid.role());
                check(bid.reportedPriceEURPerKWh() == expected, "Replay: " + bid.participantId() + " slot " + r.slot() + " ("
                        + season + ") bids " + bid.reportedPriceEURPerKWh() + ", MA rule gives " + expected + ".");
            }
            Map<String, ParticipantSettlement> settlements = new HashMap<>();
            for (ParticipantSettlement s : r.settlements()) settlements.put(s.participantId(), s);
            for (Participant p : community) {
                Bid bid = byId.get(p.id());
                if (bid == null) {
                    replay.get(p.id()).afterNoBid(r.activeBuyBidCount(), r.activeSellBidCount());
                } else {
                    ParticipantSettlement s = settlements.get(p.id());
                    double matched = bid.role() == Role.SELL ? s.matchedSellKWh() : s.matchedBuyKWh();
                    replay.get(p.id()).afterOwnBid(bid.role(), matched, r.activeBuyBidCount(), r.activeSellBidCount());
                }
            }
        }
    }

    /** The adapter rejects a history that skips slots (it must see every slot exactly once). */
    private static void checkHistoryGuard(DailySimulation simulation) {
        DailyResult run = simulation.runWithStrategy(Season.SPRING, market(7L), ManipulationScenario.MA_REFERENCE, Set.of(),
                MaBackgroundStrategy::new);
        MaBackgroundStrategy fresh = new MaBackgroundStrategy();
        fresh.createBids(run.intervals().get(0).trueTypes(), ManipulationScenario.MA_REFERENCE, Set.of(), MarketHistory.of(List.of()));
        MarketHistory skipping = MarketHistory.of(run.intervals().subList(0, 2));
        try {
            fresh.createBids(run.intervals().get(2).trueTypes(), ManipulationScenario.MA_REFERENCE, Set.of(), skipping);
            throw new AssertionError("A history that skips a slot must be rejected.");
        } catch (IllegalStateException expected) {
            // expected
        }
        check(fresh.household("P11") != null && fresh.household("P11").sellFloor() == 0.0794,
                "P11 gets its EEG cost 7.94 ct as MA sell floor.");
    }

    private static ReferenceMarket market(long seed) {
        return new ReferenceMarket(seed, null, null);
    }

    private static void sellHit(MaHousehold h, int buyBids, int sellBids) { h.afterOwnBid(Role.SELL, 1.0, buyBids, sellBids); }

    private static void sellMiss(MaHousehold h, int times) {
        for (int i = 0; i < times; i++) h.afterOwnBid(Role.SELL, 0.0, BALANCED_B, BALANCED_S);
    }

    private static void buyMiss(MaHousehold h, int times) {
        for (int i = 0; i < times; i++) h.afterOwnBid(Role.BUY, 0.0, BALANCED_B, BALANCED_S);
    }

    private interface Action { void run(); }

    private static void expectFailure(Action action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void checkClose(double expected, double actual, String message) {
        if (Math.abs(expected - actual) > EPS) throw new AssertionError(message + " Expected " + expected + ", found " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
