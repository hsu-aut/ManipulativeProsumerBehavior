package lem.market;

import lem.config.SimulationConfig;
import lem.model.Allocation;
import lem.model.Bid;
import lem.model.Role;
import lem.model.Season;
import lem.model.Trade;
import lem.random.RandomDraws;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Linear welfare maximisation is equivalent to merit-order matching for the current single-block bids. */
public final class AllocationSolver {
    private final long seed;
    private final ClearingRules rules = ClearingRules.STANDARD;

    public AllocationSolver(long seed) {
        this.seed = seed;
    }

    /** Merit order with the given tie ranks (from {@link #tieRanks}). */
    public Allocation solveReference(List<Bid> bids, Map<String, Long> tieRanks) {
        return solveSharedBidAskMeritOrder(bids, tieRanks);
    }

    /**
     * Tie rank of every active bid of the slot: a pure function of (seed, TIE, season, slot, participant number),
     * independent of all reported prices and quantities.
     *
     * @param numbers participant id to community number (from the participant list)
     */
    public Map<String, Long> tieRanks(Season season, List<Bid> bids, Map<String, Integer> numbers) {
        Map<String, Long> ranks = new HashMap<>();
        for (Bid bid : bids) if (bid.active()) {
            ranks.put(bid.participantId(), RandomDraws.bits(seed, RandomDraws.Purpose.TIE, season, bid.slot(),
                    numbers.get(bid.participantId())));
        }
        return Map.copyOf(ranks);
    }

    private Allocation solveSharedBidAskMeritOrder(List<Bid> bids, Map<String, Long> tieRanks) {
        List<OrderState> sellers = new ArrayList<>();
        List<OrderState> buyers = new ArrayList<>();
        for (Bid bid : bids) if (bid.active() && rules.acceptsBid(bid.reportedQuantityKWh())) {
            if (bid.role() == Role.SELL) sellers.add(new OrderState(bid));
            if (bid.role() == Role.BUY) buyers.add(new OrderState(bid));
        }
        // Exactly equal prices are ordered by the random rank instead of the list position.
        Comparator<OrderState> byRank = Comparator.comparingLong(o -> tieRanks.get(o.bid.participantId()));
        sellers.sort(Comparator.comparingDouble((OrderState o) -> o.bid.reportedPriceEURPerKWh())
                .thenComparing(byRank));
        buyers.sort(Comparator.comparingDouble((OrderState o) -> o.bid.reportedPriceEURPerKWh())
                .reversed().thenComparing(byRank));
        List<Trade> trades = new ArrayList<>();
        int s = 0;
        int b = 0;
        while (s < sellers.size() && b < buyers.size()) {
            OrderState seller = sellers.get(s);
            OrderState buyer = buyers.get(b);
            double ask = seller.bid.reportedPriceEURPerKWh();
            double bid = buyer.bid.reportedPriceEURPerKWh();
            if (bid + SimulationConfig.PRICE_EPS < ask) break;
            double quantity = Math.min(seller.remaining, buyer.remaining);
            if (rules.booksTrade(quantity)) {
                trades.add(new Trade(seller.bid.participantId(), buyer.bid.participantId(), quantity,
                        (ask + bid) / 2.0, ask, bid,
                        seller.bid.truePriceEURPerKWh(), buyer.bid.truePriceEURPerKWh()));
                seller.remaining -= quantity;
                buyer.remaining -= quantity;
            }
            if (rules.exhausted(seller.remaining)) s++;
            if (rules.exhausted(buyer.remaining)) b++;
        }
        return new Allocation(trades);
    }

    /** Returns the midpoint of the marginal accepted seller ask and buyer bid. */
    public double uniformMarginalPrice(Allocation allocation) {
        if (allocation.trades().isEmpty()) return 0.0;
        Trade marginal = allocation.trades().get(allocation.trades().size() - 1);
        return (marginal.sellerReportedCost() + marginal.buyerReportedValue()) / 2.0;
    }

    private static final class OrderState {
        private final Bid bid;
        private double remaining;
        private OrderState(Bid bid) { this.bid = bid; this.remaining = bid.reportedQuantityKWh(); }
    }
}
