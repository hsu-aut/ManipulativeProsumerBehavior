package lem.observation;

import lem.model.IntervalResult;

import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Public market result of one past slot, identical for every agent (I5 and I7).
 *
 * <p>Since 06.11.2026 the traded volume (I6) is no longer part of this record: the market does not
 * publish it, so the agent must not see it. It stays in {@link IntervalResult#localVolumeKWh()} for evaluation.
 *
 * <p>The clearing price is an {@link OptionalDouble}: it is empty when no local trade took
 * place or the market has no uniform price, so an agent has to handle "no price" explicitly
 * instead of averaging a silent NaN. This record is the only channel through which the
 * clearing price reaches an agent (decision of 07.10.2026, see docs/informationsmodell.md).
 *
 * @param slot               simulation slot of the result (time index, no information item)
 * @param localTradeOccurred whether any local trade happened (I5: equivalent to "a price was published")
 * @param clearingPrice      uniform clearing price in EUR/kWh, empty without price (I5)
 * @param activeBuyBidCount  number of active buy bids (I7)
 * @param activeSellBidCount number of active sell bids (I7)
 */
public record PublicSlotOutcome(
        int slot,
        boolean localTradeOccurred,
        OptionalDouble clearingPrice,
        int activeBuyBidCount,
        int activeSellBidCount) {

    public PublicSlotOutcome {
        Objects.requireNonNull(clearingPrice, "clearingPrice");
    }

    static PublicSlotOutcome from(IntervalResult result) {
        double price = result.clearingPriceEURPerKWh();
        return new PublicSlotOutcome(result.slot(), result.localTradeOccurred(),
                Double.isNaN(price) ? OptionalDouble.empty() : OptionalDouble.of(price),
                result.activeBuyBidCount(), result.activeSellBidCount());
    }
}
