package lem.strategy;

import lem.model.Bid;
import lem.model.ManipulationScenario;
import lem.model.Role;
import lem.model.TrueType;
import lem.observation.MarketHistory;
import lem.observation.OwnSlotOutcome;
import lem.observation.PublicSlotOutcome;
import lem.strategy.ma.MaHousehold;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Narrow adapter: every household bids with the upstream MA strategy (price part, {@link MaHousehold}) in the
 * environment of this project (R4, 06.11.2026).
 *
 * <ul>
 *   <li>Quantity and role come from the household's own type (net quantity after the fixed battery schedule).
 *       Like the upstream ProsumerAgent, a household with less than 0.001 kWh does not bid.</li>
 *   <li>Limits per household: sell floor = own cost, buy cap = own willingness to pay (from the true-price model,
 *       EEG groups in the main case). So MA never bids beyond its own limits.</li>
 *   <li>Before bidding in slot t, the result of slot t-1 is fed in: bid counts (I7) and, if the household bid,
 *       its own matched quantity (I8). Nothing else, so MA uses only what the upstream agents receive.</li>
 *   <li>Memory: MA keeps state per household, as in the upstream code. It is created anew when a run starts (empty
 *       history), so the same seed always gives the same run, also if one instance serves several runs one after
 *       another. A history that skips or repeats a slot is rejected. Not thread-safe.</li>
 *   <li>Bid order: order of {@code types} (ties are then broken by the market's tie rule).</li>
 * </ul>
 * The principle "no hidden memory" (P3) applies to the manipulating agent; for the background households MA's
 * memory is part of the upstream strategy and is kept on purpose.
 *
 * <p>DEVIATION from upstream: MA's memory runs through the whole simulated week (672 slots) and is never reset at
 * midnight; upstream simulates one reference day only.
 * <p>DEVIATION from upstream: only the price part of MaStrategy is used. The battery follows this project's fixed
 * self-consumption schedule; the upstream device part (ArbitragePriceGateStrategy, PebOptimizedStrategy) is not used.
 */
public final class MaBackgroundStrategy implements BidStrategy {
    /** the upstream ProsumerAgent: |net| below 0.001 kWh means no bid (REFUSE). */
    public static final double MIN_BID_KWH = 0.001;

    private final Map<String, MaHousehold> households = new HashMap<>();
    private int fedSlots;

    @Override
    public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forcedManipulators,
            MarketHistory history) {
        java.util.Objects.requireNonNull(history, "history");
        int visible = history.size();
        if (visible == 0) {
            households.clear();
            fedSlots = 0;
        }
        if (visible == fedSlots + 1) {
            feed(history.publicOutcomes().get(visible - 1), types, history);
            fedSlots = visible;
        } else if (visible != fedSlots) {
            throw new IllegalStateException("MA must see every slot exactly once: fed " + fedSlots
                    + " slots, history has " + visible + ".");
        }
        java.util.ArrayList<Bid> bids = new java.util.ArrayList<>();
        for (TrueType type : types) {
            MaHousehold household = household(type);
            if (type.role() == Role.INACTIVE || type.quantityKWh() < MIN_BID_KWH) continue;
            double truePrice = type.role() == Role.SELL ? type.sellerOpportunityCost() : type.buyerWillingnessToPay();
            bids.add(new Bid(type.participant().id(), type.role(), type.slot(), type.quantityKWh(), type.quantityKWh(),
                    truePrice, household.price(type.role()), false, false));
        }
        return bids;
    }

    /** MA state of a household (for diagnosis and tests); null before its first slot. */
    public MaHousehold household(String participantId) {
        return households.get(participantId);
    }

    private MaHousehold household(TrueType type) {
        MaHousehold household = households.computeIfAbsent(type.participant().id(),
                id -> new MaHousehold(type.sellerOpportunityCost(), type.buyerWillingnessToPay(), MaHousehold.BUY_FLOOR));
        if (household.sellFloor() != type.sellerOpportunityCost() || household.buyCap() != type.buyerWillingnessToPay()
                || household.buyFloor() != MaHousehold.BUY_FLOOR) {
            throw new IllegalStateException("The limits of " + type.participant().id() + " changed during the run.");
        }
        return household;
    }

    /** Result of the last slot for every household: own result if it bid there, otherwise "no bid". */
    private void feed(PublicSlotOutcome last, List<TrueType> types, MarketHistory history) {
        if (!types.isEmpty() && types.get(0).slot() != last.slot() + 1) {
            throw new IllegalStateException("Slot " + types.get(0).slot() + " does not follow slot " + last.slot() + ".");
        }
        for (TrueType type : types) {
            MaHousehold household = household(type);
            List<OwnSlotOutcome> own = history.observationFor(type).ownHistory();
            OwnSlotOutcome lastOwn = own.isEmpty() ? null : own.get(own.size() - 1);
            if (lastOwn != null && lastOwn.slot() == last.slot()) {
                household.afterOwnBid(lastOwn.role(), lastOwn.matchedKWh(), last.activeBuyBidCount(), last.activeSellBidCount());
            } else {
                household.afterNoBid(last.activeBuyBidCount(), last.activeSellBidCount());
            }
        }
    }
}
