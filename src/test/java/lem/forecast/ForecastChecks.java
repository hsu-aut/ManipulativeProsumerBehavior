package lem.forecast;

import lem.DailySimulation;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.market.QuantitySettlement;
import lem.market.ReferenceMarket;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Participant;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;
import lem.observation.MarketHistory;
import lem.random.RandomDraws;
import lem.strategy.BidStrategy;
import lem.strategy.MaBackgroundStrategy;
import lem.strategy.r8.ManipulatorParams;
import lem.strategy.r8.R8ManipulatorStrategy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Z3: forecast error model (draws, AR(1), parameters). */
public final class ForecastChecks {
    private static final long SEED = 11L;
    /** Placeholder values for tests only (not literature values, not defaults). */
    private static final ForecastErrorParams PLACEHOLDER = new ForecastErrorParams(0.1, 0.1, 0.1, 0.8, 0.8);

    private ForecastChecks() { }

    public static void run(Path data) throws Exception {
        checkParams();
        checkStandardNormal();
        checkAr1();
        checkErrorStructure();
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        Map<Season, PvProfile> pv = new EnumMap<>(Season.class);
        for (Season s : Season.values()) pv.put(s, PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), s.weekStart()));
        DailySimulation off = new DailySimulation(participants, baseLoad, pv, heatPump, TruePriceModel.EEG_GROUPS,
                ForecastSetup.OFF);
        DailySimulation zero = new DailySimulation(participants, baseLoad, pv, heatPump, TruePriceModel.EEG_GROUPS,
                ForecastSetup.on(new ForecastErrorParams(0, 0, 0, 0.8, 0.8), SEED, QuantitySettlement.GRID));
        DailySimulation placeholder = new DailySimulation(participants, baseLoad, pv, heatPump, TruePriceModel.EEG_GROUPS,
                ForecastSetup.on(PLACEHOLDER, SEED, QuantitySettlement.GRID));
        checkForecastTypes(off, participants);
        checkZeroErrorsEqualOff(off, zero);
        checkPhysicsUnchanged(off, placeholder);
        checkPairedForecasts(placeholder, participants);
        try {
            new ForecastSetup(ForecastErrorModel.ON, null, 1L, QuantitySettlement.GRID);
            throw new AssertionError("Forecast ON without parameters must be rejected (no defaults).");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private static final ManipulatorParams ALWAYS = ManipulatorParams.defaults(List.of("P11"),
            ManipulatorParams.Behavior.ALWAYS);

    private static DailyResult ma(DailySimulation simulation, Season season, ReferenceMarket market) {
        return simulation.runWithStrategy(season, market, ManipulationScenario.MA_REFERENCE, Set.of(),
                MaBackgroundStrategy::new);
    }

    /** sigma = 0: forecast types equal the actual types; large sigma: forecasts stay physical. */
    private static void checkForecastTypes(DailySimulation off, List<Participant> participants) {
        ForecastErrorParams large = new ForecastErrorParams(2.0, 2.0, 2.0, 0.8, 0.8);
        ForecastErrorParams none = new ForecastErrorParams(0, 0, 0, 0.8, 0.8);
        int clippedPv = 0;
        int clippedLoad = 0;
        for (Season season : Season.values()) {
            DailyResult actual = ma(off, season, grid());
            ForecastErrors zeroErrors = new ForecastErrors(SEED, none, season, participants);
            ForecastErrors largeErrors = new ForecastErrors(SEED, large, season, participants);
            for (IntervalResult interval : actual.intervals()) {
                check(ForecastTypes.of(interval.trueTypes(), zeroErrors).equals(interval.trueTypes()),
                        "sigma = 0 must give forecast types equal to the actual types (" + season + ", slot "
                                + interval.slot() + ").");
                List<TrueType> forecast = ForecastTypes.of(interval.trueTypes(), largeErrors);
                for (int i = 0; i < forecast.size(); i++) {
                    TrueType f = forecast.get(i);
                    TrueType a = interval.trueTypes().get(i);
                    double cap = f.participant().pvNominalPowerKW() * SimulationConfig.SLOT_HOURS;
                    check(f.generationKWh() >= 0.0 && f.generationKWh() <= cap, "PV forecast must lie in [0, 1 kW/kWp].");
                    if (a.generationKWh() == 0.0) check(f.generationKWh() == 0.0, "PV forecast must be 0 at night.");
                    check(f.baseLoadKWh() >= 0.0, "Load forecast must not be negative.");
                    check(f.heatPumpLoadKWh() == a.heatPumpLoadKWh(), "The heat-pump load has no forecast error.");
                    check(f.batterySocBefore() == a.batterySocBefore(), "The forecast battery starts from the actual SOC.");
                    if (a.generationKWh() > 0.0 && (f.generationKWh() == 0.0 || f.generationKWh() == cap)) clippedPv++;
                    if (a.baseLoadKWh() > 0.0 && f.baseLoadKWh() == 0.0) clippedLoad++;
                }
            }
        }
        check(clippedPv > 0 && clippedLoad > 0, "The bound test must actually reach the bounds.");
    }

    /** ON with all sigmas 0 must give exactly the results of OFF, truthful and with a manipulator. */
    private static void checkZeroErrorsEqualOff(DailySimulation off, DailySimulation zero) {
        for (Season season : Season.values()) {
            check(ma(off, season, grid()).intervals().equals(ma(zero, season, grid()).intervals()),
                    "Forecast ON with sigma = 0 must equal OFF (MA, " + season + ").");
            check(manipulated(off, season, grid()).intervals()
                            .equals(manipulated(zero, season, grid()).intervals()),
                    "Forecast ON with sigma = 0 must equal OFF (P11 ALWAYS, " + season + ").");
        }
    }

    /** Battery variant (b): the actual physics is the same as without forecast errors; bids follow the forecast. */
    private static void checkPhysicsUnchanged(DailySimulation off, DailySimulation placeholder) {
        for (Season season : Season.values()) {
            DailyResult a = ma(off, season, grid());
            DailyResult f = ma(placeholder, season, grid());
            int differentBids = 0;
            double shortfall = 0.0;
            double unused = 0.0;
            for (int slot = 0; slot < SimulationConfig.SLOTS_PER_WEEK; slot++) {
                check(a.intervals().get(slot).trueTypes().equals(f.intervals().get(slot).trueTypes()),
                        "Forecast errors must not change the actual physics (" + season + ", slot " + slot + ").");
                if (!a.intervals().get(slot).bids().equals(f.intervals().get(slot).bids())) differentBids++;
                for (var settlement : f.intervals().get(slot).settlements()) {
                    shortfall += settlement.shortfallKWh();
                    unused += settlement.unusedKWh();
                }
            }
            check(differentBids > 0, "With forecast errors the truthful bids must follow the forecast (" + season + ").");
            check(shortfall > 0.0 && unused > 0.0,
                    "With forecast errors the weekly run must settle shortfalls and unused energy via the grid (" + season + ").");
        }
    }

    /** Pair test: P11 ALWAYS against truthful, same seed: equal forecasts and lots for everybody, P11 included. */
    private static void checkPairedForecasts(DailySimulation placeholder, List<Participant> participants) {
        for (Season season : List.of(Season.SPRING, Season.SUMMER)) {
            RecordingStrategy truthfulSpy = new RecordingStrategy(new MaBackgroundStrategy());
            RecordingStrategy manipulatedSpy = new RecordingStrategy(new R8ManipulatorStrategy(ALWAYS));
            List<Map<String, Long>> truthfulLots = new ArrayList<>();
            List<Map<String, Long>> manipulatedLots = new ArrayList<>();
            DailyResult truthful = placeholder.runWithStrategy(season,
                    new ReferenceMarket(SEED, (slot, ranks) -> truthfulLots.add(ranks), QuantitySettlement.GRID),
                    ManipulationScenario.MA_REFERENCE, Set.of(), truthfulSpy);
            placeholder.runWithStrategy(season,
                    new ReferenceMarket(SEED, (slot, ranks) -> manipulatedLots.add(ranks), QuantitySettlement.GRID),
                    ManipulationScenario.R8_MANIPULATOR, Set.of("P11"), manipulatedSpy);
            ForecastErrors pure = new ForecastErrors(SEED, PLACEHOLDER, season, participants);
            for (int slot = 0; slot < SimulationConfig.SLOTS_PER_WEEK; slot++) {
                check(truthfulSpy.seen.get(slot).equals(manipulatedSpy.seen.get(slot)),
                        "Paired runs must bid on the same forecasts in slot " + slot + " (" + season + ").");
                check(truthfulSpy.seen.get(slot).equals(ForecastTypes.of(truthful.intervals().get(slot).trueTypes(), pure)),
                        "Forecasts must follow the pure derivation in slot " + slot + " (" + season + ").");
                check(truthfulLots.get(slot).equals(manipulatedLots.get(slot)), "Paired runs must use the same lots.");
            }
        }
    }

    private static ReferenceMarket grid() {
        return new ReferenceMarket(0L, null, QuantitySettlement.GRID);
    }

    private static DailyResult manipulated(DailySimulation simulation, Season season, ReferenceMarket market) {
        Supplier<BidStrategy> strategy = () -> new R8ManipulatorStrategy(ALWAYS);
        return simulation.runWithStrategy(season, market, ManipulationScenario.R8_MANIPULATOR, Set.of("P11"), strategy);
    }

    /** Records the types a strategy bids on (one list per slot) and delegates. */
    private static final class RecordingStrategy implements BidStrategy {
        private final BidStrategy delegate;
        private final List<List<TrueType>> seen = new ArrayList<>();

        RecordingStrategy(BidStrategy delegate) { this.delegate = delegate; }

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            seen.add(List.copyOf(types));
            return delegate.createBids(types, scenario, forced, history);
        }
    }

    private static void checkParams() {
        check(ForecastErrorParams.quarterHourRho(0.8) == StrictMath.pow(0.8, 0.25), "rho_15min must be rho_hour^0.25.");
        double rho15 = ForecastErrorParams.quarterHourRho(0.8);
        check(Math.abs(rho15 * rho15 * rho15 * rho15 - 0.8) < 1e-12, "Four quarter-hour steps must give the hourly rho.");
        for (double[] invalid : new double[][] {{-0.1, 0, 0, 0, 0}, {0, Double.NaN, 0, 0, 0}, {0, 0, Double.POSITIVE_INFINITY, 0, 0},
                {0, 0, 0, 1.0, 0}, {0, 0, 0, 0, -0.1}}) {
            try {
                new ForecastErrorParams(invalid[0], invalid[1], invalid[2], invalid[3], invalid[4]);
                throw new AssertionError("Invalid forecast error parameters must be rejected.");
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    private static void checkStandardNormal() {
        int n = 200_000;
        double sum = 0.0;
        double sumSq = 0.0;
        for (int i = 0; i < n; i++) {
            double z = RandomDraws.standardNormal(SEED, RandomDraws.Purpose.LOAD, Season.SPRING, i, 7);
            check(Double.isFinite(z), "Normal draws must be finite.");
            sum += z;
            sumSq += z * z;
        }
        double mean = sum / n;
        double sd = Math.sqrt(sumSq / n - mean * mean);
        check(Math.abs(mean) < 0.01 && Math.abs(sd - 1.0) < 0.01, "Normal draws must have mean 0 and sd 1: " + mean + ", " + sd);
        check(RandomDraws.standardNormal(SEED, RandomDraws.Purpose.LOAD, Season.SPRING, 3, 7)
                != RandomDraws.standardNormal(SEED, RandomDraws.Purpose.PV_INDIVIDUAL, Season.SPRING, 3, 7),
                "Different purposes must give different draws.");
    }

    /** Long series: sd = sigma, lag-1 autocorrelation = rho_15min, lag-4 = rho_hour; rho = 0 gives independence. */
    private static void checkAr1() {
        int n = 400_000;
        double sigma = 0.1;
        double rho15 = ForecastErrorParams.quarterHourRho(0.8);
        double[] eps = ForecastErrors.ar1(SEED, RandomDraws.Purpose.LOAD, Season.SUMMER, 5, sigma, rho15, n);
        check(Math.abs(sd(eps) - sigma) < 0.003, "AR(1) sd must equal sigma: " + sd(eps));
        check(Math.abs(autocorrelation(eps, 1) - rho15) < 0.01, "Lag-1 autocorrelation must be rho_15min: " + autocorrelation(eps, 1));
        check(Math.abs(autocorrelation(eps, 4) - 0.8) < 0.01, "Lag-4 autocorrelation must be rho_hour: " + autocorrelation(eps, 4));
        double[] independent = ForecastErrors.ar1(SEED, RandomDraws.Purpose.LOAD, Season.SUMMER, 5, sigma, 0.0, n);
        check(Math.abs(autocorrelation(independent, 1)) < 0.01, "rho = 0 must give independent errors.");
        double[] zero = ForecastErrors.ar1(SEED, RandomDraws.Purpose.LOAD, Season.SUMMER, 5, 0.0, rho15, 1000);
        for (double e : zero) check(e == 0.0, "sigma = 0 must give zero errors.");
        // Pure derivation: the same inputs give the same series, independent of earlier calls.
        double[] again = ForecastErrors.ar1(SEED, RandomDraws.Purpose.LOAD, Season.SUMMER, 5, sigma, rho15, 1000);
        for (int t = 0; t < 1000; t++) check(again[t] == eps[t], "AR(1) series must be a pure function of its inputs.");
    }

    /** Common PV part equal for all, individual parts and load errors differ; independent of the list order. */
    private static void checkErrorStructure() {
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        ForecastErrors commonOnly = new ForecastErrors(SEED, new ForecastErrorParams(0.1, 0.0, 0.1, 0.8, 0.8),
                Season.SPRING, participants);
        ForecastErrors full = new ForecastErrors(SEED, PLACEHOLDER, Season.SPRING, participants);
        List<Participant> reversed = new ArrayList<>(participants);
        Collections.reverse(reversed);
        ForecastErrors fullReversed = new ForecastErrors(SEED, PLACEHOLDER, Season.SPRING, reversed);
        int n1 = participants.stream().filter(p -> p.id().equals("P01")).findFirst().orElseThrow().number();
        int n2 = participants.stream().filter(p -> p.id().equals("C11")).findFirst().orElseThrow().number();
        int differentPv = 0;
        int differentLoad = 0;
        for (int t = 0; t < SimulationConfig.SLOTS_PER_WEEK; t++) {
            check(commonOnly.pvError(n1, t) == commonOnly.pvError(n2, t), "Without individual part the PV error must be common.");
            if (full.pvError(n1, t) != full.pvError(n2, t)) differentPv++;
            if (full.loadError(n1, t) != full.loadError(n2, t)) differentLoad++;
            for (Participant p : participants) {
                int n = p.number();
                check(full.pvError(n, t) == fullReversed.pvError(n, t) && full.loadError(n, t) == fullReversed.loadError(n, t),
                        "Errors must depend on the fixed number, not on the list position.");
            }
        }
        check(differentPv == SimulationConfig.SLOTS_PER_WEEK && differentLoad == SimulationConfig.SLOTS_PER_WEEK,
                "Individual PV parts and load errors must differ between households.");
        ForecastErrors otherSeason = new ForecastErrors(SEED, PLACEHOLDER, Season.SUMMER, participants);
        check(full.pvError(n1, 10) != otherSeason.pvError(n1, 10), "Seasons must get different errors.");
    }

    private static double sd(double[] x) {
        double m = 0.0;
        for (double v : x) m += v;
        m /= x.length;
        double s = 0.0;
        for (double v : x) s += (v - m) * (v - m);
        return Math.sqrt(s / x.length);
    }

    private static double autocorrelation(double[] x, int lag) {
        double m = 0.0;
        for (double v : x) m += v;
        m /= x.length;
        double num = 0.0;
        double den = 0.0;
        for (int i = 0; i < x.length; i++) {
            den += (x[i] - m) * (x[i] - m);
            if (i + lag < x.length) num += (x[i] - m) * (x[i + lag] - m);
        }
        return num / den;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
