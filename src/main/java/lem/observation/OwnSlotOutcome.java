package lem.observation;

import lem.model.Role;

import java.util.Objects;

/**
 * An agent's own bid and result in one past slot (I8). Only slots in which the agent
 * submitted a bid have an entry; physically inactive slots have none.
 *
 * <p>Deliberately omitted: utility (derivable from I3 and I8, not needed by the rule) and
 * penalties/rebates (always zero in the reference market). The past true quantity is carried only as
 * the actual quantity (I9).
 *
 * <p>Timing of I9: the bid for slot t is placed before t begins, the meter reading of t-1 is complete only
 * when t begins. A signal built from {@code actualQuantityKWh} may therefore use only slots up to t-2.
 * Fill status and price of t-1 (I8) are known at the bid for t.
 *
 * @param slot                   simulation slot of the result (time index, no information item)
 * @param role                   own role in that slot, for windows per role (I1)
 * @param reportedQuantityKWh    own reported quantity (I8)
 * @param actualQuantityKWh      actual (metered) quantity in the slot in the role of the bid, 0 if the
 *                               participant had the other role; equal to the reported quantity without error
 *                               model (I9; column {@code actual_quantity_kwh} of {@code single_bids.csv})
 * @param reportedPriceEURPerKWh own reported price (I8)
 * @param truePriceEURPerKWh     own true cost or value in that slot (I3); lets the rule reconstruct its past
 *                               price deviation without relying on the true price being constant
 * @param matchedKWh             own matched quantity in the bid's role (I8)
 * @param fillStatus             fill status against the reported quantity (I8)
 * @param paymentEUR             own payment; buyer pays positive, seller receives negative (I8)
 * @param manipulated            whether the own bid deviated from the true type (I8)
 */
public record OwnSlotOutcome(
        int slot,
        Role role,
        double reportedQuantityKWh,
        double actualQuantityKWh,
        double reportedPriceEURPerKWh,
        double truePriceEURPerKWh,
        double matchedKWh,
        FillStatus fillStatus,
        double paymentEUR,
        boolean manipulated) {

    public OwnSlotOutcome {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(fillStatus, "fillStatus");
    }
}
