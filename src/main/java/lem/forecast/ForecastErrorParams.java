package lem.forecast;

/**
 * Parameters of the forecast error model for the short horizon (bid shortly before the slot), with one fixed
 * sigma for the short horizon. No default values: they are set by the user (placeholders only in tests and control runs).
 *
 * @param sigmaPvCommonShort     sd of the PV error part common to all households, short horizon
 * @param sigmaPvIndividualShort sd of the individual PV error part, short horizon
 * @param sigmaLoadShort         sd of the household load error (independent per household), short horizon
 * @param rhoPvHour              AR(1) coefficient of both PV parts per hour; per 15 min: rho^0.25
 * @param rhoLoadHour            AR(1) coefficient of the load error per hour; per 15 min: rho^0.25
 */
public record ForecastErrorParams(double sigmaPvCommonShort, double sigmaPvIndividualShort, double sigmaLoadShort,
        double rhoPvHour, double rhoLoadHour) {

    public ForecastErrorParams {
        sigma(sigmaPvCommonShort, "sigmaPvCommonShort");
        sigma(sigmaPvIndividualShort, "sigmaPvIndividualShort");
        sigma(sigmaLoadShort, "sigmaLoadShort");
        rho(rhoPvHour, "rhoPvHour");
        rho(rhoLoadHour, "rhoLoadHour");
    }

    /** AR(1) coefficient per 15-minute slot from the hourly value: rho_15min = rho_hour^0.25. */
    public static double quarterHourRho(double rhoHour) {
        return StrictMath.pow(rhoHour, 0.25);
    }

    private static void sigma(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative: " + value);
        }
    }

    private static void rho(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0 || value >= 1.0) {
            throw new IllegalArgumentException(name + " must lie in [0, 1): " + value);
        }
    }
}
