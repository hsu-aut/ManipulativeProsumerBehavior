package lem.market;

import lem.metrics.IntervalMetrics;
import lem.model.Allocation;
import lem.model.Bid;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.Trade;
import lem.model.TrueType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Sealed double auction with a uniform marginal price (the clearing rules) and no enforcement layer. */
public final class ReferenceMarket implements MarketMechanism {
    private final AllocationSolver solver;
    private final BiConsumer<Integer, Map<String, Long>> tieRankObserver;
    private final QuantitySettlement settlement;
    private final ClearingRules rules = ClearingRules.STANDARD;

    /**
     * @param tieRankObserver optional (tests, diagnosis): receives per slot exactly the tie ranks used for clearing
     * @param settlement      settlement of quantity differences in forecast mode; null = none
     */
    public ReferenceMarket(long seed, BiConsumer<Integer, Map<String, Long>> tieRankObserver,
            QuantitySettlement settlement) {
        this.solver = new AllocationSolver(seed);
        this.tieRankObserver = tieRankObserver;
        this.settlement = settlement;
    }

    /** Settlement of quantity differences, or null without forecast errors. */
    public QuantitySettlement settlement() { return settlement; }

    @Override public MarketType type() { return MarketType.REFERENCE; }

    @Override
    public IntervalResult clearInterval(Season season, ManipulationScenario scenario, int slot, List<TrueType> types, List<Bid> bids) {
        Map<String, Integer> numbers = new HashMap<>();
        for (TrueType type : types) numbers.put(type.participant().id(), type.participant().number());
        Map<String, Long> tieRanks = solver.tieRanks(season, bids, numbers);
        if (tieRankObserver != null) tieRankObserver.accept(slot, tieRanks);
        // the corridor bounds the submitted prices before the merit order; the reported bids stay as reported.
        Allocation preliminary = solver.solveReference(clearingBids(bids), tieRanks);
        // Midpoint of the unbounded (as reported) prices of the last pair; 0.0 without trades ("no price").
        double unboundedPrice = unboundedMidpoint(preliminary, bids);
        // The midpoint of two bounded prices lies in the corridor, so it is the clearing price as it is.
        double uniformPrice = solver.uniformMarginalPrice(preliminary);
        Allocation allocation = preliminary.withUniformPrice(uniformPrice);
        Map<String, Double> payments = new HashMap<>();
        for (var trade : allocation.trades()) {
            payments.merge(trade.buyerId(), trade.quantityKWh() * trade.priceEURPerKWh(), Double::sum);
            payments.merge(trade.sellerId(), -trade.quantityKWh() * trade.priceEURPerKWh(), Double::sum);
        }
        List<ParticipantSettlement> settlements = SettlementFactory.create(types, bids, allocation, payments, Map.of(),
                Map.of(), settlement);
        return IntervalMetrics.from(season, scenario, type(), slot, types, bids, allocation, settlements,
                0.0, 0.0, 0, 0, uniformPrice, unboundedPrice);
    }

    /** Bids as they enter the merit order: prices bounded by the rules; the same list when nothing changes. */
    private List<Bid> clearingBids(List<Bid> bids) {
        List<Bid> result = new ArrayList<>(bids.size());
        boolean changed = false;
        for (Bid bid : bids) {
            double bounded = rules.boundBidPrice(bid.reportedPriceEURPerKWh());
            if (Double.compare(bounded, bid.reportedPriceEURPerKWh()) == 0) {
                result.add(bid);
            } else {
                changed = true;
                result.add(new Bid(bid.participantId(), bid.role(), bid.slot(), bid.trueQuantityKWh(),
                        bid.reportedQuantityKWh(), bid.truePriceEURPerKWh(), bounded, bid.strategicPriceDeviation(),
                        bid.capacityWithholding()));
            }
        }
        return changed ? result : bids;
    }

    /** Midpoint of the reported (unbounded) prices of the last booked pair, found by id; 0.0 without trades. */
    private static double unboundedMidpoint(Allocation allocation, List<Bid> bids) {
        if (allocation.trades().isEmpty()) return 0.0;
        Trade last = allocation.trades().get(allocation.trades().size() - 1);
        double ask = Double.NaN;
        double value = Double.NaN;
        for (Bid bid : bids) {
            if (bid.participantId().equals(last.sellerId()) && bid.role() == Role.SELL) ask = bid.reportedPriceEURPerKWh();
            if (bid.participantId().equals(last.buyerId()) && bid.role() == Role.BUY) value = bid.reportedPriceEURPerKWh();
        }
        return (ask + value) / 2.0;
    }
}
