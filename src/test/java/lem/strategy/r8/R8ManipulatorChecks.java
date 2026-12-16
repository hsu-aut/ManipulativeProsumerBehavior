package lem.strategy.r8;

import lem.DailySimulation;
import lem.Main;
import lem.R8CallChecks;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.market.AllocationSolver;
import lem.market.QuantitySettlement;
import lem.market.ReferenceMarket;
import lem.metrics.DailyAggregator;
import lem.metrics.PriceSetters;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Role;
import lem.model.Season;
import lem.model.TrueType;
import lem.model.TruePriceModel;
import lem.observation.MarketHistory;
import lem.strategy.BidStrategy;
import lem.strategy.MaBackgroundStrategy;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * R8: checks of the manipulator strategy, in the order of the specification's test table. Weeks run in
 * the market (EEG groups, the clearing, lot, settlement GRID), summer week, seed 1 unless stated otherwise.
 * The call checks (TC9) need package-private parts of Main and live in {@link R8CallChecks}.
 */
public final class R8ManipulatorChecks {
    private static final double EPS = 1e-12;
    static final String P11 = "P11";
    private static final Season SEASON = Season.SUMMER;

    private R8ManipulatorChecks() { }

    public static void run(Path data) throws Exception {
        DailySimulation simulation = simulation(data);
        checkNeverEqualsMaReference(simulation);   // TC1
        checkNeverEqualsMaReferenceWithForecast(data, System.out);
        checkMaReplayEqualsMaState(simulation);    // TC7
        checkRule();                               // TC6
        checkTrigger();
        checkAdaptiveWithoutRoom(simulation);      // TC2
        checkAlwaysAtOwnLimit(simulation);         // TC3
        checkLimitsAndManipulatedSlots(simulation); // TC4, TC5
        checkSeedsAndOtherHousehold(data, simulation); // TC8
        checkCounterChecks(simulation);            // counter-checks TC1, TC4
        checkReferenceBid(simulation);
        checkGainSplit(simulation);
        checkPriceSetters(simulation);
        checkGroupMemberWithoutBid();
        checkGroupIndependent(simulation);
        checkGroupLimitCases(simulation);
        checkOutputs(data);                        // TC10, TC9 (files)
        checkWithholdingBid();
        checkWithholdingMarket();
        checkWithholdingWeek(simulation);          // in the process (TC2 is a trial run)
        checkWithholdingOutputs(data);             // in the process
        checkGroupWithholding(data);
        R8CallChecks.run();
    }

    // ---- a group of manipulators --------------------------------------------------------------------------

    private static lem.model.Participant participant(String id) {
        return CommunityFactory.community(Composition.Z0).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private static Bid bidOf(List<Bid> bids, String id) {
        return bids.stream().filter(b -> b.participantId().equals(id)).findFirst().orElse(null);
    }

    /** Same bid up to 1e-12 in the price; both null counts as the same (no bid). */
    private static boolean sameBid(Bid a, Bid b) {
        if (a == null || b == null) return a == b;
        return a.participantId().equals(b.participantId()) && a.role() == b.role() && a.slot() == b.slot()
                && a.reportedQuantityKWh() == b.reportedQuantityKWh() && a.trueQuantityKWh() == b.trueQuantityKWh()
                && Math.abs(a.reportedPriceEURPerKWh() - b.reportedPriceEURPerKWh()) <= EPS
                && a.strategicPriceDeviation() == b.strategicPriceDeviation();
    }

    /**
     * in a slot where the first member (in the order of {@code types}) has no bid and the
     * second has one, the second still gets the manipulator bid (ALWAYS, fixed limits: seller at 0.077), not MA.
     * Invented slot 0: P11 inactive, P13 sells 1 kWh at its own limit 0.082.
     */
    private static void checkGroupMemberWithoutBid() {
        TrueType idle = new TrueType(participant(P11), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, Role.INACTIVE, 0.0,
                0.0794, 0.345);
        TrueType seller = new TrueType(participant("P13"), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, Role.SELL, 1.0,
                0.082, 0.345);
        List<TrueType> types = List.of(idle, seller);
        MarketHistory empty = MarketHistory.of(List.of());
        ManipulatorParams group = ManipulatorParams.defaults(List.of(P11, "P13"), ManipulatorParams.Behavior.ALWAYS);
        List<Bid> bids = new R8ManipulatorStrategy(group).createBids(types, ManipulationScenario.R8_MANIPULATOR,
                Set.of(P11, "P13"), empty);
        List<Bid> ma = new MaBackgroundStrategy().createBids(types, ManipulationScenario.MA_REFERENCE, Set.of(), empty);
        Bid p13 = bidOf(bids, "P13"), p13Ma = bidOf(ma, "P13");
        check(bidOf(bids, P11) == null && bids.size() == 1, "P11 has no bid in the slot, found " + bids);
        check(p13Ma != null && Math.abs(p13Ma.reportedPriceEURPerKWh() - 0.077) > 1e-6,
                "the MA price of P13 must differ from 0.077, else the check says nothing; found " + p13Ma);
        check(p13 != null && Math.abs(p13.reportedPriceEURPerKWh() - 0.077) <= EPS && p13.strategicPriceDeviation(),
                "P13 must get the manipulator bid 0.077 although P11 before it has no bid; found " + p13
                        + " (MA would be " + p13Ma.reportedPriceEURPerKWh() + ")");
        System.out.println("P11 without bid, P13 bids " + p13.reportedPriceEURPerKWh() + " (MA "
                + p13Ma.reportedPriceEURPerKWh() + ")");
    }

    /**
     * helper: runs inside an MA_REFERENCE week and hands the same {@code types} and {@code history} of
     * every slot to three R8 strategies ({P11}, {P13}, {P11, P13}); compares the bids slot by slot.
     */
    private static final class GroupProbe implements BidStrategy {
        final MaBackgroundStrategy inner = new MaBackgroundStrategy();
        final R8ManipulatorStrategy alone11, alone13, pair;
        final String what;
        int slots, p11Bids, p13Bids, p11NotMa, p13NotMa;

        GroupProbe(ManipulatorParams.Behavior behavior) {
            alone11 = new R8ManipulatorStrategy(groupParams(List.of(P11), behavior));
            alone13 = new R8ManipulatorStrategy(groupParams(List.of("P13"), behavior));
            pair = new R8ManipulatorStrategy(groupParams(List.of(P11, "P13"), behavior));
            what = behavior.toString();
        }

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            List<Bid> ma = inner.createBids(types, scenario, forced, history);
            ManipulationScenario r8 = ManipulationScenario.R8_MANIPULATOR;
            List<Bid> a = alone11.createBids(types, r8, Set.of(P11), history);
            List<Bid> c = alone13.createBids(types, r8, Set.of("P13"), history);
            List<Bid> b = pair.createBids(types, r8, Set.of(P11, "P13"), history);
            int slot = types.get(0).slot();
            check(b.size() == ma.size(), what + ": number of bids in slot " + slot);
            for (int i = 0; i < b.size(); i++) {
                String id = ma.get(i).participantId();
                check(b.get(i).participantId().equals(id), what + ": bid order in slot " + slot + " position " + i
                        + ": " + b.get(i).participantId() + " instead of " + id);
                if (!id.equals(P11) && !id.equals("P13")) {
                    check(b.get(i).equals(ma.get(i)), what + ": " + id + " outside the group bids MA, slot " + slot);
                }
            }
            Bid a11 = bidOf(a, P11), b11 = bidOf(b, P11), c13 = bidOf(c, "P13"), b13 = bidOf(b, "P13");
            check(sameBid(a11, b11), what + ": bid of P11 in {P11, P13} must equal {P11} alone, slot " + slot + ": "
                    + b11 + " vs " + a11);
            check(sameBid(c13, b13), what + ": bid of P13 in {P11, P13} must equal {P13} alone, slot " + slot + ": "
                    + b13 + " vs " + c13);
            if (b11 != null) {
                p11Bids++;
                if (!sameBid(b11, bidOf(ma, P11))) p11NotMa++;
            }
            if (b13 != null) {
                p13Bids++;
                if (!sameBid(b13, bidOf(ma, "P13"))) p13NotMa++;
            }
            slots++;
            return ma;
        }
    }

    /** Standard parameters of a group; TRIGGER with a fixed rule and depth limit. */
    private static ManipulatorParams groupParams(List<String> households, ManipulatorParams.Behavior behavior) {
        return behavior == ManipulatorParams.Behavior.TRIGGER
                ? ManipulatorParams.defaultsTrigger(households, TriggerRule.parse("price_before:0.1-0.25/hour:8-11"),
                        TriggerDepth.LIMIT)
                : ManipulatorParams.defaults(households, behavior);
    }

    /**
     * the same types and history to {P11} and {P11, P13}: the bid of P11 is the same (1e-12), P13
     * in the pair bids exactly as {P13} alone, i.e. the manipulator bid, not MA (counted, must be above 0).
     */
    private static void checkGroupIndependent(DailySimulation simulation) {
        for (ManipulatorParams.Behavior behavior : List.of(ManipulatorParams.Behavior.ALWAYS,
                ManipulatorParams.Behavior.ADAPTIVE, ManipulatorParams.Behavior.TRIGGER)) {
            GroupProbe probe = new GroupProbe(behavior);
            simulation.runWithStrategy(SEASON, market(1L), ManipulationScenario.MA_REFERENCE, Set.of(), probe);
            check(probe.slots == SimulationConfig.SLOTS_PER_WEEK, probe.what + ": every slot compared, found " + probe.slots);
            check(probe.p11Bids > 0 && probe.p13Bids > 0 && probe.p11NotMa > 0 && probe.p13NotMa > 0,
                    probe.what + ": both members must bid and deviate from MA in some slots (P11 " + probe.p11NotMa + "/"
                            + probe.p11Bids + ", P13 " + probe.p13NotMa + "/" + probe.p13Bids + ")");
            System.out.println(probe.what + ": " + probe.slots + " slots, P11 = {P11} alone in " + probe.p11Bids
                    + " bids (" + probe.p11NotMa + " not MA), P13 = {P13} alone in " + probe.p13Bids + " bids ("
                    + probe.p13NotMa + " not MA)");
        }
    }

    /**
     * group P02, P06, P14, summer, seeds 1-2. Rule never true = Own limit of the group; rule
     * always true with depth limit = ALWAYS of the group; per member bids, allocations and utility equal
     * (deviation 0). Not empty: per member own active slots > 0, slots with MA price != own limit > 0 (MA_REFERENCE),
     * every bid of the member in Own limit at its own limit, and manipulated slots under ALWAYS > 0.
     */
    private static void checkGroupLimitCases(DailySimulation simulation) {
        List<String> group = List.of("P02", "P06", "P14");
        ManipulatorParams never = ManipulatorParams.defaultsTrigger(group, TriggerRule.parse("price_before:0-0.01"),
                TriggerDepth.LIMIT);
        ManipulatorParams yes = ManipulatorParams.defaultsTrigger(group, TriggerRule.parse("hour:0-24"),
                TriggerDepth.LIMIT);
        ManipulatorParams always = ManipulatorParams.defaults(group, ManipulatorParams.Behavior.ALWAYS);
        int comparisons = 0;
        StringBuilder counts = new StringBuilder();
        for (long seed = 1; seed <= 2; seed++) {
            DailyResult ma = runReference(simulation, seed);
            DailyResult neverRun = runManipulator(simulation, seed, never);
            DailyResult own = runOwnLimit(simulation, seed, always);
            DailyResult yesRun = runManipulator(simulation, seed, yes);
            DailyResult alwaysRun = runManipulator(simulation, seed, always);
            for (String id : group) {
                String where = " (" + id + ", seed " + seed + ")";
                comparisons += compareMember(neverRun, own, id, "never-true vs Own limit" + where);
                comparisons += compareMember(yesRun, alwaysRun, id, "always-true vs ALWAYS" + where);
                int active = 0, maDiffers = 0, manipulated = 0;
                for (Bid bid : bidsOf(own, id)) {
                    if (!bid.active()) continue;
                    active++;
                    check(Math.abs(bid.reportedPriceEURPerKWh() - bid.truePriceEURPerKWh()) <= EPS,
                            "in Own limit every member bids its own limit" + where + ", slot "
                                    + bid.slot() + ": " + bid.reportedPriceEURPerKWh() + " vs " + bid.truePriceEURPerKWh());
                }
                for (Bid bid : bidsOf(ma, id)) {
                    if (bid.active() && Math.abs(bid.reportedPriceEURPerKWh() - bid.truePriceEURPerKWh()) > EPS) maDiffers++;
                }
                for (Bid bid : bidsOf(alwaysRun, id)) if (bid.strategicPriceDeviation()) manipulated++;
                check(active > 0 && maDiffers > 0 && manipulated > 0, "not empty" + where
                        + ": own active slots " + active + ", MA price != own limit " + maDiffers
                        + ", manipulated under ALWAYS " + manipulated);
                counts.append(' ').append(id).append("/s").append(seed).append(": active ").append(active)
                        .append(", MA!=own ").append(maDiffers).append(", ALWAYS manipulated ").append(manipulated).append(';');
            }
        }
        check(comparisons == 12, "2 x 3 members x 2 seeds = 12 comparisons, found " + comparisons);
        System.out.println(comparisons + " comparisons, deviation 0;" + counts);
    }

