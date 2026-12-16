package lem.strategy.r8;

import lem.model.Role;
import lem.model.TrueType;
import lem.observation.AgentObservation;
import lem.observation.FillStatus;
import lem.observation.OwnSlotOutcome;
import lem.observation.PublicSlotOutcome;

import java.util.List;

/**
 * Price rule of the manipulator: a pure function of the observation, the parameters and the
 * MA price m of the current slot. No state; everything the rule knows comes from the observation.
 *
 * <p>ADAPTIVE is written for the seller; the buyer is the mirror image (own willingness to pay w instead of f,
 * U instead of L, "+" instead of "-", clearing price + step). Both use the "depth" of a price p:
 * {@code f - p} for the seller, {@code p - w} for the buyer; it is above 0 exactly when the bid is manipulated.
 * Reference slot = the last own active slot in the same role. MA mode: no reference slot or depth 0; manipulation
 * mode: depth above 0, where m does not apply until the rule returns to MA.
 */
public final class ManipulatorRule {
    /** Tolerance of all value comparisons of the rule and of the "manipulated" flag. */
    static final double EPS = 1e-9;

    /** Why the rule chose its price. */
    public enum Reason {
        /** MA price m. */
        MA,
        /** ALWAYS: the limit L or U. */
        LIMIT,
        /** ADAPTIVE: first step out of MA mode, just below f (or below the clearing price). */
        ENTRY,
        /** ADAPTIVE: one step further from f, bounded by L or U. */
        STEP_AWAY,
        /** ADAPTIVE: unmatched without trade in the slot: price kept. */
        HOLD,
        /** ADAPTIVE: filled, one step back towards f. */
        STEP_BACK,
        /** ADAPTIVE: the step back would reach f: back to MA. */
        RETURN_TO_MA,
        /** TRIGGER: rule true and the bid lies beyond the own limit. */
        TRIGGER_ON,
        /** TRIGGER: the bid is the own limit f or w (rule false, nothing beyond it, or back at it). */
        OWN_LIMIT
    }

    /** Chosen reported price and the reason. */
    public record Decision(double price, Reason reason) { }

    private ManipulatorRule() { }

    /** Price for the current slot; the role is {@code observation.ownType().role()} (must be SELL or BUY). */
    public static Decision decide(AgentObservation observation, ManipulatorParams params, double m) {
        Role role = observation.ownType().role();
        if (role == Role.INACTIVE) throw new IllegalArgumentException("An inactive household does not bid.");
        ManipulatorLimits limits = ManipulatorLimits.of(params, observation.ownType().sellerOpportunityCost(),
                observation.ownType().buyerWillingnessToPay());
        return switch (params.behavior()) {
            case NEVER -> new Decision(m, Reason.MA);
            case ALWAYS -> new Decision(role == Role.SELL ? limits.sell() : limits.buy(), Reason.LIMIT);
            case ADAPTIVE -> adaptive(observation, params, limits, m);
            case TRIGGER -> TriggerRule.decide(observation, params);
        };
    }

    /** Step rule of ADAPTIVE; also used by {@link TriggerRule} (depth moving) with the own limit as {@code m}. */
    static Decision adaptive(AgentObservation observation, ManipulatorParams params, ManipulatorLimits limits,
            double m) {
        TrueType type = observation.ownType();
        boolean sell = type.role() == Role.SELL;
        double own = sell ? type.sellerOpportunityCost() : type.buyerWillingnessToPay(); // f or w
        double limit = sell ? limits.sell() : limits.buy();                               // L or U
        double s = params.step();
        double direction = sell ? -1.0 : 1.0; // manipulating moves the price this way

        OwnSlotOutcome reference = reference(observation, type.role());
        boolean unmatched = reference != null
                && (reference.fillStatus() == FillStatus.NONE || reference.fillStatus() == FillStatus.PARTIAL);
        PublicSlotOutcome publicOutcome = reference == null ? null : publicOutcome(observation, reference.slot());
        boolean trade = publicOutcome != null && publicOutcome.localTradeOccurred()
                && publicOutcome.clearingPrice().isPresent();

        if (reference == null || depth(sell, own, reference.reportedPriceEURPerKWh()) <= EPS) {
            // MA mode: enter only if MA sits at the own limit and the last bid went unmatched while others traded.
            boolean maAtOwnLimit = depth(sell, own, m) >= -EPS;
            if (maAtOwnLimit && unmatched && trade) {
                double c = publicOutcome.clearingPrice().getAsDouble();
                double candidate = sell ? Math.max(limit, Math.min(own - s, c - s))
                        : Math.min(limit, Math.max(own + s, c + s));
                if (depth(sell, own, candidate) > EPS) return new Decision(candidate, Reason.ENTRY);
            }
            return new Decision(m, Reason.MA);
        }

        // Manipulation mode: m is ignored until the return to MA.
        double p = reference.reportedPriceEURPerKWh();
        if (unmatched) {
            if (!trade) return new Decision(p, Reason.HOLD);
            double next = sell ? Math.max(limit, p + direction * s) : Math.min(limit, p + direction * s);
            return new Decision(next, Reason.STEP_AWAY);
        }
        double back = p - direction * s; // FULL: one step back towards f
        if (depth(sell, own, back) <= EPS) return new Decision(m, Reason.RETURN_TO_MA);
        return new Decision(back, Reason.STEP_BACK);
    }

    /** Seller: f - p; buyer: p - w. Above 0 = manipulated. */
    private static double depth(boolean sell, double own, double price) {
        return sell ? own - price : price - own;
    }

    /** Last own outcome in this role whose bid was active; null if there is none. */
    static OwnSlotOutcome reference(AgentObservation observation, Role role) {
        List<OwnSlotOutcome> own = observation.ownHistory();
        for (int i = own.size() - 1; i >= 0; i--) {
            OwnSlotOutcome outcome = own.get(i);
            if (outcome.role() == role && outcome.fillStatus() != FillStatus.NO_ACTIVE_BID) return outcome;
        }
        return null;
    }

    private static PublicSlotOutcome publicOutcome(AgentObservation observation, int slot) {
        List<PublicSlotOutcome> history = observation.publicHistory();
        for (int i = history.size() - 1; i >= 0; i--) if (history.get(i).slot() == slot) return history.get(i);
        throw new IllegalArgumentException("No public result for slot " + slot + " in the observation.");
    }
}
