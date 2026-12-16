package lem.data;

import lem.config.SimulationConfig;
import lem.forecast.ForecastErrorParams;
import lem.forecast.ForecastErrors;
import lem.forecast.ForecastTypes;
import lem.metrics.PriceSetters;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.Participant;
import lem.model.ParticipantKind;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.TrueType;

import java.util.List;
import java.util.Set;

/** Edge cases of the heat-pump shift, the PV forecast cap and the gain decomposition, with hand-computed values. */
public final class ModelEdgeChecks {
    private ModelEdgeChecks() { }

    public static void run() {
        checkHeatPumpFullWindow();
        checkPvForecastCap();
        checkGainDecomposition();
    }

    /**
     * Heat-pump shift when the whole +-8-slot window of slot 100 is full: slots 85 and 86 (profile 100 each) fill the
     * capacity of slot 92, which in turn takes the demand of slot 92 itself; slot 92 fills the capacity of slot 100.
     * The 0.35 kWh that slot 100 wants to move find no capacity and stay in slot 100: 0.65 + 0.70 + 0.35 = 1.70 kWh
     * against 1.00 kWh originally. The energy of the week is preserved; 135 % is a target, not a cap.
     */
    private static void checkHeatPumpFullWindow() {
        double[] profile = new double[SimulationConfig.SLOTS_PER_WEEK];
        double[] signal = new double[SimulationConfig.SLOTS_PER_WEEK];
        profile[85] = 100.0;
        profile[86] = 100.0;
        profile[92] = 100.0;
        profile[100] = 1.0;
        signal[100] = 3.0;
        signal[92] = 2.0;
        double[] scheduled = HeatPumpScheduler.shift(profile, signal);
        double before = 0.0, after = 0.0;
        for (int slot = 0; slot < profile.length; slot++) {
            before += profile[slot];
            after += scheduled[slot];
        }
        check(Math.abs(after - before) < 1.0e-9, "Heat pump: the weekly energy changed from " + before + " to " + after + ".");
        check(scheduled[100] > 1.35 * profile[100],
                "Heat pump: slot 100 must exceed 135 % of its original energy, found " + scheduled[100] + ".");
        check(Math.abs(scheduled[100] - 1.70) < 1.0e-9, "Heat pump: slot 100 expected 1.70 kWh, found " + scheduled[100] + ".");
        System.out.printf(java.util.Locale.ROOT,
                "Heat pump full window: week energy %.9f -> %.9f kWh, slot 100: %.6f -> %.6f kWh (%.1f %%).%n",
                before, after, profile[100], scheduled[100], 100.0 * scheduled[100] / profile[100]);
    }

    /** PV forecast above the nominal power times the slot length is cut: 5 kW * 0.25 h = 1.25 kWh. */
    private static void checkPvForecastCap() {
        Participant participant = new Participant("P01", 1, ParticipantKind.PROSUMER, "PV", 1000.0, 5.0, false, 0.0,
                false, 0.0, 0.0);
        ForecastErrors errors = new ForecastErrors(1L, new ForecastErrorParams(0.1, 0.05, 0.1, 0.8, 0.8),
                Season.SUMMER, List.of(participant));
        int slot = 40;
        double error = errors.pvError(participant.number(), slot);
        double actual = 1.44 / (1.0 + error);
        double raw = actual * (1.0 + error);
        TrueType type = new TrueType(participant, slot, actual, 0.0, 0.0, 0.0, actual, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                actual, Role.SELL, actual, 0.08, 0.0);
        double forecast = ForecastTypes.of(List.of(type), errors).get(0).generationKWh();
        check(Math.abs(raw - 1.44) < 1.0e-12, "PV cap: the raw forecast must be 1.44 kWh, found " + raw + ".");
        check(Math.abs(forecast - 1.25) < 1.0e-12, "PV cap: expected 1.25 kWh, found " + forecast + ".");
        System.out.printf(java.util.Locale.ROOT,
                "PV forecast cap: 5 kW nominal, raw forecast %.6f kWh (error %.6f) -> %.6f kWh.%n", raw, error, forecast);
    }

    /**
     * Seller with feed-in tariff c = 0.08: own-limit run q0 = 2 kWh at p0 = 0.20, manipulated run q = 1 kWh at
     * p = 0.24. Price effect g (p - p0) = 1 * 0.04; allocation effect -(q0 - g)(p0 - c) = -0.12; total -0.08.
     */
    private static void checkGainDecomposition() {
        DailyResult manipulated = day(ManipulationScenario.R8_MANIPULATOR, interval(ManipulationScenario.R8_MANIPULATOR, 1.0, 0.24));
        DailyResult ownLimit = day(ManipulationScenario.R8_OWN_LIMIT, interval(ManipulationScenario.R8_OWN_LIMIT, 2.0, 0.20));
        PriceSetters.Split split = PriceSetters.split(manipulated, ownLimit, "P01");
        check(Math.abs(split.priceEffect() - 0.04) < 1.0e-12, "Gain split: price effect expected 0.04, found " + split.priceEffect());
        check(Math.abs(split.allocationEffect() + 0.12) < 1.0e-12,
                "Gain split: allocation effect expected -0.12, found " + split.allocationEffect());
        check(Math.abs(split.total() + 0.08) < 1.0e-12, "Gain split: total expected -0.08, found " + split.total());
        System.out.printf(java.util.Locale.ROOT, "Gain split: price effect %.12f, allocation effect %.12f, total %.12f.%n",
                split.priceEffect(), split.allocationEffect(), split.total());
    }

    private static IntervalResult interval(ManipulationScenario scenario, double quantityKWh, double price) {
        Bid bid = new Bid("P01", Role.SELL, 0, quantityKWh, quantityKWh, 0.08, price, false, false);
        ParticipantSettlement settlement = new ParticipantSettlement("P01", Role.SELL, 0.0, quantityKWh,
                -quantityKWh * price, 0.0, 0.0, quantityKWh * 0.08, quantityKWh * (price - 0.08));
        return new IntervalResult(Season.SUMMER, scenario, MarketType.REFERENCE, 0, "00:00",
                quantityKWh, quantityKWh, quantityKWh, quantityKWh, quantityKWh, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, price, 0.0, 0.0, 0.0,
                0.0, 0.0, 0, 0,
                List.of(bid), List.of(), List.of(settlement),
                true, price, 1, 1,
                price, "P01", null);
    }

    private static DailyResult day(ManipulationScenario scenario, IntervalResult interval) {
        return new DailyResult(Season.SUMMER, scenario, MarketType.REFERENCE,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0, 0,
                0.0, 0.0, List.of(interval), Set.of("P01"));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
