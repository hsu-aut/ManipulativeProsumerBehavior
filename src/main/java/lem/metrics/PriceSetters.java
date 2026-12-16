package lem.metrics;

import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ParticipantSettlement;
import lem.model.Role;

import java.util.HashMap;
import java.util.Map;

/**
 * who set the price in a slot, and where a manipulator's gain came from. Everything is derived from
 * the bids and settlements of a slot ({@code IntervalResult.bids()} and {@code settlements()}); the market is not
 * touched. Reusable for the single-bid output.
 */
public final class PriceSetters {
    private PriceSetters() { }

    /**
     * Price setters of one slot: the sell and the buy bid of the last booked pair (null without trade).
     *
     * @param sellSetter sell bid of the household {@code lastPairSellerId}
     * @param buySetter  buy bid of the household {@code lastPairBuyerId}
     */
    public record Slot(Bid sellSetter, Bid buySetter) {
        /** Midpoint of the prices of the last pair: the unbounded clearing price (NaN without both bids). */
        public double midpoint() {
            if (sellSetter == null || buySetter == null) return Double.NaN;
            return (sellSetter.reportedPriceEURPerKWh() + buySetter.reportedPriceEURPerKWh()) / 2.0;
        }

        public boolean isSetter(String participantId) {
            return sellSetter != null && sellSetter.participantId().equals(participantId)
                    || buySetter != null && buySetter.participantId().equals(participantId);
        }
    }

    /** Allocated quantity of a bid in kWh: sold for a sell bid, bought for a buy bid. */
    public static double allocated(Bid bid, Map<String, ParticipantSettlement> settlements) {
        ParticipantSettlement settlement = settlements.get(bid.participantId());
        if (settlement == null) return 0.0;
        return bid.role() == Role.SELL ? settlement.matchedSellKWh()
                : bid.role() == Role.BUY ? settlement.matchedBuyKWh() : 0.0;
    }

    public static Map<String, ParticipantSettlement> settlementsById(IntervalResult interval) {
        Map<String, ParticipantSettlement> byId = new HashMap<>();
        for (ParticipantSettlement settlement : interval.settlements()) byId.put(settlement.participantId(), settlement);
        return byId;
    }

    /** Price setters of a slot: the bids of the last booked pair; slots without trade have no setter. */
    public static Slot of(IntervalResult interval) {
        return of(interval, interval.lastPairSellerId(), interval.lastPairBuyerId());
    }

    /**
     * The sell bid of {@code sellerId} and the buy bid of {@code buyerId} in the slot, each only if allocated above 0
     * (null otherwise). The explicit ids exist for the counter-checks of TC4.
     */
    public static Slot of(IntervalResult interval, String sellerId, String buyerId) {
        if (!interval.localTradeOccurred()) return new Slot(null, null);
        Map<String, ParticipantSettlement> settlements = settlementsById(interval);
        Bid sell = null, buy = null;
        for (Bid bid : interval.bids()) {
            if (!(allocated(bid, settlements) > 0.0)) continue;
            if (bid.role() == Role.SELL && bid.participantId().equals(sellerId)) sell = bid;
            else if (bid.role() == Role.BUY && bid.participantId().equals(buyerId)) buy = bid;
        }
        return new Slot(sell, buy);
    }

    /**
     * Gain split of a household between a run and the reference run "own limit" (same seed, same season).
     *
     * @param priceEffect      sum over slots of the effect of the price difference on the jointly traded quantity
     * @param allocationEffect sum over slots of the effect of the quantity difference
     */
    public record Split(double priceEffect, double allocationEffect, int slotsQuantityDiffers) {
        public double total() { return priceEffect + allocationEffect; }
    }

    /**
     * split of {@code U(run) - U(ownLimit)} for one household, slot by slot. With q the allocated quantity,
     * p the paid clearing price, m the run, o the own-limit run, g = min(q_m, q_o):
     * seller price effect g (p_m - p_o), allocation effect (q_m - g)(p_m - c) - (q_o - g)(p_o - c);
     * buyer price effect g (p_o - p_m), allocation effect (q_m - g)(w - p_m) - (q_o - g)(w - p_o).
     */
    public static Split split(DailyResult run, DailyResult ownLimit, String household) {
        Map<Integer, IntervalResult> ownBySlot = new HashMap<>();
        for (IntervalResult interval : ownLimit.intervals()) ownBySlot.put(interval.slot(), interval);
        double price = 0.0, allocation = 0.0;
        int differs = 0;
        for (IntervalResult m : run.intervals()) {
            IntervalResult o = ownBySlot.get(m.slot());
            if (o == null) throw new IllegalStateException("Slot " + m.slot() + " missing in the own-limit run.");
            Bid bidM = bidOf(m, household), bidO = bidOf(o, household);
            double qm = bidM == null ? 0.0 : allocated(bidM, settlementsById(m));
            double qo = bidO == null ? 0.0 : allocated(bidO, settlementsById(o));
            if (qm == 0.0 && qo == 0.0) continue;
            if (qm != qo) differs++;
            double g = Math.min(qm, qo);
            double pm = qm > 0.0 || g > 0.0 ? m.clearingPriceEURPerKWh() : 0.0;
            double po = qo > 0.0 ? o.clearingPriceEURPerKWh() : 0.0;
            Role role = (qm > 0.0 ? bidM : bidO).role();
            double sign = role == Role.SELL ? 1.0 : -1.0; // seller: price up is a gain; buyer: price down is a gain
            if (g > 0.0) price += sign * g * (pm - po);
            // seller term (p - c), buyer term (w - p): both are sign * (p - a) with a = true price of the bid
            if (qm - g != 0.0) allocation += (qm - g) * sign * (pm - bidM.truePriceEURPerKWh());
            if (qo - g != 0.0) allocation -= (qo - g) * sign * (po - bidO.truePriceEURPerKWh());
        }
        return new Split(price, allocation, differs);
    }

    /**
     * grid term of a household in a slot: utility minus (true contribution minus payment). 0 without quantity
     * differences (no forecast errors); 0 for households without settlement.
     */
    public static double netTerm(IntervalResult interval, String household) {
        ParticipantSettlement s = settlementsById(interval).get(household);
        if (s == null) return 0.0;
        return s.utilityEUR() - (s.trueContributionEUR() - s.paymentEUR());
    }

    /** Sum of {@link #netTerm} over all slots of a run. */
    public static double netTermSum(DailyResult run, String household) {
        double sum = 0.0;
        for (IntervalResult interval : run.intervals()) sum += netTerm(interval, household);
        return sum;
    }

    private static Bid bidOf(IntervalResult interval, String household) {
        for (Bid bid : interval.bids()) if (bid.participantId().equals(household)) return bid;
        return null;
    }
}
