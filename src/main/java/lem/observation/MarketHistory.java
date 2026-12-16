package lem.observation;

import lem.model.Bid;
import lem.model.IntervalResult;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.TrueType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Read-only snapshot of all past market results of one simulation run (the feedback channel).
 *
 * <p>Information barrier: a history stores only {@link PublicSlotOutcome}s and per-agent
 * {@link OwnSlotOutcome}s. Interval results, bids, settlements and true types are converted
 * when a slot is recorded and then dropped, so no method can hand out foreign bids,
 * settlements or the list of all true types. An agent's own results are only reachable
 * through {@link #observationFor(TrueType)} for that agent's own type.
 *
 * <p>No look-ahead: a snapshot has a fixed number of visible slots. Slots recorded after the
 * snapshot was taken are not visible through it (see {@link FixedLengthView}).
 */
public final class MarketHistory {
    private final List<PublicSlotOutcome> publicOutcomes;
    private final Map<String, List<OwnSlotOutcome>> ownOutcomes;

    private MarketHistory(List<PublicSlotOutcome> publicOutcomes, Map<String, List<OwnSlotOutcome>> ownOutcomes) {
        this.publicOutcomes = publicOutcomes;
        this.ownOutcomes = ownOutcomes;
    }

    /** Builds a complete history from already cleared intervals, in slot order. */
    public static MarketHistory of(List<IntervalResult> results) {
        Recorder recorder = new Recorder();
        for (IntervalResult result : results) recorder.record(result);
        return recorder.snapshot();
    }

    /** Number of visible past slots. */
    public int size() {
        return publicOutcomes.size();
    }

    /** Public results of all visible past slots, oldest first. */
    public List<PublicSlotOutcome> publicOutcomes() {
        return publicOutcomes;
    }

    /**
     * Observation of exactly the agent owning {@code ownType}: its own type, the public
     * history and its own past results. All visible slots must lie before the type's slot.
     */
    public AgentObservation observationFor(TrueType ownType) {
        Objects.requireNonNull(ownType, "ownType");
        if (!publicOutcomes.isEmpty() && publicOutcomes.get(publicOutcomes.size() - 1).slot() >= ownType.slot()) {
            throw new IllegalArgumentException("History contains slot " + ownType.slot()
                    + " or later; an observation may only cover earlier slots.");
        }
        List<OwnSlotOutcome> own = ownOutcomes.getOrDefault(ownType.participant().id(), List.of());
        return new AgentObservation(ownType, publicOutcomes, own);
    }

    /**
     * Append-only recorder used by the simulation loop: record each cleared slot, take a
     * snapshot before each bidding round. Not thread-safe.
     */
    public static final class Recorder {
        private final List<PublicSlotOutcome> publicStore = new ArrayList<>();
        private final Map<String, List<OwnSlotOutcome>> ownStore = new HashMap<>();

        public void record(IntervalResult result) {
            Objects.requireNonNull(result, "result");
            if (!publicStore.isEmpty() && result.slot() <= publicStore.get(publicStore.size() - 1).slot()) {
                throw new IllegalArgumentException("Slots must be recorded in increasing order; found "
                        + result.slot() + " after " + publicStore.get(publicStore.size() - 1).slot() + ".");
            }
            Map<String, ParticipantSettlement> settlements = new HashMap<>();
            for (ParticipantSettlement settlement : result.settlements()) {
                settlements.put(settlement.participantId(), settlement);
            }
            for (Bid bid : result.bids()) {
                ParticipantSettlement settlement = settlements.get(bid.participantId());
                if (settlement == null) {
                    throw new IllegalStateException("Missing settlement for bidder " + bid.participantId()
                            + " in slot " + result.slot() + ".");
                }
                double matched = bid.role() == Role.SELL ? settlement.matchedSellKWh() : settlement.matchedBuyKWh();
                double actual = 0.0; // I9: true quantity in the role of the bid, as actual_quantity_kwh
                for (TrueType type : result.trueTypes()) {
                    if (type.participant().id().equals(bid.participantId()) && type.role() == bid.role()) {
                        actual = type.quantityKWh();
                    }
                }
                ownStore.computeIfAbsent(bid.participantId(), id -> new ArrayList<>()).add(new OwnSlotOutcome(
                        result.slot(), bid.role(), bid.reportedQuantityKWh(), actual, bid.reportedPriceEURPerKWh(),
                        bid.truePriceEURPerKWh(), matched,
                        FillStatus.of(bid, matched), settlement.paymentEUR(),
                        bid.strategicPriceDeviation() || bid.capacityWithholding()));
            }
            publicStore.add(PublicSlotOutcome.from(result));
        }

        /** Snapshot of everything recorded so far; later records do not change it. */
        public MarketHistory snapshot() {
            Map<String, List<OwnSlotOutcome>> own = new HashMap<>();
            for (Map.Entry<String, List<OwnSlotOutcome>> entry : ownStore.entrySet()) {
                own.put(entry.getKey(), new FixedLengthView<>(entry.getValue(), entry.getValue().size()));
            }
            return new MarketHistory(new FixedLengthView<>(publicStore, publicStore.size()), Map.copyOf(own));
        }
    }
}
