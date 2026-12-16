package lem.strategy.r8;

import lem.model.Bid;
import lem.model.ManipulationScenario;
import lem.model.Role;
import lem.model.TrueType;
import lem.observation.AgentObservation;
import lem.observation.MarketHistory;
import lem.strategy.BidStrategy;
import lem.strategy.MaBackgroundStrategy;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * R8: all households bid with MA ({@link MaBackgroundStrategy}, unchanged), except the manipulators of
 * {@link ManipulatorParams#households()} (one or more), whose prices come from {@link ManipulatorRule}. Each
 * member decides alone from its own observation; there is no shared state between members. A manipulator keeps no
 * memory: its MA price is recomputed from its own observation in every slot ({@link MaReplay}). Quantity is the
 * household's own quantity (of the forecast), at least 0.001 kWh as for MA, unless a {@link Withholding} is
 * given: then in its role the reported quantity is {@code q * (1 - share)} and the bid carries
 * {@code capacityWithholding} (also with share 0); with share 1 the bid stays in the list with quantity 0 (inactive).
 * Bid order is the order of {@code types}. One instance per run (the inner MA strategy restarts when a run begins).
 */
public final class R8ManipulatorStrategy implements BidStrategy {
    private final ManipulatorParams params;
    private final Withholding withholding;
    private final MaBackgroundStrategy others = new MaBackgroundStrategy();

    public R8ManipulatorStrategy(ManipulatorParams params) {
        this(params, Withholding.NONE);
    }

    public R8ManipulatorStrategy(ManipulatorParams params, Withholding withholding) {
        this.params = Objects.requireNonNull(params, "params");
        this.withholding = Objects.requireNonNull(withholding, "withholding");
    }

    @Override
    public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forcedManipulators,
            MarketHistory history) {
        List<Bid> bids = new ArrayList<>(others.createBids(types, scenario, forcedManipulators, history));
        for (TrueType type : types) {
            if (!params.households().contains(type.participant().id())) continue;
            int index = indexOf(bids, type.participant().id());
            if (index < 0) continue; // this member has nothing to bid in this slot; the others still decide
            AgentObservation observation = history.observationFor(type);
            double m = MaReplay.price(observation);
            ManipulatorRule.Decision decision = ManipulatorRule.decide(observation, params, m);
            bids.set(index, manipulatorBid(type, decision.price()));
        }
        return bids;
    }

    private Bid manipulatorBid(TrueType type, double price) {
        boolean sell = type.role() == Role.SELL;
        double truePrice = sell ? type.sellerOpportunityCost() : type.buyerWillingnessToPay();
        boolean manipulated = sell ? price < truePrice - ManipulatorRule.EPS
                : price > truePrice + ManipulatorRule.EPS;
        boolean withheld = withholding.active() && type.role() == withholding.role();
        double reported = withheld ? type.quantityKWh() * (1.0 - withholding.share()) : type.quantityKWh();
        return new Bid(type.participant().id(), type.role(), type.slot(), type.quantityKWh(), reported,
                truePrice, price, manipulated, withheld);
    }

    private static int indexOf(List<Bid> bids, String id) {
        for (int i = 0; i < bids.size(); i++) if (bids.get(i).participantId().equals(id)) return i;
        return -1;
    }
}
