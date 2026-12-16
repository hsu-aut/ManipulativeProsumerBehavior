package lem.observation;

import lem.config.SimulationConfig;
import lem.model.Bid;

/**
 * Fill status of an agent's own bid in a past slot (I8), measured against the REPORTED
 * quantity. The tolerance is {@link SimulationConfig#MIN_ENERGY_KWH}, the same threshold the
 * allocation solver uses to create trades and to retire filled orders.
 */
public enum FillStatus {
    /** Active bid, matched up to the reported quantity. */
    FULL,
    /** Active bid, matched in part. */
    PARTIAL,
    /** Active bid, not matched at all. */
    NONE,
    /** A bid exists but was not active (e.g. fully withheld); kept apart from {@link #NONE}. */
    NO_ACTIVE_BID;

    static FillStatus of(Bid bid, double matchedKWh) {
        if (!bid.active()) return NO_ACTIVE_BID;
        if (matchedKWh <= SimulationConfig.MIN_ENERGY_KWH) return NONE;
        if (bid.reportedQuantityKWh() - matchedKWh <= SimulationConfig.MIN_ENERGY_KWH) return FULL;
        return PARTIAL;
    }
}