    /** Bids, allocation and utility of one member equal in both runs (exactly); returns 1 for counting. */
    private static int compareMember(DailyResult a, DailyResult b, String id, String what) {
        check(bidsOf(a, id).equals(bidsOf(b, id)), what + ": bids differ.");
        for (int i = 0; i < a.intervals().size(); i++) {
            var sa = a.intervals().get(i).settlements().stream().filter(s -> s.participantId().equals(id)).toList();
            var sb = b.intervals().get(i).settlements().stream().filter(s -> s.participantId().equals(id)).toList();
            check(sa.equals(sb), what + ": allocation differs in slot " + i);
        }
        double ua = DailyAggregator.participantUtilities(a).get(id), ub = DailyAggregator.participantUtilities(b).get(id);
        check(ua - ub == 0.0, what + ": utility deviation must be 0.0, found " + (ua - ub));
        return 1;
    }

    // ---- TC3: ALWAYS without room bids exactly the own limit -------------------------------------------------------

    private static void checkAlwaysAtOwnLimit(DailySimulation simulation) {
        ManipulatorParams params = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ALWAYS, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.0,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null);
        DailyResult always = runManipulator(simulation, 1L, params);
        int sells = 0, buys = 0, flagged = 0;
        for (Bid bid : bidsOf(always, P11)) {
            if (bid.role() == Role.SELL) {
                sells++;
                check(Math.abs(bid.reportedPriceEURPerKWh() - 0.0794) <= EPS,
                        "TC3: P11 must sell at exactly 0.0794, found " + bid.reportedPriceEURPerKWh());
            } else {
                buys++;
                check(Math.abs(bid.reportedPriceEURPerKWh() - 0.345) <= EPS,
                        "TC3: P11 must buy at exactly 0.345, found " + bid.reportedPriceEURPerKWh());
            }
            if (bid.strategicPriceDeviation()) flagged++;
        }
        check(sells > 0 && buys > 0, "TC3: P11 must sell and buy in the week (" + sells + " sell, " + buys + " buy bids).");
        check(flagged == 0, "TC3: no manipulated slot without room, found " + flagged);
        DailyResult reference = runReference(simulation, 1L);
        int different = 0;
        for (int i = 0; i < always.intervals().size(); i++) {
            if (!always.intervals().get(i).settlements().equals(reference.intervals().get(i).settlements())) different++;
        }
        check(different >= 1 && !sameMarketResults(reference, always),
                "TC3: ALWAYS at the own limit must differ from MA_REFERENCE in at least one slot.");
    }

    // ---- TC4, TC5: limits and manipulated slots ------------------------------------------------------------------

    /** Counts of the manipulator's bids in one run. */
    record Stats(double minSell, double maxBuy, int sellBids, int buyBids, int flaggedSell, int flaggedBuy,
            int activeSellSlots, int activeBuySlots) { }

    /**
     * Checks that the manipulator never bids below {@code sellFloor} or above {@code buyCeiling} and that every other
     * household stays within its own limit (seller: at least its cost, buyer: at most its value). Throws AssertionError
     * on a violation.
     */
    static Stats checkLimits(DailyResult run, String manipulator, double sellFloor, double buyCeiling) {
        double minSell = Double.POSITIVE_INFINITY, maxBuy = Double.NEGATIVE_INFINITY;
        int sellBids = 0, buyBids = 0, flaggedSell = 0, flaggedBuy = 0, activeSell = 0, activeBuy = 0;
        for (IntervalResult r : run.intervals()) {
            for (TrueType type : r.trueTypes()) {
                if (type.participant().id().equals(manipulator) && type.quantityKWh() >= MaBackgroundStrategy.MIN_BID_KWH) {
                    if (type.role() == Role.SELL) activeSell++;
                    if (type.role() == Role.BUY) activeBuy++;
                }
            }
            for (Bid bid : r.bids()) {
                double price = bid.reportedPriceEURPerKWh();
                boolean sell = bid.role() == Role.SELL;
                if (bid.participantId().equals(manipulator)) {
                    if (sell) {
                        sellBids++;
                        minSell = Math.min(minSell, price);
                        if (bid.strategicPriceDeviation()) flaggedSell++;
                        check(price >= sellFloor - EPS, "TC4: manipulator sells at " + price + ", below " + sellFloor
                                + " (slot " + r.slot() + ").");
                    } else {
                        buyBids++;
                        maxBuy = Math.max(maxBuy, price);
                        if (bid.strategicPriceDeviation()) flaggedBuy++;
                        check(price <= buyCeiling + EPS, "TC4: manipulator buys at " + price + ", above " + buyCeiling
                                + " (slot " + r.slot() + ").");
                    }
                } else if (sell) {
                    check(price >= bid.truePriceEURPerKWh() - EPS, "TC4: " + bid.participantId() + " sells at " + price
                            + ", below its cost " + bid.truePriceEURPerKWh() + " (slot " + r.slot() + ").");
                } else {
                    check(price <= bid.truePriceEURPerKWh() + EPS, "TC4: " + bid.participantId() + " buys at " + price
                            + ", above its value " + bid.truePriceEURPerKWh() + " (slot " + r.slot() + ").");
                }
            }
        }
        return new Stats(minSell, maxBuy, sellBids, buyBids, flaggedSell, flaggedBuy, activeSell, activeBuy);
    }

    private static void checkLimitsAndManipulatedSlots(DailySimulation simulation) {
        DailyResult always = runManipulator(simulation, 1L,
                ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ALWAYS));
        Stats stats = checkLimits(always, P11, 0.077, 0.36);
        check(Math.abs(stats.minSell() - 0.077) <= EPS && Math.abs(stats.maxBuy() - 0.36) <= EPS,
                "TC4: ALWAYS bids exactly at the limits 0.077 / 0.36, found " + stats.minSell() + " / " + stats.maxBuy());
        // TC5: every own active slot is manipulated (P11 sells and buys, both roles are checked).
        check(stats.activeSellSlots() > 0 && stats.activeBuySlots() > 0,
                "TC5: P11 must have active sell and buy slots (" + stats.activeSellSlots() + ", " + stats.activeBuySlots() + ").");
        check(stats.sellBids() == stats.activeSellSlots() && stats.buyBids() == stats.activeBuySlots(),
                "TC5: P11 bids in every own active slot.");
        check(stats.flaggedSell() == stats.activeSellSlots() && stats.flaggedBuy() == stats.activeBuySlots(),
                "TC5: ALWAYS: manipulated slots = own active sell slots + own active buy slots; found "
                        + stats.flaggedSell() + " of " + stats.activeSellSlots() + " sell and " + stats.flaggedBuy() + " of "
                        + stats.activeBuySlots() + " buy.");

        DailyResult adaptive = runManipulator(simulation, 1L,
                ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ADAPTIVE));
        Stats a = checkLimits(adaptive, P11, 0.077, 0.36);
        check(a.flaggedSell() + a.flaggedBuy() > 0,
                "TC5: ADAPTIVE with standard values must have manipulated slots (sell " + a.flaggedSell() + ", buy "
                        + a.flaggedBuy() + ").");
        System.out.println("R8 ADAPTIVE P11 summer seed 1: manipulated slots sell " + a.flaggedSell() + "/" + a.sellBids()
                + ", buy " + a.flaggedBuy() + "/" + a.buyBids() + ", min sell " + a.minSell() + ", max buy " + a.maxBuy());
    }

    // ---- counter-checks: the checks above must be able to fail ------------------------------------------------------

    /** Like R8ManipulatorStrategy, but the manipulator's MA price is replayed from an observation lacking the last slot. */
    private static final class LaggingStrategy implements BidStrategy {
        private final ManipulatorParams params;
        private final MaBackgroundStrategy others = new MaBackgroundStrategy();

        LaggingStrategy(ManipulatorParams params) { this.params = params; }

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            List<Bid> bids = new ArrayList<>(others.createBids(types, scenario, forced, history));
            for (TrueType type : types) {
                if (!params.households().contains(type.participant().id())) continue;
                for (int i = 0; i < bids.size(); i++) {
                    if (!bids.get(i).participantId().equals(type.participant().id())) continue;
                    var full = history.observationFor(type);
                    int n = full.publicHistory().size();
                    var lagged = new lem.observation.AgentObservation(type,
                            n == 0 ? List.of() : List.copyOf(full.publicHistory().subList(0, n - 1)),
                            full.ownHistory().isEmpty() ? List.of()
                                    : List.copyOf(full.ownHistory().subList(0, full.ownHistory().size() - 1)));
                    double price = ManipulatorRule.decide(lagged, params, MaReplay.price(lagged)).price();
                    Bid old = bids.get(i);
                    bids.set(i, new Bid(old.participantId(), old.role(), old.slot(), old.trueQuantityKWh(),
                            old.reportedQuantityKWh(), old.truePriceEURPerKWh(), price, false, false));
                }
            }
            return bids;
        }
    }

    private static void checkCounterChecks(DailySimulation simulation) {
        // TC1 with a MaReplay that lags one slot behind must fail.
        DailyResult reference = runReference(simulation, 1L);
        DailyResult lagging = simulation.runWithStrategy(SEASON, market(1L), ManipulationScenario.R8_MANIPULATOR,
                Set.of(P11), new LaggingStrategy(ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.NEVER)));
        check(!sameMarketResults(reference, lagging),
                "Counter-check TC1: a MaReplay shifted by one slot must differ from MA_REFERENCE.");
        check(sameMarketResults(reference, runManipulator(simulation, 1L,
                ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.NEVER))),
                "Counter-check TC1: after the reset NEVER equals MA_REFERENCE again.");

        // TC4 against a run whose seller limit is L - 0.001 must fail.
        ManipulatorParams lower = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ALWAYS, true,
                0.077 - 0.001, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.0, ManipulatorParams.DEFAULT_STEP, null, null, null, null);
        boolean failed = false;
        try {
            checkLimits(runManipulator(simulation, 1L, lower), P11, 0.077, 0.36);
        } catch (AssertionError expected) {
            failed = expected.getMessage().startsWith("TC4: manipulator sells at");
        }
        check(failed, "Counter-check TC4: a manipulator with limit L - 0.001 must violate the limit check.");
    }

    // ---- TC2: ADAPTIVE without room = MA_REFERENCE -----------------------------------------------------------------

    private static void checkAdaptiveWithoutRoom(DailySimulation simulation) {
        ManipulatorParams params = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ADAPTIVE, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.0,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null);
        DailyResult reference = runReference(simulation, 1L);
        DailyResult adaptive = runManipulator(simulation, 1L, params);
        check(sameMarketResults(reference, adaptive), "TC2: ADAPTIVE without room must equal MA_REFERENCE.");
        check(DailyAggregator.participantUtilities(adaptive).get(P11).equals(
                DailyAggregator.participantUtilities(reference).get(P11)), "TC2: gain exactly 0.");
    }

    // ---- TC6: the rule on invented observations ---------------------------------------------------------------------

    private static TrueType type(Role role, double f, double w, int slot) {
        lem.model.Participant p11 = CommunityFactory.community(Composition.Z0).stream()
                .filter(p -> p.id().equals(P11)).findFirst().orElseThrow();
        return new TrueType(p11, slot, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, role, 1.0, f, w);
    }

    private static lem.observation.PublicSlotOutcome pub(int slot, double clearing) {
        boolean trade = !Double.isNaN(clearing);
        return new lem.observation.PublicSlotOutcome(slot, trade,
                trade ? java.util.OptionalDouble.of(clearing) : java.util.OptionalDouble.empty(), 5, 5);
    }

    private static lem.observation.OwnSlotOutcome own(Role role, double price, lem.observation.FillStatus fill) {
        return new lem.observation.OwnSlotOutcome(0, role, 1.0, 1.0, price, price, 0.0, fill, 0.0, false);
    }

    /** One reference slot 0 (price, fill, clearing price or NaN for no trade), decision in slot 1. */
    private static ManipulatorRule.Decision rule(Role role, double f, double w, double p, lem.observation.FillStatus fill,
            double clearing, double m, ManipulatorParams params) {
        var obs = new lem.observation.AgentObservation(type(role, f, w, 1), List.of(pub(0, clearing)),
                List.of(own(role, p, fill)));
        return ManipulatorRule.decide(obs, params, m);
    }

    private static void expect(String what, double price, ManipulatorRule.Reason reason, ManipulatorRule.Decision d) {
        check(Math.abs(d.price() - price) <= 1e-9 && d.reason() == reason,
                "TC6 " + what + ": expected " + price + " (" + reason + "), found " + d.price() + " (" + d.reason() + ").");
    }

    private static void checkRule() {
        var none = lem.observation.FillStatus.NONE;
        var full = lem.observation.FillStatus.FULL;
        var part = lem.observation.FillStatus.PARTIAL;
        ManipulatorParams def = ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ADAPTIVE);
        Role sell = Role.SELL, buy = Role.BUY;
        double f = 0.0794;
        expect("entry", 0.0784, ManipulatorRule.Reason.ENTRY, rule(sell, f, 0.345, f, none, 0.0800, f, def));
        expect("entry from PARTIAL", 0.0784, ManipulatorRule.Reason.ENTRY, rule(sell, f, 0.345, f, part, 0.0800, f, def));
        expect("step 2", 0.0774, ManipulatorRule.Reason.STEP_AWAY, rule(sell, f, 0.345, 0.0784, none, 0.0800, f, def));
        expect("step to L", 0.0770, ManipulatorRule.Reason.STEP_AWAY, rule(sell, f, 0.345, 0.0774, none, 0.0800, f, def));
        expect("stay at L", 0.0770, ManipulatorRule.Reason.STEP_AWAY, rule(sell, f, 0.345, 0.0770, none, 0.0800, f, def));
        expect("FULL from L", 0.0780, ManipulatorRule.Reason.STEP_BACK, rule(sell, f, 0.345, 0.0770, full, 0.0800, 0.0850, def));
        expect("FULL back to MA", 0.0850, ManipulatorRule.Reason.RETURN_TO_MA,
                rule(sell, f, 0.345, 0.0790, full, 0.0800, 0.0850, def));
        expect("hold without trade", 0.0784, ManipulatorRule.Reason.HOLD,
                rule(sell, f, 0.345, 0.0784, none, Double.NaN, 0.0850, def));
        expect("m ignored in manipulation mode", 0.0774, ManipulatorRule.Reason.STEP_AWAY,
                rule(sell, f, 0.345, 0.0784, none, 0.0800, 0.0900, def));
        expect("MA above f", 0.10, ManipulatorRule.Reason.MA, rule(sell, f, 0.345, f, none, 0.0800, 0.10, def));
        expect("no entry after FULL", 0.0794, ManipulatorRule.Reason.MA, rule(sell, f, 0.345, f, full, 0.0800, f, def));
        expect("no entry without trade", 0.0794, ManipulatorRule.Reason.MA,
                rule(sell, f, 0.345, f, none, Double.NaN, f, def));
        expect("c below f", 0.0780, ManipulatorRule.Reason.ENTRY, rule(sell, f, 0.345, f, none, 0.0790, f, def));
        expect("jump below the clearing price", 0.0795, ManipulatorRule.Reason.ENTRY,
                rule(sell, 0.0820, 0.345, 0.0820, none, 0.0805, 0.0820, def));
        expect("group 6 has no room", 0.0770, ManipulatorRule.Reason.MA, rule(sell, 0.0770, 0.345, 0.0770, none, 0.0800, 0.0770, def));
        expect("no reference slot", 0.0794, ManipulatorRule.Reason.MA, ManipulatorRule.decide(
                new lem.observation.AgentObservation(type(sell, f, 0.345, 0), List.of(), List.of()), def, 0.0794));
        expect("buyer entry", 0.351, ManipulatorRule.Reason.ENTRY, rule(buy, 0.0794, 0.348, 0.348, none, 0.350, 0.348, def));
        expect("buyer step", 0.352, ManipulatorRule.Reason.STEP_AWAY, rule(buy, 0.0794, 0.348, 0.351, none, 0.350, 0.348, def));
        expect("buyer at U", 0.36, ManipulatorRule.Reason.STEP_AWAY, rule(buy, 0.0794, 0.348, 0.36, none, 0.350, 0.348, def));
        expect("buyer FULL back", 0.351, ManipulatorRule.Reason.STEP_BACK, rule(buy, 0.0794, 0.348, 0.352, full, 0.350, 0.30, def));
        expect("buyer back to MA", 0.30, ManipulatorRule.Reason.RETURN_TO_MA,
                rule(buy, 0.0794, 0.348, 0.349, full, 0.350, 0.30, def));
        expect("buyer hold", 0.351, ManipulatorRule.Reason.HOLD,
                rule(buy, 0.0794, 0.348, 0.351, none, Double.NaN, 0.30, def));
        // Without room (fixed limit off, x = 0) the entry candidate is never below f: MA.
        ManipulatorParams noRoom = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ADAPTIVE, false, 0.077, 0.36, 0.0, 0.001,
                null, null, null, null);
        expect("no room", 0.0794, ManipulatorRule.Reason.MA, rule(sell, f, 0.345, f, none, 0.0800, f, noRoom));
    }

    // ---- trigger rule on invented observations -------------------------------------------------------

    private static lem.observation.PublicSlotOutcome pubAt(int slot, double clearing, int buys, int sells) {
        boolean trade = !Double.isNaN(clearing);
        return new lem.observation.PublicSlotOutcome(slot, trade,
                trade ? java.util.OptionalDouble.of(clearing) : java.util.OptionalDouble.empty(), buys, sells);
    }

    /** Public slots 0..count-1 without trade, except the given (slot, price) pairs. */
    private static List<lem.observation.PublicSlotOutcome> pubs(int count, double... slotAndPrice) {
        List<lem.observation.PublicSlotOutcome> list = new ArrayList<>();
        for (int s = 0; s < count; s++) {
            double price = Double.NaN;
            for (int i = 0; i < slotAndPrice.length; i += 2) if ((int) slotAndPrice[i] == s) price = slotAndPrice[i + 1];
            list.add(pubAt(s, price, 5, 5));
        }
        return list;
    }

    private static lem.observation.OwnSlotOutcome ownAt(int slot, Role role, double reported, double actual, double price,
            lem.observation.FillStatus fill) {
        return new lem.observation.OwnSlotOutcome(slot, role, reported, actual, price, price, 0.0, fill, 0.0, false);
    }

    private static ManipulatorParams trig(String rule, String depth) {
        return new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.TRIGGER, true, 0.077, 0.36, 0.0, 0.001,
                TriggerRule.parse(rule), TriggerDepth.parse(depth), null, null);
    }

    private static ManipulatorRule.Decision trigger(Role role, double f, double w, int slot,
            List<lem.observation.PublicSlotOutcome> pubs, List<lem.observation.OwnSlotOutcome> owns, String rule,
            String depth) {
        return ManipulatorRule.decide(new lem.observation.AgentObservation(type(role, f, w, slot), pubs, owns),
                trig(rule, depth), 0.5);
    }

    private static void checkTrigger() {
        var none = lem.observation.FillStatus.NONE;
        var full = lem.observation.FillStatus.FULL;
        var part = lem.observation.FillStatus.PARTIAL;
        var on = ManipulatorRule.Reason.TRIGGER_ON;
        var own = ManipulatorRule.Reason.OWN_LIMIT;
        double f = 0.0794;
        Role sell = Role.SELL, buy = Role.BUY;
        List<lem.observation.OwnSlotOutcome> noOwn = List.of();
        String pd = "price_before:0.10-0.15";
        expect("TC4 price 0.12", 0.077, on, trigger(sell, f, 0.345, 1, pubs(1, 0, 0.12), noOwn, pd, "limit"));
        expect("TC4 price 0.08", f, own, trigger(sell, f, 0.345, 1, pubs(1, 0, 0.08), noOwn, pd, "limit"));
        expect("TC4 no trade in t-1, 0.12 in t-2", f, own, trigger(sell, f, 0.345, 2, pubs(2, 0, 0.12), noOwn, pd, "limit"));
        expect("TC4 buyer", 0.36, on, trigger(buy, 0.0794, 0.345, 5, pubs(5), noOwn, "hour:0-24", "limit"));
        expect("TC4 hour 15:45", 0.077, on, trigger(sell, f, 0.345, 63, pubs(63), noOwn, "hour:9-16", "limit"));
        expect("TC4 hour 16:00", f, own, trigger(sell, f, 0.345, 64, pubs(64), noOwn, "hour:9-16", "limit"));
        // price_previous_day, checked directly at the signal: unknown in slot 95 (slot 0 is t-95, not t-96), price of slot 0 in slot 96
        var previousDaySignal = TriggerRule.Signal.PRICE_PREVIOUS_DAY;
        check(previousDaySignal.value(new lem.observation.AgentObservation(type(sell, f, 0.345, 95), pubs(95, 0, 0.12), noOwn)).isEmpty(),
                "TC4 price_previous_day in slot 95 is unknown, although slot 0 holds a price.");
        var previousDay96 = previousDaySignal.value(new lem.observation.AgentObservation(type(sell, f, 0.345, 96), pubs(96, 0, 0.12), noOwn));
        check(previousDay96.isPresent() && Math.abs(previousDay96.getAsDouble() - 0.12) <= 1e-9,
                "TC4 price_previous_day in slot 96 is the price of slot 0 (0.12), found " + previousDay96);
        String previous_day = "price_previous_day:0.10-0.15/hour:0-24";
        expect("TC4 previous_day slot 96 = slot 0 (in range)", 0.077, on,
                trigger(sell, f, 0.345, 96, pubs(96, 0, 0.12), noOwn, previous_day, "limit"));
        expect("TC4 previous_day slot 96 known, out of range", f, own,
                trigger(sell, f, 0.345, 96, pubs(96, 0, 0.20), noOwn, previous_day, "limit"));
        expect("TC4 previous_day slot 96, slot 1 or 2 hold the price only", f, own,
                trigger(sell, f, 0.345, 96, pubs(96, 1, 0.12, 2, 0.12, 0, 0.20), noOwn, previous_day, "limit"));
        var o = new lem.observation.AgentObservation(type(sell, f, 0.345, 1), pubs(1), List.of(
                ownAt(0, sell, 1.0, 1.0, f, full)));
        check(TriggerRule.Signal.LAST_SERVED.value(o).getAsDouble() == 1.0, "TC4 last_served after FULL is 1.");
        o = new lem.observation.AgentObservation(type(sell, f, 0.345, 1), pubs(1), List.of(ownAt(0, sell, 1.0, 1.0, f, part)));
        check(TriggerRule.Signal.LAST_SERVED.value(o).getAsDouble() == 0.0, "TC4 last_served after PARTIAL is 0.");
        o = new lem.observation.AgentObservation(type(sell, f, 0.345, 1), List.of(pubAt(0, 0.1, 4, 6)), noOwn);
        check(Math.abs(TriggerRule.Signal.BIDS_BEFORE.value(o).getAsDouble() - 1.5) <= 1e-9, "TC4 bids_before 6/4 is 1.5.");
        o = new lem.observation.AgentObservation(type(sell, f, 0.345, 1), List.of(pubAt(0, 0.1, 0, 6)), noOwn);
        check(TriggerRule.Signal.BIDS_BEFORE.value(o).isEmpty(), "TC4 bids_before without a buy bid is unknown.");
        expect("TC4 + with a false condition", f, own,
                trigger(sell, f, 0.345, 1, pubs(1, 0, 0.20), noOwn, "hour:0-24+" + pd, "limit"));
        expect("TC4 + both true", 0.077, on, trigger(sell, f, 0.345, 1, pubs(1, 0, 0.12), noOwn, "hour:0-24+" + pd, "limit"));
        expect("TC4 / unknown first, second decides", 0.077, on,
                trigger(sell, f, 0.345, 1, pubs(1), noOwn, pd + "/hour:0-24", "limit"));
        expect("TC4 / known first decides (false)", f, own,
                trigger(sell, f, 0.345, 1, List.of(pubAt(0, 0.1, 4, 6)), noOwn, "bids_before:0-1/hour:0-24", "limit"));
        expect("TC4 role:1-2 as buyer", 0.345, own, trigger(buy, f, 0.345, 1, pubs(1), noOwn, "role:1-2", "limit"));

        // depth: seller f 0.082, L 0.077, rule true
        String yes = "hour:0-24";
        expect("TC4 limit", 0.077, on, trigger(sell, 0.082, 0.345, 1, pubs(1), noOwn, yes, "limit"));
        expect("TC4 fixed:0.002", 0.080, on, trigger(sell, 0.082, 0.345, 1, pubs(1), noOwn, yes, "fixed:0.002"));
        expect("TC4 fixed:0.01", 0.077, on, trigger(sell, 0.082, 0.345, 1, pubs(1), noOwn, yes, "fixed:0.01"));
        expect("TC4 price_before 0.081", 0.080, on, trigger(sell, 0.082, 0.345, 1, pubs(1, 0, 0.081), noOwn, yes, "price_before"));
        expect("TC4 price_before 0.090", 0.082, own, trigger(sell, 0.082, 0.345, 1, pubs(1, 0, 0.090), noOwn, yes, "price_before"));
        expect("TC4 price_before without trade", 0.082, own, trigger(sell, 0.082, 0.345, 1, pubs(1), noOwn, yes, "price_before"));
        expect("TC4 buyer fixed:0.002", 0.347, on, trigger(buy, 0.0794, 0.345, 1, pubs(1), noOwn, yes, "fixed:0.002"));

        // moving (P11, f 0.0794, s 0.001)
        List<lem.observation.PublicSlotOutcome> trade = pubs(1, 0, 0.0800), noTrade = pubs(1);
        expect("TC4 moving entry", 0.0784, ManipulatorRule.Reason.ENTRY,
                trigger(sell, f, 0.345, 1, trade, List.of(ownAt(0, sell, 1.0, 1.0, f, none)), yes, "moving"));
        expect("TC4 moving step 2", 0.0774, ManipulatorRule.Reason.STEP_AWAY,
                trigger(sell, f, 0.345, 1, trade, List.of(ownAt(0, sell, 1.0, 1.0, 0.0784, none)), yes, "moving"));
        expect("TC4 moving step to L", 0.077, ManipulatorRule.Reason.STEP_AWAY,
                trigger(sell, f, 0.345, 1, trade, List.of(ownAt(0, sell, 1.0, 1.0, 0.0774, none)), yes, "moving"));
        expect("TC4 moving FULL back to f", f, own,
                trigger(sell, f, 0.345, 1, trade, List.of(ownAt(0, sell, 1.0, 1.0, 0.0784, full)), yes, "moving"));
        expect("TC4 moving FULL at f", f, own,
                trigger(sell, f, 0.345, 1, trade, List.of(ownAt(0, sell, 1.0, 1.0, f, full)), yes, "moving"));
        expect("TC4 moving hold without trade", 0.0784, ManipulatorRule.Reason.HOLD,
                trigger(sell, f, 0.345, 1, noTrade, List.of(ownAt(0, sell, 1.0, 1.0, 0.0784, none)), yes, "moving"));
        expect("TC4 moving rule false -> f", f, own,
                trigger(sell, f, 0.345, 1, trade, List.of(ownAt(0, sell, 1.0, 1.0, 0.0784, none)), "hour:1-24", "moving"));
        expect("TC4 moving restart after rule false", f, own,
                trigger(sell, f, 0.345, 2, pubs(2, 1, 0.0800), List.of(ownAt(1, sell, 1.0, 1.0, f, full)), yes, "moving"));

        // TC5: own_error reads actual quantities up to t-2 only
        List<lem.observation.OwnSlotOutcome> eight = new ArrayList<>();
        for (int s = 0; s < 8; s++) eight.add(ownAt(s, sell, 1.0, 1.2, f, none));
        var errors = TriggerRule.Signal.OWN_ERROR;
        var at9 = type(sell, f, 0.345, 9);
        check(Math.abs(errors.value(new lem.observation.AgentObservation(at9, pubs(9), eight)).getAsDouble() - 0.2) <= 1e-9,
                "TC5: own_error with 8 entries up to t-2 is 0.2.");
        List<lem.observation.OwnSlotOutcome> withLast = new ArrayList<>(eight);
        withLast.add(ownAt(8, sell, 1.0, 6.0, f, none));
        check(Math.abs(errors.value(new lem.observation.AgentObservation(at9, pubs(9), withLast)).getAsDouble() - 0.2) <= 1e-9,
                "TC5: an entry in t-1 with error 5.0 must not change own_error (0.2).");
        List<lem.observation.OwnSlotOutcome> seven = new ArrayList<>(eight.subList(1, 8));
        check(errors.value(new lem.observation.AgentObservation(at9, pubs(9), seven)).isEmpty(),
                "TC5: own_error with 7 entries up to t-2 is unknown.");
        seven.add(ownAt(8, sell, 1.0, 6.0, f, none));
        check(errors.value(new lem.observation.AgentObservation(at9, pubs(9), seven)).isEmpty(),
                "TC5: 7 entries up to t-2 plus one in t-1 is still unknown.");

        // constructor: trigger and depth exactly with TRIGGER
        boolean rejected = false;
        try {
            new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ALWAYS, true, 0.077, 0.36, 0.0, 0.001,
                    TriggerRule.parse(yes), null, null, null);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "trigger without TRIGGER must be rejected.");
        rejected = false;
        try {
            new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ALWAYS, true, 0.077, 0.36, 0.0, 0.001,
                    null, null, TriggerRule.parse(yes), null);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "buyTrigger without TRIGGER must be rejected.");
        checkBuyTrigger();
        checkPriceCondition();
        checkWideLimits();
    }

    // ---- price condition with a margin per role (--price-condition) -----------------------------------------

    private static ManipulatorParams priceParams(double deltaSell, double deltaBuy) {
        return new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.TRIGGER, true, 0.077, 0.36, 0.0, 0.001,
                null, TriggerDepth.parse("limit"), null, new PriceCondition(deltaSell, deltaBuy));
    }

    /** Decision of P11 (f 0.0794, w 0.345) in slot 1 with the clearing price p in slot 0 (NaN: no trade). */
    private static ManipulatorRule.Decision priceDecision(Role role, double p, double deltaSell, double deltaBuy) {
        return ManipulatorRule.decide(new lem.observation.AgentObservation(type(role, 0.0794, 0.345, 1),
                Double.isNaN(p) ? pubs(1) : pubs(1, 0, p), List.of()), priceParams(deltaSell, deltaBuy), 0.5);
    }

    private static void rejects(String what, Runnable action) {
        boolean rejected = false;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, what + " must be rejected.");
    }

    private static void checkPriceCondition() {
        var on = ManipulatorRule.Reason.TRIGGER_ON;
        var own = ManipulatorRule.Reason.OWN_LIMIT;
        Role sell = Role.SELL, buy = Role.BUY;
        // seller, Delta_sell = 0.03: p - f >= 0.03 (no upper cap, variant C)
        expect("seller p 0.1094", 0.077, on, priceDecision(sell, 0.1094, 0.03, 0.05));
        expect("seller p 0.1093", 0.0794, own, priceDecision(sell, 0.1093, 0.03, 0.05));
        expect("seller p 0.3449", 0.077, on, priceDecision(sell, 0.3449, 0.03, 0.05));
        expect("seller p 0.345", 0.077, on, priceDecision(sell, 0.345, 0.03, 0.05));
        expect("seller p 0.36", 0.077, on, priceDecision(sell, 0.36, 0.03, 0.05));
        // buyer, Delta_buy = 0.05: w - p >= 0.05 (no lower floor, variant C)
        expect("buyer p 0.295", 0.36, on, priceDecision(buy, 0.295, 0.03, 0.05));
        expect("buyer p 0.2951", 0.345, own, priceDecision(buy, 0.2951, 0.03, 0.05));
        expect("buyer p 0.0821", 0.36, on, priceDecision(buy, 0.0821, 0.03, 0.05));
        expect("buyer p 0.082", 0.36, on, priceDecision(buy, 0.082, 0.03, 0.05));
        expect("buyer p 0.077", 0.36, on, priceDecision(buy, 0.077, 0.03, 0.05));
        // no trade in t-1: own limit for both roles
        expect("seller without trade", 0.0794, own, priceDecision(sell, Double.NaN, 0.03, 0.05));
        expect("buyer without trade", 0.345, own, priceDecision(buy, Double.NaN, 0.03, 0.05));
        // directly at holds: f = 0.077, Delta_sell = 0.01 (through decide the bid would equal f)
        PriceCondition condition = new PriceCondition(0.01, 0.05);
        check(condition.holds(new lem.observation.AgentObservation(type(sell, 0.077, 0.345, 1), pubs(1, 0, 0.087),
                List.of())), "f 0.077, Delta_sell 0.01, p 0.087 must hold.");
        check(!condition.holds(new lem.observation.AgentObservation(type(sell, 0.077, 0.345, 1), pubs(1, 0, 0.0869),
                List.of())), "f 0.077, Delta_sell 0.01, p 0.0869 must not hold.");

        // constructor
        TriggerDepth limit = TriggerDepth.parse("limit");
        PriceCondition pc = new PriceCondition(0.03, 0.05);
        TriggerRule rule = TriggerRule.parse("hour:0-24");
        rejects("trigger together with priceCondition", () -> new ManipulatorParams(List.of(P11),
                ManipulatorParams.Behavior.TRIGGER, true, 0.077, 0.36, 0.0, 0.001, rule, limit, null, pc));
        rejects("buyTrigger together with priceCondition", () -> new ManipulatorParams(List.of(P11),
                ManipulatorParams.Behavior.TRIGGER, true, 0.077, 0.36, 0.0, 0.001, null, limit, rule, pc));
        rejects("TRIGGER with neither trigger nor priceCondition", () -> new ManipulatorParams(List.of(P11),
                ManipulatorParams.Behavior.TRIGGER, true, 0.077, 0.36, 0.0, 0.001, null, limit, null, null));
        rejects("priceCondition without TRIGGER", () -> new ManipulatorParams(List.of(P11),
                ManipulatorParams.Behavior.ALWAYS, true, 0.077, 0.36, 0.0, 0.001, null, null, null, pc));
        rejects("priceCondition without depth", () -> new ManipulatorParams(List.of(P11),
                ManipulatorParams.Behavior.TRIGGER, true, 0.077, 0.36, 0.0, 0.001, null, null, null, pc));
    }

    /** with L = 0 and U = 0.72 (the limits of --clearing-price unbounded) the depths reach them. */
    private static void checkWideLimits() {
        var on = ManipulatorRule.Reason.TRIGGER_ON;
        double f = 0.0794, w = 0.345;
        List<lem.observation.OwnSlotOutcome> noOwn = List.of();
        for (Object[] row : new Object[][] {
                {"limit", Role.SELL, 0.0, pubs(1)}, {"limit", Role.BUY, 0.72, pubs(1)},
                {"fixed:0.002", Role.SELL, 0.0774, pubs(1)}, {"fixed:0.002", Role.BUY, 0.347, pubs(1)},
                {"price_before", Role.SELL, 0.049, pubs(1, 0, 0.05)}}) {
            @SuppressWarnings("unchecked")
            List<lem.observation.PublicSlotOutcome> pubs = (List<lem.observation.PublicSlotOutcome>) row[3];
            ManipulatorParams wide = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.TRIGGER, true, 0.0,
                    0.72, 0.0, 0.001, TriggerRule.parse("hour:0-24"), TriggerDepth.parse((String) row[0]), null, null);
            expect(row[0] + " " + row[1], (Double) row[2], on, ManipulatorRule.decide(
                    new lem.observation.AgentObservation(type((Role) row[1], f, w, 1), pubs, noOwn), wide, 0.5));
        }
    }

    // ---- rule per role (--trigger-buy) ------------------------------------------------------------

    private static ManipulatorRule.Decision roleTrigger(Role role, int slot, double priceBefore, TriggerRule buyTrigger) {
        ManipulatorParams params = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.TRIGGER, true, 0.077,
                0.36, 0.0, 0.001, TriggerRule.parse("price_before:0.10-0.15"), TriggerDepth.parse("limit"), buyTrigger, null);
        return ManipulatorRule.decide(new lem.observation.AgentObservation(type(role, 0.0794, 0.345, slot),
                pubs(slot, slot - 1, priceBefore), List.of()), params, 0.5);
    }

    private static void checkBuyTrigger() {
        var on = ManipulatorRule.Reason.TRIGGER_ON;
        var own = ManipulatorRule.Reason.OWN_LIMIT;
        TriggerRule buyRule = TriggerRule.parse("hour:6-10");
        int seven = 28, eleven = 44; // slot = 4 * hour
        expect("seller 07:00, 0.12", 0.077, on, roleTrigger(Role.SELL, seven, 0.12, buyRule));
        expect("seller 11:00, 0.12 (buyTrigger must not decide)", 0.077, on,
                roleTrigger(Role.SELL, eleven, 0.12, buyRule));
        expect("seller 07:00, 0.30 (buyTrigger must not decide)", 0.0794, own,
                roleTrigger(Role.SELL, seven, 0.30, buyRule));
        expect("buyer 07:00, 0.30", 0.36, on, roleTrigger(Role.BUY, seven, 0.30, buyRule));
        expect("buyer 11:00, 0.12 (trigger must not decide)", 0.345, own,
                roleTrigger(Role.BUY, eleven, 0.12, buyRule));
        expect("buyer 11:00, 0.12 without buyTrigger", 0.36, on, roleTrigger(Role.BUY, eleven, 0.12, null));
    }

    // ---- TC8: same seed same files, another household ----------------------------------------------------------

    private static void checkSeedsAndOtherHousehold(Path data, DailySimulation simulation) throws Exception {
        ManipulatorParams p01 = new ManipulatorParams(List.of("P01"), ManipulatorParams.Behavior.ALWAYS, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.03,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null);
        DailyResult one = runManipulator(simulation, 1L, p01);
        DailyResult again = runManipulator(simulation, 1L, p01);
        DailyResult two = runManipulator(simulation, 2L, p01);
        check(one.intervals().equals(again.intervals()), "TC8: same seed, same run.");
        check(!sameMarketResults(one, two), "TC8: another seed must change the results.");
        int sells = 0;
        for (Bid bid : bidsOf(one, "P01")) {
            if (bid.role() != Role.SELL) continue;
            sells++;
            check(Math.abs(bid.reportedPriceEURPerKWh() - 0.0820 * 0.97) <= EPS && bid.strategicPriceDeviation(),
                    "TC8: P01 (group 0) must sell at 0.0820 * 0.97 = 0.07954, found " + bid.reportedPriceEURPerKWh());
        }
        check(sells > 0, "TC8: P01 must sell in the week.");
        check(one.manipulators().equals(Set.of("P01")), "TC8: the manipulator of the run is P01.");

        Path root = Files.createTempDirectory("lem-r8-checks");
        try {
            Path out = runMain(root.resolve("p01"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", "P01", "--behavior", "always", "--fixed-limit", "off");
            Path seed = out.resolve("seed_0001");
            List<String[]> utilities = readCsv(seed.resolve("individual_utilities.csv"));
            String[] header = utilities.get(0);
            int scenario = indexOf(header, "scenario"), agent = indexOf(header, "agent"),
                    flag = indexOf(header, "is_manipulator"), status = indexOf(header, "manipulation_status"),
                    utility = indexOf(header, "utility_eur");
            int marked = 0, rows = 0;
            double p01Utility = Double.NaN;
            for (String[] row : utilities.subList(1, utilities.size())) {
                if (row[scenario].equals("Own limit")) {
                    boolean isP01 = row[agent].equals("P01");
                    check(row[flag].equals(String.valueOf(isP01)) && row[status].equals(isP01 ? "R8 own limit" : "truthful"),
                            "in Own limit only P01 is marked, status 'R8 own limit'; found " + row[agent] + " = "
                                    + row[flag] + ", " + row[status]);
                    continue;
                }
                if (!row[scenario].equals("Manipulator")) {
                    check(row[flag].equals("false"), "TC8: no manipulator in the scenario " + row[scenario] + ".");
                    continue;
                }
                rows++;
                boolean isP01 = row[agent].equals("P01");
                check(row[flag].equals(String.valueOf(isP01)), "TC8: only P01 is marked as manipulator, found "
                        + row[agent] + " = " + row[flag] + ".");
                check(row[status].equals(isP01 ? "R8 manipulator" : "truthful"), "TC8: status of " + row[agent] + ": " + row[status]);
                if (isP01) {
                    marked++;
                    p01Utility = Double.parseDouble(row[utility]);
                }
            }
            check(rows == 33 && marked == 1, "TC8: 33 rows in the manipulator scenario, one marked; found " + rows + " / " + marked);
            List<String[]> weekly = readCsv(seed.resolve("weekly_metrics.csv"));
            int wScenario = indexOf(weekly.get(0), "scenario"), wManipulator = indexOf(weekly.get(0), "manipulator_fgp_eur");
            boolean seen = false;
            for (String[] row : weekly.subList(1, weekly.size())) {
                double value = Double.parseDouble(row[wManipulator]);
                if (row[wScenario].equals("Manipulator")) {
                    seen = true;
                    check(value != 0.0 && Math.abs(value - p01Utility) <= 5e-7,
                            "TC8: manipulator_fgp_eur must be the utility of P01 (" + p01Utility + "), found " + value);
                } else if (row[wScenario].equals("Own limit")) {
                    check(value != 0.0, "the reference bid of P01 has a utility in Own limit.");
                } else {
                    check(value == 0.0, "TC8: no manipulator utility in " + row[wScenario] + ".");
                }
            }
            check(seen, "TC8: weekly_metrics.csv must have a row of the scenario Manipulator.");
        } finally {
            deleteRecursively(root);
        }
    }

    // ---- TC10 and TC9 (files): manipulator_gain.csv and run.json ---------------------------------------------------

    private static void checkOutputs(Path data) throws Exception {
        Path root = Files.createTempDirectory("lem-r8-output");
        try {
            Path out = runMain(root.resolve("p11"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", "P11", "--behavior", "adaptive");
            Path seed = out.resolve("seed_0001");
            String json = Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8);
            int from = json.indexOf("\"manipulator\": {");
            check(from >= 0, "TC10: run.json must have the field manipulator as an object. Found:\n" + json);
            String block = json.substring(from, json.indexOf("\"scenario\"", from));
            for (String expected : List.of("\"household\": \"P11\"", "\"eeg_group\": 3", "\"f_eur_kwh\": 0.0794",
                    "\"w_eur_kwh\": 0.345", "\"behavior\": \"adaptive\"", "\"on\": true", "\"limit_sell\": 0.077",
                    "\"limit_buy\": 0.36", "\"x\": 0.0", "\"step\": 0.001", "\"L\": 0.077", "\"U\": 0.36")) {
                check(block.contains(expected), "TC10: manipulator must contain " + expected + ". Found:\n" + block);
            }
            check(json.contains("R8_MANIPULATOR") && json.contains("\"scenarios\": [\"MA_REFERENCE\", \"R8_MANIPULATOR\", "
                            + "\"R8_OWN_LIMIT\"]") && json.contains("\"reference_bid\": \"own_limit\""),
                    "TC10: run.json names the three runs and the reference bid.");

            List<String[]> gain = readCsv(seed.resolve("manipulator_gain.csv"));
            check(gain.size() == 2, "manipulator_gain.csv: header and one row for one season; found " + gain.size() + " lines.");
            String[] h = gain.get(0);
            check(h.length == 31 && h[0].equals("season") && h[9].equals("L") && h[20].equals("price_effect_ct")
                            && h[21].equals("utility_own_limit_eur") && h[30].equals("mean_clearing_price_own_limit"),
                    "manipulator_gain.csv: 21 old columns unchanged, 10 new ones at the end.");
            String[] row = gain.get(1);
            double strategic = Double.parseDouble(row[indexOf(h, "gain_strategic_eur")]);
            double manipulation = Double.parseDouble(row[indexOf(h, "gain_manipulation_eur")]);
            check(Math.abs(strategic + manipulation - Double.parseDouble(row[indexOf(h, "gain_eur")])) <= 5e-6,
                    "C2 (csv, rounded to 6 digits): strategic + manipulation = gain_eur.");
            check(Math.abs(Double.parseDouble(row[indexOf(h, "gain_price_effect_eur")])
                            + Double.parseDouble(row[indexOf(h, "gain_allocation_effect_eur")]) - manipulation) <= 5e-6,
                    "C3 (csv, rounded to 6 digits): price + allocation effect = gain_manipulation_eur.");
            check(Integer.parseInt(row[indexOf(h, "slots_served_manipulator")]) > 0
                            && Double.parseDouble(row[indexOf(h, "share_served")]) > 0.0
                            && Double.parseDouble(row[indexOf(h, "mean_clearing_price_own_limit")]) > 0.0,
                    "the new columns are filled.");
            check(row[indexOf(h, "household")].equals("P11") && row[indexOf(h, "eeg_group")].equals("3")
                            && row[indexOf(h, "behavior")].equals("adaptive") && row[indexOf(h, "fixed_limit")].equals("on")
                            && row[indexOf(h, "L")].equals("0.077000") && row[indexOf(h, "U")].equals("0.360000"),
                    "manipulator_gain.csv: parameters of the row.");
            double manip = Double.parseDouble(row[indexOf(h, "utility_manipulator_eur")]);
            double ma = Double.parseDouble(row[indexOf(h, "utility_ma_eur")]);
            check(Math.abs(Double.parseDouble(row[indexOf(h, "gain_eur")]) - (manip - ma)) <= 2e-6,
                    "manipulator_gain.csv: gain = utility manipulator - utility MA.");
            // Cross-check against individual_utilities.csv (both scenarios of P11).
            List<String[]> util = readCsv(seed.resolve("individual_utilities.csv"));
            String[] uh = util.get(0);
            for (String[] u : util.subList(1, util.size())) {
                if (!u[indexOf(uh, "agent")].equals("P11")) continue;
                double value = Double.parseDouble(u[indexOf(uh, "utility_eur")]);
                String uScenario = u[indexOf(uh, "scenario")];
                double expectedUtility = uScenario.equals("Manipulator") ? manip
                        : uScenario.equals("Own limit") ? Double.parseDouble(row[indexOf(h, "utility_own_limit_eur")]) : ma;
                check(Math.abs(value - expectedUtility) <= 5e-7,
                        "manipulator_gain.csv must match individual_utilities.csv for " + u[indexOf(uh, "scenario")]);
            }
            DailyResult adaptive = runManipulator(simulation(data), 1L,
                    ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ADAPTIVE));
            Stats stats = checkLimits(adaptive, P11, 0.077, 0.36);
            int active = stats.sellBids() + stats.buyBids();
            check(Integer.parseInt(row[indexOf(h, "own_active_slots")]) == active
                            && Integer.parseInt(row[indexOf(h, "manipulated_slots_sell")]) == stats.flaggedSell()
                            && Integer.parseInt(row[indexOf(h, "manipulated_slots_buy")]) == stats.flaggedBuy(),
                    "manipulator_gain.csv: slot counts must match the run.");

            // Without --manipulator: no file, only MA_Reference; a stale file from an earlier run is removed.
            Path plain = root.resolve("plain");
            Files.createDirectories(plain.resolve("seed_0001"));
            Files.writeString(plain.resolve("seed_0001").resolve("manipulator_gain.csv"), "old\n", StandardCharsets.UTF_8);
            runMain(plain, "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1");
            check(!Files.exists(plain.resolve("seed_0001").resolve("manipulator_gain.csv")),
                    "TC9: without --manipulator there is no manipulator_gain.csv (a stale one is removed).");
            String plainJson = Files.readString(plain.resolve("seed_0001").resolve("run.json"), StandardCharsets.UTF_8);
            check(plainJson.contains("\"manipulator\": null") && plainJson.contains("\"scenarios\": [\"MA_REFERENCE\"]"),
                    "TC9: without --manipulator only MA_REFERENCE runs.");
        } finally {
            deleteRecursively(root);
        }
    }

    // ---- quantity withholding -----------------------------------------------------------------------

    private static ManipulatorParams ownLimitParams(String id) {
        return new ManipulatorParams(List.of(id), ManipulatorParams.Behavior.ALWAYS, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.0,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null);
    }

    /** The only bid the strategy makes for an invented single-household slot (slot 0, empty history). */
    private static Bid withheldBid(Withholding withholding, Role role, double quantity) {
        TrueType type = new TrueType(participant(P11), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, role, quantity, 0.0794,
                0.345);
        List<Bid> bids = new R8ManipulatorStrategy(ownLimitParams(P11), withholding).createBids(List.of(type),
                ManipulationScenario.R8_MANIPULATOR, Set.of(P11), MarketHistory.of(List.of()));
        check(bids.size() == 1, "one bid for one household, found " + bids.size());
        return bids.get(0);
    }

    /**
     * P11 seller, q = 0.40, share 0.25 gives 0.30, flag set, price f = 0.0794; the same slot as
     * buyer with the role sell is unchanged; share 1 keeps the bid with quantity 0 (inactive); share 0 sets the flag
     * and keeps q exactly; without withholding (also the own-limit constructor) the flag is never set.
     */
    private static void checkWithholdingBid() {
        Bid sell = withheldBid(new Withholding(0.25, Role.SELL), Role.SELL, 0.40);
        check(Math.abs(sell.reportedQuantityKWh() - 0.30) <= 1e-12 && sell.trueQuantityKWh() == 0.40
                        && sell.capacityWithholding() && Math.abs(sell.reportedPriceEURPerKWh() - 0.0794) <= 1e-12
                        && sell.active(),
                "seller 0.40 kWh, share 0.25 must report 0.30 kWh at 0.0794 with the flag; found " + sell);
        Bid buyer = withheldBid(new Withholding(0.25, Role.SELL), Role.BUY, 0.40);
        check(buyer.reportedQuantityKWh() == 0.40 && !buyer.capacityWithholding()
                        && Math.abs(buyer.reportedPriceEURPerKWh() - 0.345) <= 1e-12,
                "a buyer with the role sell must bid unchanged (0.40, no flag); found " + buyer);
        Bid whole = withheldBid(new Withholding(1.0, Role.SELL), Role.SELL, 0.40);
        check(whole.reportedQuantityKWh() == 0.0 && !whole.active() && whole.capacityWithholding()
                        && whole.trueQuantityKWh() == 0.40,
                "share 1 must give quantity 0, inactive, flag set, true quantity 0.40; found " + whole);
        Bid zero = withheldBid(new Withholding(0.0, Role.SELL), Role.SELL, 0.40);
        check(zero.reportedQuantityKWh() == 0.40 && zero.capacityWithholding(),
                "share 0 must keep q exactly and set the flag; found " + zero);
        Bid none = withheldBid(Withholding.NONE, Role.SELL, 0.40);
        check(none.reportedQuantityKWh() == 0.40 && !none.capacityWithholding(),
                "NONE must not withhold and not set the flag; found " + none);
        TrueType type = new TrueType(participant(P11), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, Role.SELL, 0.40, 0.0794,
                0.345);
        Bid plain = new R8ManipulatorStrategy(ownLimitParams(P11)).createBids(List.of(type),
                ManipulationScenario.R8_OWN_LIMIT, Set.of(P11), MarketHistory.of(List.of())).get(0);
        check(plain.reportedQuantityKWh() == 0.40 && !plain.capacityWithholding(),
                "the constructor without Withholding never withholds; found " + plain);

        // The record guards its data form.
        for (Object[] row : new Object[][] {{1.01, Role.SELL}, {-0.1, Role.BUY}, {0.5, null}, {0.5, Role.INACTIVE},
                {Double.NaN, Role.SELL}}) {
            boolean rejected = false;
            try {
                new Withholding((Double) row[0], (Role) row[1]);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "Withholding(" + row[0] + ", " + row[1] + ") must be rejected.");
        }
        check(!Withholding.NONE.active() && new Withholding(0.0, Role.BUY).active(),
                "NONE is not active, share 0 with a role is.");
    }

    private static TrueType handType(String id, Role role, double quantity, double price) {
        double net = role == Role.SELL ? quantity : -quantity;
        return new TrueType(participant(id), 0, 0, 0, 0, 0, net, 0, 0, 0, 0, 0, 0, net, role, quantity, price, price);
    }

    private static Bid handBid(String id, Role role, double quantity, double price) {
        return new Bid(id, role, 0, quantity, quantity, price, price, false, false);
    }

    /**
     * hand market. Sellers M 4 kWh at 0.08, A 2 at 0.14, B 2 at 0.20; buyers 3 at 0.30, 3 at 0.24, 3 at 0.16.
     * Honest: price (0.14 + 0.24) / 2 = 0.19, M sells 4. Share 0.25 (M bids 3): price (0.20 + 0.24) / 2 = 0.22, M sells 3.
     */
    private static void checkWithholdingMarket() {
        double[] expectedPrice = {0.19, 0.22}, expectedSold = {4.0, 3.0};
        double[] shares = {0.0, 0.25};
        for (int i = 0; i < shares.length; i++) {
            // M: seller cost 0.08; the buy value 0.345 only keeps the MA strategy under the strategy happy
            TrueType m = new TrueType(participant(P11), 0, 0, 0, 0, 0, 4.0, 0, 0, 0, 0, 0, 0, 4.0, Role.SELL, 4.0, 0.08,
                    0.345);
            Withholding withholding = i == 0 ? Withholding.NONE : new Withholding(shares[i], Role.SELL);
            Bid mBid = new R8ManipulatorStrategy(ownLimitParams(P11), withholding).createBids(List.of(m),
                    ManipulationScenario.R8_MANIPULATOR, Set.of(P11), MarketHistory.of(List.of())).get(0);
            List<TrueType> types = List.of(m, handType("P02", Role.SELL, 2.0, 0.14), handType("P03", Role.SELL, 2.0, 0.20),
                    handType("C01", Role.BUY, 3.0, 0.30), handType("C02", Role.BUY, 3.0, 0.24),
                    handType("C03", Role.BUY, 3.0, 0.16));
            List<Bid> bids = List.of(mBid, handBid("P02", Role.SELL, 2.0, 0.14), handBid("P03", Role.SELL, 2.0, 0.20),
                    handBid("C01", Role.BUY, 3.0, 0.30), handBid("C02", Role.BUY, 3.0, 0.24),
                    handBid("C03", Role.BUY, 3.0, 0.16));
            IntervalResult result = new ReferenceMarket(0L, null, null)
                    .clearInterval(Season.SUMMER, ManipulationScenario.R8_MANIPULATOR, 0, types, bids);
            double sold = result.settlements().stream().filter(s -> s.participantId().equals(P11)).findFirst()
                    .orElseThrow().matchedSellKWh();
            check(result.localTradeOccurred() && !result.clearingPriceBounded()
                            && Math.abs(result.clearingPriceEURPerKWh() - expectedPrice[i]) <= 1e-9
                            && Math.abs(sold - expectedSold[i]) <= 1e-9,
                    "share " + shares[i] + " must clear at " + expectedPrice[i] + " with M selling "
                            + expectedSold[i] + "; found price " + result.clearingPriceEURPerKWh() + ", M sold " + sold);
        }
    }

    /**
     * in the process (P01, summer, seed 1, no forecast errors): share 0 gives exactly the allocation and
     * utility of Own limit (bids differ only in the flag); counter-check share 0.5 changes the utility and holds
     * back a positive quantity.
     */
    private static void checkWithholdingWeek(DailySimulation simulation) {
        ManipulatorParams params = ownLimitParams("P01");
        DailyResult own = runOwnLimit(simulation, 1L, params);
        DailyResult zero = runWithheld(simulation, params, new Withholding(0.0, Role.SELL));
        for (int i = 0; i < own.intervals().size(); i++) {
            check(own.intervals().get(i).settlements().equals(zero.intervals().get(i).settlements()),
                    "share 0 must leave the allocation of slot " + i + " equal to Own limit.");
        }
        double uOwn = DailyAggregator.participantUtilities(own).get("P01");
        double uZero = DailyAggregator.participantUtilities(zero).get("P01");
        check(uOwn != 0.0 && uZero - uOwn == 0.0, "utility deviation of share 0 must be exactly 0.0, found "
                + (uZero - uOwn));
        long flagged = bidsOf(zero, "P01").stream().filter(Bid::capacityWithholding).count();
        long sells = bidsOf(zero, "P01").stream().filter(b -> b.role() == Role.SELL).count();
        check(flagged == sells && sells > 0, "with share 0 exactly the seller bids carry the flag, found "
                + flagged + " of " + sells);

        DailyResult half = runWithheld(simulation, params, new Withholding(0.5, Role.SELL));
        double withheld = 0.0;
        for (Bid bid : bidsOf(half, "P01")) {
            if (bid.capacityWithholding()) withheld += bid.trueQuantityKWh() - bid.reportedQuantityKWh();
        }
        double uHalf = DailyAggregator.participantUtilities(half).get("P01");
        check(withheld > 0.0 && Math.abs(uHalf - uOwn) > 1e-9,
                "counter-check: share 0.5 must hold back kWh (" + withheld + ") and change the utility (" + uOwn
                        + " vs " + uHalf + ").");
        System.out.println("P01 summer seed 1: share 0 deviation " + (uZero - uOwn) + "; share 0.5 withheld "
                + withheld + " kWh, utility " + uOwn + " -> " + uHalf);
    }

    private static DailyResult runWithheld(DailySimulation simulation, ManipulatorParams params, Withholding withholding) {
        return simulation.runWithStrategy(SEASON, market(1L), ManipulationScenario.R8_MANIPULATOR,
                Set.copyOf(params.households()), () -> new R8ManipulatorStrategy(params, withholding));
    }

    /**
     * and TC5 in the process: P11, summer, seed 1, share 1, sell, with --raw-data manipulator. run.json
     * names the withholding; manipulator_gain.csv ends with the four new columns; single_bids.csv has as many rows
     * with reported quantity 0 and manipulated yes in the scenario Manipulator as there are sell rows of Own limit.
     */
    private static void checkWithholdingOutputs(Path data) throws Exception {
        Path root = Files.createTempDirectory("lem-r8-withholding");
        try {
            Path out = runMain(root.resolve("p11"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", P11, "--behavior", "always", "--fixed-limit", "off",
                    "--withhold", "1", "--withhold-role", "sell", "--raw-data", "manipulator");
            Path seed = out.resolve("seed_0001");
            String json = Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8);
            int from = json.indexOf("\"withhold\": {");
            check(from >= 0 && json.indexOf("\"manipulator\": {") >= 0 && json.indexOf("\"manipulator\": {") < from,
                    "run.json must have manipulator.withhold. Found:\n" + json);
            String block = json.substring(from, json.indexOf('}', from));
            check(block.contains("\"share\": 1.0") && block.contains("\"role\": \"sell\""),
                    "withhold must be {share 1.0, role sell}. Found:\n" + block);

            List<String[]> gain = readCsv(seed.resolve("manipulator_gain.csv"));
            String[] h = gain.get(0);
            check(h.length == 35 && h[30].equals("mean_clearing_price_own_limit")
                            && h[31].equals("withhold_share") && h[32].equals("withhold_role")
                            && h[33].equals("withheld_slots") && h[34].equals("withheld_quantity_kwh"),
                    "manipulator_gain.csv ends with the four withholding columns, found " + h.length
                            + " columns.");
            String[] row = gain.get(1);
            int slots = Integer.parseInt(row[indexOf(h, "withheld_slots")]);
            double kwh = Double.parseDouble(row[indexOf(h, "withheld_quantity_kwh")]);
            check(row[indexOf(h, "withhold_share")].equals("1.000000")
                            && row[indexOf(h, "withhold_role")].equals("sell") && slots > 0 && kwh > 0.0,
                    "row of manipulator_gain.csv: share 1, sell, slots and kWh above 0; found "
                            + String.join(";", row));

            List<String[]> single = readCsv(seed.resolve("single_bids.csv"));
            String[] sh = single.get(0);
            int scenario = indexOf(sh, "scenario"), role = indexOf(sh, "role"), reported = indexOf(sh, "reported_quantity_kwh"),
                    manipulated = indexOf(sh, "manipulated"), forecast = indexOf(sh, "forecast_quantity_kwh"),
                    allocated = indexOf(sh, "allocated_quantity_kwh");
            int withheldRows = 0, ownSellRows = 0, ownManipulated = 0;
            double ownForecast = 0.0;
            for (String[] r : single.subList(1, single.size())) {
                if (!r[role].equals("Sell")) continue;
                if (r[scenario].equals("Manipulator")) {
                    check(Double.parseDouble(r[reported]) == 0.0 && r[manipulated].equals("yes")
                                    && Double.parseDouble(r[allocated]) == 0.0,
                            "every sell row of the manipulator has quantity 0, manipulated yes, allocation 0: "
                                    + String.join(";", r));
                    withheldRows++;
                } else if (r[scenario].equals("Own limit")) {
                    ownSellRows++;
                    if (r[manipulated].equals("yes")) ownManipulated++;
                    ownForecast += Double.parseDouble(r[forecast]);
                }
            }
            check(withheldRows > 0 && withheldRows == ownSellRows && ownManipulated == 0,
                    "withheld sell rows (" + withheldRows + ") must equal the sell rows of Own limit ("
                            + ownSellRows + "), none of them manipulated (" + ownManipulated + ").");
            // tolerance 1e-4: the rows of single_bids.csv are rounded to 6 digits, the sum of many rows drifts
            check(slots == withheldRows && Math.abs(kwh - ownForecast) <= 1e-4,
                    "withheld_slots " + slots + " / kWh " + kwh + " must equal " + withheldRows
                            + " rows / " + ownForecast + " kWh of the own-limit sell rows.");
            System.out.println("in the process: P11 summer seed 1 share 1: " + withheldRows
                    + " withheld sell rows = " + ownSellRows + " own-limit sell rows, " + kwh + " kWh");

            // share 0: the rule fires (flag, slots > 0) but nothing is withheld and nothing counts as manipulated
            Path zeroOut = runMain(root.resolve("p11-null"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", P11, "--behavior", "always", "--fixed-limit", "off",
                    "--withhold", "0", "--withhold-role", "sell", "--raw-data", "manipulator");
            Path zeroSeed = zeroOut.resolve("seed_0001");
            List<String[]> zeroGain = readCsv(zeroSeed.resolve("manipulator_gain.csv"));
            String[] zh = zeroGain.get(0);
            String[] zrow = zeroGain.get(1);
            int zeroSlots = Integer.parseInt(zrow[indexOf(zh, "withheld_slots")]);
            double zeroKwh = Double.parseDouble(zrow[indexOf(zh, "withheld_quantity_kwh")]);
            check(zeroSlots > 0 && zeroKwh == 0.0,
                    "share 0: withheld_slots > 0 and kWh = 0; found " + String.join(";", zrow));
            List<String[]> zeroSingle = readCsv(zeroSeed.resolve("single_bids.csv"));
            String[] zsh = zeroSingle.get(0);
            int zManipulated = indexOf(zsh, "manipulated"), zRows = 0;
            for (String[] r : zeroSingle.subList(1, zeroSingle.size())) {
                zRows++;
                check(r[zManipulated].equals("no"),
                        "share 0: every manipulator row must have manipulated no: " + String.join(";", r));
            }
            check(zRows > 0, "share 0: single_bids.csv must have manipulator rows.");
            System.out.println("share 0: P11 summer seed 1: " + zeroSlots + " flagged slots, " + zeroKwh
                    + " kWh withheld, " + zRows + " rows all manipulated no");
        } finally {
            deleteRecursively(root);
        }
    }

    /**
     * the group P01,P03, seed 1, summer, share 0.5, sell, no forecast errors: manipulator_gain.csv has
     * two rows with group P01+P03 and withheld_quantity_kwh above 0; with share 0 both gain_manipulation_eur are 0.
     */
    private static void checkGroupWithholding(Path data) throws Exception {
        Path root = Files.createTempDirectory("lem-r8-group-withholding");
        try {
            double[] withheld = new double[2];
            for (String share : new String[] {"0.5", "0"}) {
                Path out = runMain(root.resolve("g" + share), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", "P01,P03", "--behavior", "always", "--fixed-limit",
                        "off", "--withhold", share, "--withhold-role", "sell");
                List<String[]> gain = readCsv(out.resolve("seed_0001").resolve("manipulator_gain.csv"));
                String[] h = gain.get(0);
                check(gain.size() == 3, "manipulator_gain.csv must have 2 rows with share " + share
                        + ", found " + (gain.size() - 1) + ".");
                for (int i = 1; i <= 2; i++) {
                    String[] row = gain.get(i);
                    check(row[indexOf(h, "group")].equals("P01+P03"),
                            "group must be P01+P03, found " + row[indexOf(h, "group")]);
                    check(indexOf(h, "withhold_share") == indexOf(h, "group") + 1,
                            "the withholding columns follow the column group.");
                    double kwh = Double.parseDouble(row[indexOf(h, "withheld_quantity_kwh")]);
                    double delta = Double.parseDouble(row[indexOf(h, "gain_manipulation_eur")]);
                    if (share.equals("0.5")) {
                        check(kwh > 0.0, "share 0.5: withheld_quantity_kwh must be above 0 for "
                                + row[indexOf(h, "household")] + ", found " + kwh);
                        withheld[i - 1] = kwh;
                    } else {
                        check(delta == 0.0, "share 0: gain_manipulation_eur must be exactly 0 for "
                                + row[indexOf(h, "household")] + ", found " + row[indexOf(h, "gain_manipulation_eur")]);
                    }
                }
            }
            System.out.println("group P01+P03 summer seed 1: withheld kWh at share 0.5 " + withheld[0] + " / "
                    + withheld[1] + "; share 0: both gain_manipulation_eur 0");
        } finally {
            deleteRecursively(root);
        }
    }

    private static Path runMain(Path output, String... args) throws Exception {
        List<String> all = new ArrayList<>(List.of("--output", output.toString()));
        all.addAll(java.util.Arrays.asList(args));
        PrintStream out = System.out;
        try {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            Main.main(all.toArray(String[]::new));
        } finally {
            System.setOut(out);
        }
        return output;
    }

    private static List<String[]> readCsv(Path file) throws IOException {
        List<String[]> rows = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) rows.add(line.split(";", -1));
        return rows;
    }

    private static int indexOf(String[] header, String name) {
        int index = java.util.Arrays.asList(header).indexOf(name);
        check(index >= 0, "Column " + name + " missing.");
        return index;
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    // ---- TC1: NEVER = MA_REFERENCE -------------------------------------------------------------------------------

    private static void checkNeverEqualsMaReference(DailySimulation simulation) {
        DailyResult reference = runReference(simulation, 1L);
        DailyResult never = runManipulator(simulation, 1L, ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.NEVER));
        check(reference.intervals().size() == SimulationConfig.SLOTS_PER_WEEK, "One result per slot.");
        check(sameMarketResults(reference, never), "TC1: NEVER must give the same market results as MA_REFERENCE.");
        double maUtility = DailyAggregator.participantUtilities(reference).get(P11);
        double neverUtility = DailyAggregator.participantUtilities(never).get(P11);
        check(neverUtility - maUtility == 0.0, "TC1: gain of NEVER must be exactly 0.0, found " + (neverUtility - maUtility));
        check(maUtility != 0.0, "TC1: P11 must have a non-zero utility, otherwise the gain check says nothing.");
        // Who is the manipulator comes from the call, not from a fixed switch.
        check(never.manipulators().equals(Set.of(P11)) && reference.manipulators().isEmpty(),
                "R8_MANIPULATOR carries the forced manipulator, MA_REFERENCE none.");
        check(never.manipulatorUtilityEUR() == neverUtility && reference.manipulatorUtilityEUR() == 0.0,
                "The manipulator utility of the daily result is the utility of P11 (MA_REFERENCE: 0).");
    }

    // ---- NEVER = MA_REFERENCE with forecast errors ---------------------------------------------------

    /** Main case (sigma_load 0.5, rho_load 0, sigma_PV 0.1*sqrt(0.9)/0.1*sqrt(0.1), rho_PV 0.8), as in Main. */
    static final lem.forecast.ForecastErrorParams MAIN_CASE = new lem.forecast.ForecastErrorParams(
            0.0948683298050514, 0.0316227766016838, 0.5, 0.8, 0.0);

    /**
     * Seeds 1-3, three weeks: P11 with NEVER gives exactly the results of MA_REFERENCE under forecast errors (9
     * comparisons: all bids, true types, settlements, prices, utilities; P11 bids and utility separately). Not vacuous
     * only if the critical slots occur: per seed the slots of P11 with forecast role != actual role, with forecast
     * quantity below 0.001 kWh (bid dropped) and with quantity deviation are counted; role change plus quantity
     * below 0.001 equal to 0 over all seeds = INCONCLUSIVE (the deviation is only reported).
     */
    static void checkNeverEqualsMaReferenceWithForecast(Path data, PrintStream report) throws Exception {
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        List<Season> weeks = List.of(Season.WINTER, Season.SPRING, Season.SUMMER);
        Map<Season, PvProfile> pvBySeason = new java.util.EnumMap<>(Season.class);
        for (Season season : weeks) pvBySeason.put(season, PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), season.weekStart()));
        long[] total = new long[3];
        int comparisons = 0;
        for (long seed = 1; seed <= 3; seed++) {
            lem.forecast.ForecastSetup setup = lem.forecast.ForecastSetup.on(MAIN_CASE, seed, QuantitySettlement.GRID);
            DailySimulation simulation = new DailySimulation(CommunityFactory.community(Composition.Z0), baseLoad, pvBySeason,
                    heatPump, TruePriceModel.EEG_GROUPS, setup);
            long[] counts = new long[3];
            for (Season season : weeks) {
                ManipulatorParams never = ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.NEVER);
                DailyResult reference = simulation.runWithStrategy(season, market(seed), ManipulationScenario.MA_REFERENCE,
                        Set.of(), MaBackgroundStrategy::new);
                DailyResult manipulated = simulation.runWithStrategy(season, market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11), () -> new R8ManipulatorStrategy(never));
                String where = " (seed " + seed + ", " + season + ")";
                check(sameMarketResults(reference, manipulated),
                        "NEVER must give the same market results as MA_REFERENCE under forecast errors" + where);
                check(bidsOf(reference, P11).equals(bidsOf(manipulated, P11)),
                        "bids of P11 (price, quantity, role) must equal MA_REFERENCE" + where);
                double deviation = DailyAggregator.participantUtilities(manipulated).get(P11)
                        - DailyAggregator.participantUtilities(reference).get(P11);
                check(deviation == 0.0, "utility deviation must be exactly 0.0, found " + deviation + where);
                comparisons++;
                lem.forecast.ForecastErrors errors = new lem.forecast.ForecastErrors(seed, MAIN_CASE, season,
                        CommunityFactory.community(Composition.Z0));
                for (IntervalResult interval : reference.intervals()) {
                    TrueType actual = interval.trueTypes().stream().filter(t -> t.participant().id().equals(P11))
                            .findFirst().orElseThrow();
                    TrueType forecast = lem.forecast.ForecastTypes.of(List.of(actual), errors).get(0);
                    if (forecast.role() != actual.role()) counts[0]++;
                    if (forecast.role() != Role.INACTIVE && forecast.quantityKWh() < MaBackgroundStrategy.MIN_BID_KWH) counts[1]++;
                    if (forecast.quantityKWh() != actual.quantityKWh()) counts[2]++;
                }
            }
            report.println("seed " + seed + ": P11 slots with forecast role != actual role " + counts[0]
                    + ", forecast quantity < 0.001 kWh " + counts[1] + ", quantity deviation " + counts[2]
                    + " (3 weeks, 2016 slots)");
            for (int i = 0; i < 3; i++) total[i] += counts[i];
        }
        report.println(comparisons + " comparisons NEVER vs MA_REFERENCE, deviation 0");
        check(comparisons == 9, "9 comparisons expected, found " + comparisons);
        // The quantity deviation does not count: under errors it is nearly always > 0.
        check(total[0] + total[1] > 0,
                "INCONCLUSIVE: found no critical P11 slot (role change or forecast quantity < 0.001) in seeds 1-3.");
    }

    // ---- TC7: MaReplay = state of MaBackgroundStrategy -----------------------------------------------------------

    /** Wraps MaBackgroundStrategy and compares its P11 state with the replay in every slot. */
    private static final class Probe implements BidStrategy {
        final MaBackgroundStrategy inner = new MaBackgroundStrategy();
        int slots;
        final Set<Double> sellPrices = new HashSet<>();
        final Set<Double> buyPrices = new HashSet<>();

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            List<Bid> bids = inner.createBids(types, scenario, forced, history);
            TrueType own = types.stream().filter(t -> t.participant().id().equals(P11)).findFirst().orElseThrow();
            var replay = MaReplay.household(history.observationFor(own));
            double sellMa = inner.household(P11).price(Role.SELL);
            double buyMa = inner.household(P11).price(Role.BUY);
            check(replay.price(Role.SELL) == sellMa, "TC7: sell price of the replay differs from MA in slot " + own.slot()
                    + ": " + replay.price(Role.SELL) + " vs " + sellMa);
            check(replay.price(Role.BUY) == buyMa, "TC7: buy price of the replay differs from MA in slot " + own.slot()
                    + ": " + replay.price(Role.BUY) + " vs " + buyMa);
            sellPrices.add(sellMa);
            buyPrices.add(buyMa);
            slots++;
            return bids;
        }
    }

    private static void checkMaReplayEqualsMaState(DailySimulation simulation) {
        Probe probe = new Probe();
        simulation.runWithStrategy(SEASON, market(1L), ManipulationScenario.MA_REFERENCE, Set.of(), probe);
        check(probe.slots == SimulationConfig.SLOTS_PER_WEEK, "TC7: every slot of the week is compared, found " + probe.slots);
        check(probe.sellPrices.size() > 3 && probe.buyPrices.size() > 3,
                "TC7: MA prices of P11 must move, otherwise the comparison says nothing (" + probe.sellPrices.size()
                        + " sell, " + probe.buyPrices.size() + " buy prices).");
    }

    // ---- reference bid "own limit" ---------------------------------------------------------------------

    private static void checkReferenceBid(DailySimulation simulation) {
        ManipulatorParams alwaysOwn = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ALWAYS, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.0,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null);
        DailyResult own = runOwnLimit(simulation, 1L, ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.NEVER));
        DailyResult alwaysRun = runManipulator(simulation, 1L, alwaysOwn);
        check(sameMarketResults(own, alwaysRun),
                "R8_OWN_LIMIT must equal R8_MANIPULATOR with ALWAYS / fixed limit off / x = 0.");
        check(own.intervals().stream().allMatch(i -> i.scenario() == ManipulationScenario.R8_OWN_LIMIT)
                        && alwaysRun.intervals().stream().allMatch(i -> i.scenario() == ManipulationScenario.R8_MANIPULATOR),
                "the runs differ in the scenario field, nothing else.");
        check(own.manipulators().equals(Set.of(P11)), "the own-limit run carries P11 as forced manipulator.");
        int sells = 0, buys = 0;
        for (IntervalResult interval : own.intervals()) for (Bid bid : interval.bids()) {
            if (!bid.participantId().equals(P11) || !bid.active()) continue;
            check(!bid.strategicPriceDeviation(), "no manipulated slot in the own-limit run.");
            check(bid.reportedQuantityKWh() == bid.trueQuantityKWh(), "own quantity.");
            if (bid.role() == Role.SELL) {
                sells++;
                check(Math.abs(bid.reportedPriceEURPerKWh() - 0.0794) <= EPS, "P11 sells at 0.0794, found "
                        + bid.reportedPriceEURPerKWh());
            } else {
                buys++;
                check(Math.abs(bid.reportedPriceEURPerKWh() - 0.345) <= EPS, "P11 buys at 0.345, found "
                        + bid.reportedPriceEURPerKWh());
            }
        }
        check(sells > 0 && buys > 0, "P11 sells and buys in the week (else the check is empty).");

        // Counter-check: x = 0.03 in the own-limit run must be detected.
        ManipulatorParams shifted = new ManipulatorParams(List.of(P11), ManipulatorParams.Behavior.ALWAYS, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, 0.03,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null);
        DailyResult shiftedRun = simulation.runWithStrategy(SEASON, market(1L), ManipulationScenario.R8_OWN_LIMIT,
                Set.of(P11), () -> new R8ManipulatorStrategy(shifted));
        check(!sameMarketResults(shiftedRun, alwaysRun), "Counter-check x = 0.03 must differ from the reference bid.");
    }

    // ---- gain split ---------------------------------------------------------------------------------

    private static void checkGainSplit(DailySimulation simulation) {
        DailyResult ma = runReference(simulation, 1L);
        double uMa = DailyAggregator.participantUtilities(ma).get(P11);
        for (ManipulatorParams.Behavior behavior : ManipulatorParams.Behavior.values()) {
            ManipulatorParams params = defaultsOf(behavior);
            DailyResult run = runManipulator(simulation, 1L, params);
            DailyResult own = runOwnLimit(simulation, 1L, params);
            double uRun = DailyAggregator.participantUtilities(run).get(P11);
            double uOwn = DailyAggregator.participantUtilities(own).get(P11);
            double gain = uRun - uMa, strategic = uOwn - uMa, manipulation = uRun - uOwn;
            check(Math.abs(strategic + manipulation - gain) <= 1e-9, behavior + ": parts must add up.");
            PriceSetters.Split split = PriceSetters.split(run, own, P11);
            check(Math.abs(split.total() - manipulation) <= 1e-9, behavior + ": price + allocation effect "
                    + split.total() + " must equal gain_manipulation " + manipulation);
            Split independent = localSplit(run, own, P11, Double.NaN);
            check(Math.abs(independent.price() - split.priceEffect()) <= 1e-9
                            && Math.abs(independent.allocation() - split.allocationEffect()) <= 1e-9,
                    behavior + ": test-local formula and PriceSetters.split agree.");
            if (behavior == ManipulatorParams.Behavior.NEVER) {
                check(gain == 0.0, "NEVER: gain_eur is exactly 0.0, found " + gain);
                check(strategic != 0.0 && Math.abs(strategic) > 1e-6,
                        "NEVER: gain_strategic must be non-zero, else the test is empty; found " + strategic);
                check(manipulation == -strategic, "NEVER: gain_manipulation = -gain_strategic.");
                check(Math.abs(manipulation) > 1e-6, "NEVER: gain_manipulation is non-zero (test not empty).");
            } else {
                check(split.slotsQuantityDiffers() > 0, behavior + ": at least one slot with q_m != q_o.");
            }
            if (behavior == ManipulatorParams.Behavior.ALWAYS) {
                // Counter-check: true price a = 0.08 instead of the own limit must break the identity.
                Split wrong = localSplit(run, own, P11, 0.08);
                check(Math.abs(wrong.price() + wrong.allocation() - manipulation) > 1e-6,
                        "Counter-check a = 0.08 must not give gain_manipulation.");
            }
        }
    }

    /** Standard parameters of P11 for every behavior; TRIGGER with the rule {@code hour:0-24} and depth limit. */
    static ManipulatorParams defaultsOf(ManipulatorParams.Behavior behavior) {
        return behavior == ManipulatorParams.Behavior.TRIGGER
                ? ManipulatorParams.defaultsTrigger(List.of(P11), TriggerRule.parse("hour:0-24"), TriggerDepth.LIMIT)
                : ManipulatorParams.defaults(List.of(P11), behavior);
    }

    private record Split(double price, double allocation) { }

    /** Independent copy of the gain-split formulas; a seller's cost can be replaced by {@code sellerCost} (NaN: bid value). */
    private static Split localSplit(DailyResult run, DailyResult own, String id, double sellerCost) {
        double price = 0.0, allocation = 0.0;
        for (int t = 0; t < run.intervals().size(); t++) {
            IntervalResult m = run.intervals().get(t), o = own.intervals().get(t);
            Bid bm = bidsOf(m, id), bo = bidsOf(o, id);
            if (bm == null || bo == null) continue;
            double qm = quantity(m, bm), qo = quantity(o, bo), g = Math.min(qm, qo);
            double pm = m.clearingPriceEURPerKWh(), po = o.clearingPriceEURPerKWh();
            if (Double.isNaN(pm)) pm = 0.0;
            if (Double.isNaN(po)) po = 0.0;
            double a = bm.truePriceEURPerKWh();
            if (bm.role() == Role.SELL && !Double.isNaN(sellerCost)) a = sellerCost;
            if (bm.role() == Role.SELL) {
                price += g * (pm - po);
                allocation += (qm - g) * (pm - a) - (qo - g) * (po - a);
            } else {
                price += g * (po - pm);
                allocation += (qm - g) * (a - pm) - (qo - g) * (a - po);
            }
        }
        return new Split(price, allocation);
    }

    private static Bid bidsOf(IntervalResult interval, String id) {
        return interval.bids().stream().filter(b -> b.participantId().equals(id)).findFirst().orElse(null);
    }

    private static double quantity(IntervalResult interval, Bid bid) {
        var s = interval.settlements().stream().filter(x -> x.participantId().equals(bid.participantId())).findFirst()
                .orElseThrow();
        return bid.role() == Role.SELL ? s.matchedSellKWh() : s.matchedBuyKWh();
    }

    // ---- marginal prices and price setters ----------------------------------------------------------------

    private static void checkPriceSetters(DailySimulation simulation) {
        ManipulatorParams params = ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ALWAYS);
        int tradeSlots = 0, tiedSlots = 0, swappedFails = 0, otherSellerTested = 0, otherSellerFails = 0,
                otherSellerTiedTested = 0, otherSellerTiedPasses = 0, rankSellSlots = 0, rankBuySlots = 0,
                swappedTested = 0, equalPriceSlots = 0;
        for (DailyResult run : List.of(runManipulator(simulation, 1L, params), runOwnLimit(simulation, 1L, params))) {
            for (IntervalResult interval : run.intervals()) {
                if (!interval.localTradeOccurred()) {
                    PriceSetters.Slot none = PriceSetters.of(interval);
                    check(none.sellSetter() == null && none.buySetter() == null
                                    && interval.lastPairSellerId() == null && interval.lastPairBuyerId() == null,
                            "no price setter in a slot without trade (slot " + interval.slot() + ").");
                    for (Bid bid : interval.bids()) {
                        check(!PriceSetters.of(interval).isSetter(bid.participantId()),
                                "no household is a price setter in a slot without trade.");
                    }
                    continue;
                }
                tradeSlots++;
                PriceSetters.Slot slot = PriceSetters.of(interval);
                String pairError = pairError(interval, slot.sellSetter(), slot.buySetter());
                check(pairError == null, "slot " + interval.slot() + ": " + pairError);
                String error = tc4Error(interval, slot.sellSetter(), slot.buySetter());
                check(error == null, "slot " + interval.slot() + ": " + error);
                int setters = 0;
                var settlements = PriceSetters.settlementsById(interval);
                for (Bid bid : interval.bids()) {
                    if (slot.isSetter(bid.participantId())) {
                        setters++;
                        check(PriceSetters.allocated(bid, settlements) > 0.0,
                                "a price setter has allocation above 0.");
                    }
                }
                check(setters == 2, "exactly one sell and one buy bid are price setters, found " + setters
                        + " households in slot " + interval.slot());
                // ties at the marginal price: allocated bids of a side at the marginal price of that side
                double[] marginal = marginalPrices(interval);
                double marginalSell = marginal[0], marginalBuy = marginal[1];
                int tiedSell = 0, tiedBuy = 0, exactSell = 0, exactBuy = 0;
                Bid otherSeller = null;
                Bid lastTiedSell = null, lastTiedBuy = null; // allocated bids at the marginal price with the highest rank
                Map<String, Long> ranks = rankSolver.tieRanks(SEASON, interval.bids(), Z0_NUMBERS);
                for (Bid bid : interval.bids()) {
                    if (!(PriceSetters.allocated(bid, settlements) > 0.0)) continue;
                    if (bid.role() == Role.SELL) {
                        boolean atMarginal = Math.abs(bid.reportedPriceEURPerKWh() - marginalSell) <= PRICE_TOLERANCE;
                        if (atMarginal) tiedSell++;
                        if (bid.reportedPriceEURPerKWh() == marginalSell) { // the market sorts by the exact price
                            exactSell++;
                            if (lastTiedSell == null || Long.compare(ranks.get(bid.participantId()),
                                    ranks.get(lastTiedSell.participantId())) > 0) lastTiedSell = bid;
                        }
                        if (!bid.participantId().equals(interval.lastPairSellerId())
                                && (otherSeller == null || atMarginal)) otherSeller = bid;
                    } else if (bid.role() == Role.BUY) {
                        if (Math.abs(bid.reportedPriceEURPerKWh() - marginalBuy) <= PRICE_TOLERANCE) tiedBuy++;
                        if (bid.reportedPriceEURPerKWh() == marginalBuy) {
                            exactBuy++;
                            if (lastTiedBuy == null || Long.compare(ranks.get(bid.participantId()),
                                    ranks.get(lastTiedBuy.participantId())) > 0) lastTiedBuy = bid;
                        }
                    }
                }
                boolean tied = tiedSell > 1 || tiedBuy > 1;
                if (tied) tiedSlots++;
                // Tie rule: among the allocated bids at exactly the marginal price (the market orders by the exact
                // price, then by rank) the last booked one has the highest rank.
                if (exactSell > 1) {
                    rankSellSlots++;
                    check(lastTiedSell.participantId().equals(interval.lastPairSellerId()),
                            "tie rule: price setter (sell) is not the allocated seller with the highest rank at the marginal price, slot "
                                    + interval.slot());
                }
                if (exactBuy > 1) {
                    rankBuySlots++;
                    check(lastTiedBuy.participantId().equals(interval.lastPairBuyerId()),
                            "tie rule: price setter (buy) is not the allocated buyer with the highest rank at the marginal price, slot "
                                    + interval.slot());
                }
                // Counter-check 1: the last pair with swapped sides (sell bid := buy bid and vice versa), without the
                // pair clause, must fail on the prices.
                // With equal prices of the pair (sell = buy) swapping changes nothing; those slots are counted apart.
                if (Math.abs(slot.sellSetter().reportedPriceEURPerKWh() - slot.buySetter().reportedPriceEURPerKWh())
                        <= PRICE_TOLERANCE) {
                    equalPriceSlots++;
                } else {
                    swappedTested++;
                    if (tc4Error(interval, slot.buySetter(), slot.sellSetter()) != null) swappedFails++;
                }
                // Counter-check 2: another allocated seller instead of the last pair's seller (without the pair
                // clause) must fail on the price; in a tie slot at the marginal price it may pass.
                if (otherSeller != null) {
                    boolean fails = tc4Error(interval, otherSeller, slot.buySetter()) != null;
                    if (tiedSell > 1) {
                        otherSellerTiedTested++;
                        if (!fails) otherSellerTiedPasses++;
                    } else {
                        otherSellerTested++;
                        if (fails) otherSellerFails++;
                    }
                }
            }
        }
        check(tradeSlots > 0, "the weeks have trade slots.");
        check(swappedTested > 0 && swappedFails == swappedTested,
                "Counter-check swapped sides must fail in every trade slot with different prices of the pair, failed in "
                        + swappedFails + " of " + swappedTested);
        check(otherSellerTested > 0 && otherSellerFails == otherSellerTested,
                "Counter-check another seller in slots without a tie must fail, failed in "
                        + otherSellerFails + " of " + otherSellerTested);
        check(rankSellSlots > 0 && rankBuySlots > 0,
                "tie rule: the weeks must have tie slots on both sides, sell " + rankSellSlots + ", buy " + rankBuySlots);
        System.out.println(tradeSlots + " trade slots, " + tiedSlots
                + " with a tie at the marginal price; one sell and one buy price setter per trade slot (the last pair); "
                + "counter-checks without pair clause: swapped failed " + swappedFails + "/" + swappedTested
                + " (" + equalPriceSlots + " slots with equal prices of the pair not swappable), other seller failed in slots without tie " + otherSellerFails + "/" + otherSellerTested
                + ", passed in tie slots " + otherSellerTiedPasses + "/" + otherSellerTiedTested
                + "; rank rule checked in " + rankSellSlots + " sell and " + rankBuySlots + " buy tie slots.");
    }

    /** Tolerance for "the bid meets the marginal price of its side". */
    private static final double PRICE_TOLERANCE = 1.0e-9;

    /** Same ranks as the market of {@code market(seed)}: random tie break, seed 1, standard rules. */
    private static final Map<String, Integer> Z0_NUMBERS = CommunityFactory.community(Composition.Z0).stream()
            .collect(java.util.stream.Collectors.toMap(lem.model.Participant::id, lem.model.Participant::number));
    private static final AllocationSolver rankSolver = new AllocationSolver(1L);

    /** Marginal prices of a trade slot: {highest allocated sell price, lowest allocated buy price}. */
    private static double[] marginalPrices(IntervalResult interval) {
        double marginalSell = Double.NaN, marginalBuy = Double.NaN;
        var settlements = PriceSetters.settlementsById(interval);
        for (Bid bid : interval.bids()) {
            if (!(PriceSetters.allocated(bid, settlements) > 0.0)) continue;
            double p = bid.reportedPriceEURPerKWh();
            if (bid.role() == Role.SELL && (Double.isNaN(marginalSell) || p > marginalSell)) marginalSell = p;
            if (bid.role() == Role.BUY && (Double.isNaN(marginalBuy) || p < marginalBuy)) marginalBuy = p;
        }
        return new double[] {marginalSell, marginalBuy};
    }

    /** Pair clause of the bids are those of the last booked pair of the slot (null if so). */
    private static String pairError(IntervalResult interval, Bid sell, Bid buy) {
        if (sell == null || buy == null) return "sell or buy setter missing";
        if (!sell.participantId().equals(interval.lastPairSellerId())
                || !buy.participantId().equals(interval.lastPairBuyerId())) {
            return "pair is not the last booked pair";
        }
        return null;
    }

    /**
     * for one trade slot with the given bids as price setters, without the pair clause; returns null if all
     * holds, else the reason. Holds if: both bids exist and are allocated above 0; their prices are the marginal prices
     * of the sell and buy sides (highest allocated sell price, lowest allocated buy price); the midpoint of the prices
     * is the unbounded clearing price (1e-9).
     */
    private static String tc4Error(IntervalResult interval, Bid sell, Bid buy) {
        if (sell == null || buy == null) return "sell or buy setter missing";
        var settlements = PriceSetters.settlementsById(interval);
        if (!(PriceSetters.allocated(sell, settlements) > 0.0) || !(PriceSetters.allocated(buy, settlements) > 0.0)) {
            return "sell or buy setter not allocated";
        }
        double[] marginal = marginalPrices(interval);
        if (Math.abs(sell.reportedPriceEURPerKWh() - marginal[0]) > PRICE_TOLERANCE
                || Math.abs(buy.reportedPriceEURPerKWh() - marginal[1]) > PRICE_TOLERANCE) {
            return "prices of the pair are not the marginal prices";
        }
        double midpoint = (sell.reportedPriceEURPerKWh() + buy.reportedPriceEURPerKWh()) / 2.0;
        if (Math.abs(midpoint - interval.unboundedClearingPriceEURPerKWh()) > 1e-9) {
            return "midpoint " + midpoint + " differs from the unbounded price "
                    + interval.unboundedClearingPriceEURPerKWh();
        }
        return null;
    }

    // ---- helpers (shared by the checks of later steps) -----------------------------------------------------------

    static DailySimulation simulation(Path data) throws Exception {
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        PvProfile pv = PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), SEASON.weekStart());
        return new DailySimulation(CommunityFactory.community(Composition.Z0), baseLoad, Map.of(SEASON, pv), heatPump,
                TruePriceModel.EEG_GROUPS, lem.forecast.ForecastSetup.OFF);
    }

    /** The market of Main in the market. */
    static ReferenceMarket market(long seed) {
        return new ReferenceMarket(seed, null, QuantitySettlement.GRID);
    }

    static DailyResult runReference(DailySimulation simulation, long seed) {
        return simulation.runWithStrategy(SEASON, market(seed), ManipulationScenario.MA_REFERENCE, Set.of(),
                MaBackgroundStrategy::new);
    }

    static DailyResult runManipulator(DailySimulation simulation, long seed, ManipulatorParams params) {
        return simulation.runWithStrategy(SEASON, market(seed), ManipulationScenario.R8_MANIPULATOR,
                Set.copyOf(params.households()), () -> new R8ManipulatorStrategy(params));
    }

    static DailyResult runOwnLimit(DailySimulation simulation, long seed, ManipulatorParams params) {
        return simulation.runWithStrategy(SEASON, market(seed), ManipulationScenario.R8_OWN_LIMIT,
                Set.copyOf(params.households()), () -> new R8ManipulatorStrategy(params.asOwnLimit()));
    }

    /** Bids, true types, settlements, prices, volume, welfare and utility of every slot; the scenario label is ignored. */
    static boolean sameMarketResults(DailyResult a, DailyResult b) {
        if (a.intervals().size() != b.intervals().size()) return false;
        for (int i = 0; i < a.intervals().size(); i++) {
            IntervalResult x = a.intervals().get(i), y = b.intervals().get(i);
            if (!(x.bids().equals(y.bids()) && x.trueTypes().equals(y.trueTypes())
                    && x.settlements().equals(y.settlements())
                    && x.localTradeOccurred() == y.localTradeOccurred()
                    && Double.compare(x.clearingPriceEURPerKWh(), y.clearingPriceEURPerKWh()) == 0
                    && Double.compare(x.unboundedClearingPriceEURPerKWh(), y.unboundedClearingPriceEURPerKWh()) == 0
                    && x.localVolumeKWh() == y.localVolumeKWh() && x.socialWelfareEUR() == y.socialWelfareEUR()
                    && x.participantUtilityEUR() == y.participantUtilityEUR()
                    && x.activeBuyBidCount() == y.activeBuyBidCount() && x.activeSellBidCount() == y.activeSellBidCount())) {
                return false;
            }
        }
        return true;
    }

    static List<Bid> bidsOf(DailyResult run, String id) {
        List<Bid> result = new ArrayList<>();
        for (IntervalResult r : run.intervals()) for (Bid bid : r.bids()) if (bid.participantId().equals(id)) result.add(bid);
        return result;
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
