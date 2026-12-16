package lem.strategy;

import lem.model.Bid;
import lem.model.ManipulationScenario;
import lem.model.TrueType;
import lem.observation.MarketHistory;

import java.util.List;
import java.util.Set;

public interface BidStrategy {
    /**
     * Bidding with feedback: {@code history} is a read-only snapshot of all earlier slots of the current run.
     */
    List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forcedManipulators,
            MarketHistory history);
}
