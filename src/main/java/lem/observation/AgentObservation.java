package lem.observation;

import lem.model.Role;
import lem.model.TrueType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Everything a manipulation rule may see when it decides for one agent in one slot.
 *
 * <ul>
 *   <li>{@code ownType}: the agent's OWN true type of the current slot (I1-I3), never the
 *       list of all types. The price corridor (I4) is a constant in SimulationConfig.</li>
 *   <li>{@code publicHistory}: public results of all past slots (I5-I7).</li>
 *   <li>{@code ownHistory}: the agent's own past bids and results (I8).</li>
 * </ul>
 *
 * <p>Rule for decision logic: {@code ownType.participant()} also carries master data such as
 * the strategic/coalition/withholding test-candidate flags. These describe the experiment
 * design, not information of the agent, and must NOT be used by a decision rule.
 *
 * <p>See docs/informationsmodell.md for the agreed information model.
 */
public record AgentObservation(
        TrueType ownType,
        List<PublicSlotOutcome> publicHistory,
        List<OwnSlotOutcome> ownHistory) {

    public AgentObservation {
        Objects.requireNonNull(ownType, "ownType");
        publicHistory = readOnly(Objects.requireNonNull(publicHistory, "publicHistory"));
        ownHistory = readOnly(Objects.requireNonNull(ownHistory, "ownHistory"));
    }

    /** The last {@code n} own outcomes in the given role, oldest first. */
    public List<OwnSlotOutcome> recentOwn(Role role, int n) {
        Objects.requireNonNull(role, "role");
        return lastMatching(ownHistory, n, outcome -> outcome.role() == role);
    }

    /** The last {@code n} public outcomes, oldest first. */
    public List<PublicSlotOutcome> recentPublic(int n) {
        return lastMatching(publicHistory, n, outcome -> true);
    }

    /** The last {@code n} public outcomes with local trade, oldest first. */
    public List<PublicSlotOutcome> recentPublicWithTrade(int n) {
        return lastMatching(publicHistory, n, PublicSlotOutcome::localTradeOccurred);
    }

    private static <E> List<E> lastMatching(List<E> source, int n, Predicate<E> filter) {
        if (n < 0) throw new IllegalArgumentException("n must not be negative; found " + n);
        List<E> result = new ArrayList<>();
        for (int i = source.size() - 1; i >= 0 && result.size() < n; i--) {
            if (filter.test(source.get(i))) result.add(source.get(i));
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    /** History views from MarketHistory are already read-only; anything else is copied. */
    private static <E> List<E> readOnly(List<E> list) {
        return list instanceof FixedLengthView<?> ? list : List.copyOf(list);
    }
}
