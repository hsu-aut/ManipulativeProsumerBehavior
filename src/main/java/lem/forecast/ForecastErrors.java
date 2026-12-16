package lem.forecast;

import lem.config.SimulationConfig;
import lem.model.Participant;
import lem.model.Season;
import lem.random.RandomDraws;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Relative forecast errors of one season week: forecast = actual * (1 + error). Every series is an AR(1) process
 * eps_t = rho15 * eps_{t-1} + sigma * sqrt(1 - rho15^2) * eta_t, started stationary in slot 0 (eps_0 = sigma * eta_0),
 * running through day and night. The innovations eta_t are pure functions of (seed, purpose, season, slot, number),
 * so eps_t depends only on these and never on bids: paired runs with the same seed get the same errors.
 */
public final class ForecastErrors {
    private static final int COMMON = 0;

    private final double[] pvCommon;
    private final Map<Integer, double[]> pvIndividual = new HashMap<>();
    private final Map<Integer, double[]> load = new HashMap<>();

    public ForecastErrors(long seed, ForecastErrorParams params, Season season, List<Participant> participants) {
        int slots = SimulationConfig.SLOTS_PER_WEEK;
        double rhoPv = ForecastErrorParams.quarterHourRho(params.rhoPvHour());
        double rhoLoad = ForecastErrorParams.quarterHourRho(params.rhoLoadHour());
        pvCommon = ar1(seed, RandomDraws.Purpose.PV_COMMON, season, COMMON, params.sigmaPvCommonShort(), rhoPv, slots);
        for (Participant participant : participants) {
            int number = participant.number();
            pvIndividual.put(number, ar1(seed, RandomDraws.Purpose.PV_INDIVIDUAL, season, number,
                    params.sigmaPvIndividualShort(), rhoPv, slots));
            load.put(number, ar1(seed, RandomDraws.Purpose.LOAD, season, number, params.sigmaLoadShort(), rhoLoad, slots));
        }
    }

    /** Relative PV error of a participant: common part plus individual part. */
    public double pvError(int participantNumber, int slot) {
        return pvCommon[slot] + series(pvIndividual, participantNumber)[slot];
    }

    /** Relative error of the household base load (not of the heat pump). */
    public double loadError(int participantNumber, int slot) {
        return series(load, participantNumber)[slot];
    }

    /** AR(1) series with the 15-minute coefficient {@code rho15}; sigma = 0 gives zeros. */
    public static double[] ar1(long seed, RandomDraws.Purpose purpose, Season season, int participantNumber,
            double sigma, double rho15, int slots) {
        double[] eps = new double[slots];
        double innovationScale = sigma * StrictMath.sqrt(1.0 - rho15 * rho15);
        for (int t = 0; t < slots; t++) {
            double eta = RandomDraws.standardNormal(seed, purpose, season, t, participantNumber);
            eps[t] = t == 0 ? sigma * eta : rho15 * eps[t - 1] + innovationScale * eta;
        }
        return eps;
    }

    private static double[] series(Map<Integer, double[]> byNumber, int participantNumber) {
        double[] values = byNumber.get(participantNumber);
        if (values == null) throw new IllegalArgumentException("No forecast errors for participant " + participantNumber);
        return values;
    }
}
