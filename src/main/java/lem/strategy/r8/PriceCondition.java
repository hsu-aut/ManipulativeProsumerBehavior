package lem.strategy.r8;

import lem.model.Role;
import lem.model.TrueType;
import lem.observation.AgentObservation;

import java.util.OptionalDouble;

/**
 * Price condition of the behavior TRIGGER ({@code --price-condition <Delta_sell>,<Delta_buy>}): the bid goes
 * beyond the own limit if the clearing price p of the slot before leaves a margin to the own limit.
 *
 * <p>Seller: p - f >= Delta_sell. Buyer: w - p >= Delta_buy. If there was
 * no trade in t-1, the condition is false for both roles. Comparisons are tolerant by {@link ManipulatorRule#EPS}.
 *
 * @param deltaSell margin p - f of the seller in EUR/kWh
 * @param deltaBuy  margin w - p of the buyer in EUR/kWh
 */
public record PriceCondition(double deltaSell, double deltaBuy) {

    /** Highest margin the switch accepts, in EUR/kWh. */
    public static final double MAX_DELTA = 0.25;

    public PriceCondition {
        if (!(deltaSell >= 0.0 && deltaSell <= MAX_DELTA) || !(deltaBuy >= 0.0 && deltaBuy <= MAX_DELTA)) {
            throw new IllegalArgumentException("--price-condition: each margin must lie in [0; " + MAX_DELTA + "]; found "
                    + deltaSell + "," + deltaBuy);
        }
    }

    /** The text for run.json and the CSV column, e.g. {@code price_condition:0.03,0.05}. */
    public String text() {
        return "price_condition:" + deltaSell + "," + deltaBuy;
    }

    /** True if the condition holds for the own role in the current slot of the observation. */
    public boolean holds(AgentObservation observation) {
        OptionalDouble before = TriggerRule.Signal.PRICE_BEFORE.value(observation);
        if (before.isEmpty()) return false;
        double p = before.getAsDouble();
        TrueType type = observation.ownType();
        double eps = ManipulatorRule.EPS;
        if (type.role() == Role.SELL) {
            return p - type.sellerOpportunityCost() >= deltaSell - eps;
        }
        if (type.role() == Role.BUY) {
            return type.buyerWillingnessToPay() - p >= deltaBuy - eps;
        }
        return false;
    }
}
