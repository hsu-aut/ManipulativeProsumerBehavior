package lem.market;

import lem.DailySimulation;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Participant;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;
import lem.forecast.ForecastSetup;
import lem.strategy.MaBackgroundStrategy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R2: the clearing details behind ClearingRules. Tests are kept apart on purpose:
 * (1) the corridor bound of the submitted prices, (2) the 0.001 kWh threshold, (3) whole weeks.
 */
public final class ClearingRulesChecks {
    private static final double EPS = 1e-12;
    private static final List<Participant> COMMUNITY = CommunityFactory.community(Composition.Z0);

    private ClearingRulesChecks() { }

    public static void run(Path data) throws Exception {
        checkPriceBound();
        checkThreshold();
        checkWeeks(data);
    }

    /**
     * (1) every submitted price is bounded to [0.077, 0.36] before the merit order (Wagner III-C); the
     * midpoint of the last pair is built from the bounded prices, the reported bids in the output stay as reported.
     */
    private static void checkPriceBound() {
        // The bound itself: below 0.077 -> 0.077, above 0.36 -> 0.36, inside unchanged.
        checkClose(0.077, ClearingRules.STANDARD.boundBidPrice(0.05), "STANDARD: bid 0.05 is carried as 0.077.");
        checkClose(0.077, ClearingRules.STANDARD.boundBidPrice(0.06), "STANDARD: bid 0.06 is carried as 0.077.");
        checkClose(0.36, ClearingRules.STANDARD.boundBidPrice(0.40), "STANDARD: bid 0.40 is carried as 0.36.");
        checkClose(0.20, ClearingRules.STANDARD.boundBidPrice(0.20), "STANDARD: a bid inside the corridor is unchanged.");
        checkClose(0.077, ClearingRules.STANDARD.boundBidPrice(0.077), "STANDARD: the lower bound itself is unchanged.");

        // AC2: seller 0.05 and buyer 0.06 are both carried as 0.077; midpoint (0.077 + 0.077) / 2 = 0.077, the buyer
        // pays 0.077 * 1.0 kWh although he bid 0.06 (accepted on purpose, as in the market).
        List<Order> low = List.of(sell("P01", 1.0, 0.05), buy("C01", 1.0, 0.06));
        IntervalResult baseline = clear(low);
        checkClose(0.077, baseline.clearingPriceEURPerKWh(), "STANDARD: both bids carried as 0.077, price 0.077.");
        checkClose(0.055, baseline.unboundedClearingPriceEURPerKWh(),
                "Unbounded midpoint of the reported prices (0.05 + 0.06) / 2 = 0.055 must be kept for the key figure.");
        check(baseline.clearingPriceBounded(), "The corridor changed the price, must be reported.");
        checkClose(0.077 * 1.0, settlement(baseline, "C01").paymentEUR(), "The buyer pays 0.077, more than his bid 0.06.");
        checkClose(-0.077 * 1.0, settlement(baseline, "P01").paymentEUR(), "The seller receives 0.077.");
        // The output keeps the reported bids (not the bounded ones).
        checkClose(0.05, bidPrice(baseline, "P01"), "The reported seller bid in the output stays 0.05.");
        checkClose(0.06, bidPrice(baseline, "C01"), "The reported buyer bid in the output stays 0.06.");

        // Midpoint of the bounded prices differs from the old rule (bound after the midpoint): seller 0.30, buyer 0.60
        // -> 0.36; (0.30 + 0.36) / 2 = 0.33 (old rule: (0.30 + 0.60) / 2 = 0.45 -> 0.36); unbounded (0.30 + 0.60) / 2 = 0.45.
        IntervalResult capped = clear(List.of(sell("P01", 1.0, 0.30), buy("C01", 1.0, 0.60)));
        checkClose(0.33, capped.clearingPriceEURPerKWh(), "STANDARD: buyer 0.60 is carried as 0.36, midpoint 0.33.");
        checkClose(0.45, capped.unboundedClearingPriceEURPerKWh(), "Unbounded midpoint 0.45.");
        check(capped.clearingPriceBounded(), "0.33 differs from 0.45, the corridor acted.");
        checkClose(0.33, settlement(capped, "C01").paymentEUR(), "The buyer pays 0.33.");
        checkClose(0.60, bidPrice(capped, "C01"), "The reported buyer bid in the output stays 0.60.");

        // fixed values of the corridor [0.077, 0.36] (smallest EEG group tariff, not 0.08).
        checkClose(0.077, ClearingRules.lowerBound(), "STANDARD lower bound is the smallest EEG tariff 0.077.");
        checkClose(0.36, ClearingRules.upperBound(), "STANDARD upper bound is the grid price 0.36.");
        List<Order> belowEeg = List.of(sell("P01", 1.0, 0.073), buy("C01", 1.0, 0.080));
        // Seller 0.073 is carried as 0.077: (0.077 + 0.080) / 2 = 0.0785.
        checkClose(0.0785, clear(belowEeg).clearingPriceEURPerKWh(), "STANDARD: seller 0.073 -> 0.077, midpoint 0.0785.");
        List<Order> betweenBounds = List.of(sell("P01", 1.0, 0.077), buy("C01", 1.0, 0.080));
        checkClose(0.0785, clear(betweenBounds).clearingPriceEURPerKWh(),
                "STANDARD: midpoint 0.0785 between 0.077 and 0.08 stays 0.0785.");
        check(!clear(betweenBounds).clearingPriceBounded(), "0.0785 is not bounded.");
        List<Order> aboveGrid = List.of(sell("P01", 1.0, 0.36), buy("C01", 1.0, 0.38));
        // Buyer 0.38 is carried as 0.36: (0.36 + 0.36) / 2 = 0.36.
        checkClose(0.36, clear(aboveGrid).clearingPriceEURPerKWh(), "STANDARD: buyer 0.38 -> 0.36, price 0.36.");

        List<Order> high = List.of(sell("P01", 1.0, 0.40), buy("C01", 1.0, 0.50));
        IntervalResult highRun = clear(high);
        // Both carried as 0.36: (0.36 + 0.36) / 2 = 0.36.
        checkClose(0.36, highRun.clearingPriceEURPerKWh(), "STANDARD: both bids carried as 0.36, price 0.36.");
        checkClose(0.45, highRun.unboundedClearingPriceEURPerKWh(), "Unbounded midpoint 0.45.");

        List<Order> none = List.of(sell("P01", 1.0, 0.30), buy("C01", 1.0, 0.20));
        IntervalResult noTrade = clear(none);
        check(!noTrade.localTradeOccurred() && Double.isNaN(noTrade.clearingPriceEURPerKWh())
                        && Double.isNaN(noTrade.unboundedClearingPriceEURPerKWh()) && !noTrade.clearingPriceBounded(),
                "Without trade there is no price, also not after the bound.");
    }

