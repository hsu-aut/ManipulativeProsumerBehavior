package lem.model;

import lem.config.SimulationConfig;

/** How the true seller cost and buyer value of each participant are derived. */
public enum TruePriceModel {
    /**
     * the market: sellers at the EEG feed-in tariff of their group (PV up to 10 kWp, partial feed-in,
     * commissioned from 08/2022), group = (fixed participant number - 1) mod 7, see {@link #EEG_GROUP_TARIFFS};
     * buyers pay the grid price minus (k mod 6) * 0.003 (different retail tariffs).
     */
    EEG_GROUPS;

    /** EEG feed-in tariffs of the seven groups in EUR/kWh: 8.20, 8.11, 8.03, 7.94, 7.86, 7.78, 7.70 ct. */
    static final double[] EEG_GROUP_TARIFFS = {0.0820, 0.0811, 0.0803, 0.0794, 0.0786, 0.0778, 0.0770};

    /** EEG group (0-6) of a participant: (fixed participant number - 1) mod 7, so P01 is group 0 and P11 group 3. */
    public static int eegGroup(Participant participant) {
        return (participant.number() - 1) % EEG_GROUP_TARIFFS.length;
    }

    /** EEG feed-in tariff of a group (0-6) in EUR/kWh. */
    public static double eegGroupTariff(int group) {
        return EEG_GROUP_TARIFFS[group];
    }

    /** Smallest EEG feed-in tariff of all groups in EUR/kWh (0.0770). */
    public static double minEegGroupTariff() {
        double min = Double.POSITIVE_INFINITY;
        for (double tariff : EEG_GROUP_TARIFFS) min = Math.min(min, tariff);
        return min;
    }

    public double sellerCost(Participant participant) {
        return EEG_GROUP_TARIFFS[eegGroup(participant)];
    }

    public double buyerValue(Participant participant) {
        return SimulationConfig.GRID_BUY_PRICE - participant.buyerValueDiscount();
    }
}
