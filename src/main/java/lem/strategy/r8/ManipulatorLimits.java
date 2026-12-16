package lem.strategy.r8;

/**
 * Limits of the manipulator, from its own limit f (EEG tariff) and its own
 * willingness to pay w.
 *
 * @param sell L: lowest price the manipulator bids as a seller
 * @param buy  U: highest price the manipulator bids as a buyer (may exceed 0.36; in ClearingRules.STANDARD the submitted price is bounded to 0.36 before the clearing)
 */
public record ManipulatorLimits(double sell, double buy) {

    public static ManipulatorLimits of(ManipulatorParams params, double f, double w) {
        double l = f * (1.0 - params.x());
        double u = w * (1.0 + params.x());
        if (params.fixedLimit()) {
            l = Math.min(params.sellLimit(), l);
            u = Math.max(params.buyLimit(), u);
        }
        return new ManipulatorLimits(l, u);
    }
}