    /** (2) the upstream minimum quantity 0.001 kWh: bids below are ignored, partial trades below are not booked. */
    private static void checkThreshold() {
        IntervalResult exact = clear(List.of(sell("P01", 0.001, 0.08), buy("C01", 1.0, 0.36)));
        check(exact.localTradeOccurred(), "A trade of exactly 0.001 kWh is booked.");
        checkClose(0.001, exact.localVolumeKWh(), "Volume of exactly 0.001 kWh.");

        List<Order> tinyBid = List.of(sell("P01", 0.0009, 0.08), buy("C01", 1.0, 0.36));
        check(!clear(tinyBid).localTradeOccurred(), "STANDARD ignores a bid of 0.0009 kWh.");

        // P01 sells 1.0; C01 takes 0.9995, so 0.0005 kWh would remain for C02 (who bids lower).
        List<Order> rest = List.of(sell("P01", 1.0, 0.08), buy("C01", 0.9995, 0.36), buy("C02", 0.5, 0.30));
        IntervalResult baseline = clear(rest);
        checkClose(0.9995, baseline.localVolumeKWh(), "STANDARD does not book the partial trade of 0.0005 kWh.");
        checkClose(0.22, baseline.clearingPriceEURPerKWh(), "STANDARD: the last booked pair is P01/C01, price (0.08 + 0.36) / 2.");
        check(settlement(baseline, "C02").matchedBuyKWh() == 0.0, "C02 gets nothing under STANDARD.");
    }

