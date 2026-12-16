package lem.strategy.r8;

import lem.observation.AgentObservation;
import lem.observation.OwnSlotOutcome;
import lem.observation.PublicSlotOutcome;
import lem.strategy.ma.MaHousehold;

import java.util.List;

/**
 * MA price of the manipulator without hidden memory: a fresh {@link MaHousehold} is fed the household's
 * own history (own role and own matched quantity per slot it bid in, otherwise "no bid") and the public bid counts
 * (I7) of every past slot, exactly as {@code MaBackgroundStrategy.feed} does. MA therefore learns from the actual own
 * results, also after manipulated bids. Uses only the observation: own history and public counts.
 */
public final class MaReplay {
    private MaReplay() { }

    /** MA price in the role of the current slot ({@code observation.ownType().role()}, must not be inactive). */
    public static double price(AgentObservation observation) {
        return household(observation).price(observation.ownType().role());
    }

    /** MA state after all past slots of the observation. */
    static MaHousehold household(AgentObservation observation) {
        MaHousehold household = new MaHousehold(observation.ownType().sellerOpportunityCost(),
                observation.ownType().buyerWillingnessToPay(), MaHousehold.BUY_FLOOR);
        List<OwnSlotOutcome> own = observation.ownHistory();
        List<PublicSlotOutcome> pub = observation.publicHistory();
        int next = 0;
        for (int i = 0; i < pub.size(); i++) {
            PublicSlotOutcome slot = pub.get(i);
            while (next < own.size() && own.get(next).slot() < slot.slot()) next++;
            if (next < own.size() && own.get(next).slot() == slot.slot()) {
                OwnSlotOutcome outcome = own.get(next);
                household.afterOwnBid(outcome.role(), outcome.matchedKWh(), slot.activeBuyBidCount(),
                        slot.activeSellBidCount());
            } else {
                household.afterNoBid(slot.activeBuyBidCount(), slot.activeSellBidCount());
            }
        }
        return household;
    }
}
