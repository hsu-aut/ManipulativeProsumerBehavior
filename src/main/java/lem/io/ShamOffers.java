package lem.io;

import lem.config.SimulationConfig;
import lem.metrics.PriceSetters;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.TrueType;
import lem.strategy.MaBackgroundStrategy;

import java.util.Map;

/**
 * sham offers of one run. A bid is a sham offer if it is active, its role is sell and the actual sell
 * quantity of the household in the slot is below {@link MaBackgroundStrategy#MIN_BID_KWH} (an actual role other than
 * sell counts as 0). All slots and all households of the run.
 *
 * @param count       number of sham offers
 * @param reportedKWh sum of the reported quantities
 * @param tradedKWh   sum of the sell quantity matched for the household in these slots
 * @param tradeShare  traded / lem_volume_kwh of the run (0 if the volume is below MIN_ENERGY_KWH)
 */
record ShamOffers(int count, double reportedKWh, double tradedKWh, double tradeShare) {

    static ShamOffers of(DailyResult run) {
        int count = 0;
        double reported = 0.0, traded = 0.0;
        for (IntervalResult interval : run.intervals()) {
            Map<String, ParticipantSettlement> settlements = PriceSetters.settlementsById(interval);
            for (Bid bid : interval.bids()) {
                if (!bid.active() || bid.role() != Role.SELL) continue;
                double actualSell = 0.0;
                for (TrueType type : interval.trueTypes()) {
                    if (type.participant().id().equals(bid.participantId()) && type.role() == Role.SELL) {
                        actualSell = type.quantityKWh();
                    }
                }
                if (actualSell >= MaBackgroundStrategy.MIN_BID_KWH) continue;
                count++;
                reported += bid.reportedQuantityKWh();
                ParticipantSettlement settlement = settlements.get(bid.participantId());
                if (settlement != null) traded += settlement.matchedSellKWh();
            }
        }
        double volume = run.lemVolumeKWh();
        double share = volume < SimulationConfig.MIN_ENERGY_KWH ? 0.0 : traded / volume;
        return new ShamOffers(count, reported, traded, share);
    }
}