    /** Whole MA weeks: with MA bids (all inside the corridor) the STANDARD bound never acts and prices lie in it. */
    private static void checkWeeks(Path data) throws Exception {
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        Map<Season, PvProfile> pv = new EnumMap<>(Season.class);
        for (Season s : List.of(Season.WINTER, Season.SPRING, Season.SUMMER)) {
            pv.put(s, PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), s.weekStart()));
        }
        DailySimulation simulation = new DailySimulation(COMMUNITY, baseLoad, pv, heatPump, TruePriceModel.EEG_GROUPS,
                ForecastSetup.OFF);
        for (Season season : pv.keySet()) {
            DailyResult baseline = simulation.runWithStrategy(season, new ReferenceMarket(7L, null, null),
                    ManipulationScenario.MA_REFERENCE, Set.of(), MaBackgroundStrategy::new);
            for (IntervalResult r : baseline.intervals()) {
                check(!r.clearingPriceBounded(), "MA bids lie inside the corridor, the bound must never act (slot "
                        + r.slot() + ", " + season + ").");
                if (r.localTradeOccurred()) {
                    check(r.clearingPriceEURPerKWh() >= ClearingRules.lowerBound() - EPS
                                    && r.clearingPriceEURPerKWh() <= SimulationConfig.GRID_BUY_PRICE + EPS,
                            "STANDARD prices lie in the corridor (slot " + r.slot() + ").");
                }
            }
        }
    }

    private record Order(String id, Role role, double quantity, double price) {
        @Override public String toString() { return id + " " + role + " " + quantity + "@" + price; }
    }

    private static Order sell(String id, double quantity, double price) { return new Order(id, Role.SELL, quantity, price); }

    private static Order buy(String id, double quantity, double price) { return new Order(id, Role.BUY, quantity, price); }

    /** Clears one hand-made slot (summer, slot 0); true price = reported price, list order = order of the orders. */
    private static IntervalResult clear(List<Order> orders) {
        List<TrueType> types = new ArrayList<>();
        List<Bid> bids = new ArrayList<>();
        for (Order o : orders) {
            Participant participant = COMMUNITY.stream().filter(p -> p.id().equals(o.id())).findFirst().orElseThrow();
            double net = o.role() == Role.SELL ? o.quantity() : -o.quantity();
            types.add(new TrueType(participant, 0, 0, 0, 0, 0, net, 0, 0, 0, 0, 0, 0, net, o.role(), o.quantity(),
                    o.price(), o.price()));
            bids.add(new Bid(o.id(), o.role(), 0, o.quantity(), o.quantity(), o.price(), o.price(), false, false));
        }
        return new ReferenceMarket(0L, null, null)
                .clearInterval(Season.SUMMER, ManipulationScenario.MA_REFERENCE, 0, types, bids);
    }

    /** Reported price of the bid of this household as it is kept in the interval result (output). */
    private static double bidPrice(IntervalResult result, String id) {
        return result.bids().stream().filter(b -> b.participantId().equals(id)).findFirst().orElseThrow()
                .reportedPriceEURPerKWh();
    }

    private static ParticipantSettlement settlement(IntervalResult result, String id) {
        return result.settlements().stream().filter(s -> s.participantId().equals(id)).findFirst().orElseThrow();
    }

    private static void checkClose(double expected, double actual, String message) {
        if (Math.abs(expected - actual) > EPS) throw new AssertionError(message + " Expected " + expected + ", found " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
