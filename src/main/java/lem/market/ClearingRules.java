package lem.market;

import lem.config.SimulationConfig;
import lem.model.TruePriceModel;

/**
 * Clearing details of the market. Merit order, midpoint price of the last matched pair and
 * tie handling follow the reference market.
 *
 * <p>{@link #STANDARD} follows the upstream implementation's {@code market/MarketClearing.java}
 * (Market_Strategy_Evaluation, commit d72db6c; R. Bisson, L. P. Wagner): bids below 0.001 kWh are ignored (line 24),
 * a partial trade is booked only from 0.001 kWh on (line 64), the next bid is taken once less than 0.001 kWh remain
 * (line 76). Deviations from the upstream implementation: the lower corridor bound is the smallest EEG group tariff
 * 0.077 instead of 0.08; the corridor [0.077, 0.36] bounds every submitted price before the merit order (Wagner
 * III-C: "price corridor bounds all submitted prices"), whereas the upstream MarketClearing.java lines 82-84 bound
 * only the clearing price afterwards.
 */
public enum ClearingRules {
    /** Minimum quantity 0.001 kWh and submitted prices bounded to [0.077, 0.36] EUR/kWh. */
    STANDARD;

    /** Minimum quantity (upstream MIN_QUANTITY) in kWh. */
    public static final double MIN_QUANTITY_KWH = 0.001;

    /** Whether a bid with this reported quantity takes part in the clearing at all. */
    boolean acceptsBid(double reportedQuantityKWh) {
        return reportedQuantityKWh >= MIN_QUANTITY_KWH;
    }

    /** Whether a partial trade of this quantity is booked. */
    boolean booksTrade(double quantityKWh) {
        return quantityKWh >= MIN_QUANTITY_KWH;
    }

    /** Whether a bid with this remaining quantity is used up, so the next bid of that side is taken. */
    boolean exhausted(double remainingKWh) {
        return remainingKWh < MIN_QUANTITY_KWH;
    }

    /** Lower price bound: smallest EEG feed-in tariff (0.077). */
    public static double lowerBound() {
        return TruePriceModel.minEegGroupTariff();
    }

    /** Upper price bound: grid purchase price (0.36). */
    public static double upperBound() {
        return SimulationConfig.GRID_BUY_PRICE;
    }

    /** Submitted price as it enters the merit order: max(0.077, min(0.36, price)). */
    public double boundBidPrice(double price) {
        return Math.max(lowerBound(), Math.min(upperBound(), price));
    }
}
