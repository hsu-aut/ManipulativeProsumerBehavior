package lem.metrics;

import lem.config.SimulationConfig;
import lem.model.Allocation;
import lem.model.Bid;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.TrueType;
import lem.util.TimeUtil;

import java.util.List;

public final class IntervalMetrics {
    private IntervalMetrics() { }

    /** @param unboundedClearingPrice midpoint of the unbounded reported prices of the last pair (ClearingRules.STANDARD bounds the prices before the clearing) */
    public static IntervalResult from(Season season, ManipulationScenario scenario, MarketType market, int slot,
            List<TrueType> types, List<Bid> bids, Allocation allocation, List<ParticipantSettlement> settlements,
            double corePaymentAdjustmentDistanceEUR,
            double coreMaxViolationBeforeEUR, int coreTestedConstraints, int coreBindingConstraints,
            double clearingPrice, double unboundedClearingPrice) {
        double supply = 0.0, demand = 0.0, trueSupply = 0.0, trueDemand = 0.0, heatPump = 0.0,
                pvGeneration = 0.0, totalConsumption = 0.0, selfConsumption = 0.0, selfSupply = 0.0,
                batteryCharge = 0.0, batteryDischarge = 0.0, batteryLoss = 0.0, socSum = 0.0;
        int batteryCount = 0, activeBuyBids = 0, activeSellBids = 0;
        for (Bid bid : bids) {
            if (bid.role() == Role.SELL) supply += bid.reportedQuantityKWh();
            if (bid.role() == Role.BUY) demand += bid.reportedQuantityKWh();
            if (bid.active() && bid.role() == Role.SELL) activeSellBids++;
            if (bid.active() && bid.role() == Role.BUY) activeBuyBids++;
        }
        for (TrueType type : types) {
            if (type.role() == Role.SELL) trueSupply += type.quantityKWh();
            if (type.role() == Role.BUY) trueDemand += type.quantityKWh();
            heatPump += type.heatPumpLoadKWh();
            pvGeneration += type.generationKWh();
            totalConsumption += type.totalLoadKWh();
            selfConsumption += type.directSelfConsumptionKWh() + type.batteryChargeKWh();
            selfSupply += type.directSelfConsumptionKWh() + type.batteryDischargeKWh();
            batteryCharge += type.batteryChargeKWh();
            batteryDischarge += type.batteryDischargeKWh();
            batteryLoss += type.batteryLossKWh();
            if (type.participant().hasBattery()) {
                socSum += type.batterySocAfter();
                batteryCount++;
            }
        }
        double utility = 0.0, balance = 0.0, penalties = 0.0, rebates = 0.0, buyerPayments = 0.0, bought = 0.0;
        for (ParticipantSettlement settlement : settlements) {
            utility += settlement.utilityEUR();
            balance += settlement.paymentEUR() + settlement.penaltyEUR() - settlement.penaltyRebateEUR();
            penalties += settlement.penaltyEUR();
            rebates += settlement.penaltyRebateEUR();
            if (settlement.matchedBuyKWh() > SimulationConfig.MIN_ENERGY_KWH) {
                buyerPayments += Math.max(0.0, settlement.paymentEUR());
                bought += settlement.matchedBuyKWh();
            }
        }
        double volume = allocation.totalVolumeKWh();
        double submittedTransactions = supply + demand;
        double matchRate = submittedTransactions > SimulationConfig.MIN_ENERGY_KWH
                ? 2.0 * volume / submittedTransactions : 0.0;
        double sellerSideMatchRate = supply > SimulationConfig.MIN_ENERGY_KWH ? volume / supply : 0.0;
        double buyerSideMatchRate = demand > SimulationConfig.MIN_ENERGY_KWH ? volume / demand : 0.0;
        double mainMarketImport = Math.max(0.0, trueDemand - volume);
        double mainMarketExport = Math.max(0.0, trueSupply - volume);
        // Single definition of "no local trade": the flag and the NaN price use the same volume threshold.
        boolean localTradeOccurred = volume > SimulationConfig.MIN_ENERGY_KWH;
        double publishedClearingPrice = localTradeOccurred ? clearingPrice : Double.NaN;
        return new IntervalResult(season, scenario, market, slot, TimeUtil.slotToDateTime(season, slot), volume, supply, demand, trueSupply,
                trueDemand, heatPump, pvGeneration, totalConsumption, selfConsumption, selfSupply, batteryCharge,
                batteryDischarge, batteryLoss, batteryCount == 0 ? 0.0 : socSum / batteryCount,
                mainMarketImport, mainMarketExport,
                allocation.trueWelfare(), utility,
                matchRate, sellerSideMatchRate, buyerSideMatchRate,
                trueDemand > SimulationConfig.MIN_ENERGY_KWH ? volume / trueDemand : 0.0,
                bought > SimulationConfig.MIN_ENERGY_KWH ? buyerPayments / bought : 0.0,
                balance, penalties, rebates, corePaymentAdjustmentDistanceEUR, coreMaxViolationBeforeEUR,
                coreTestedConstraints, coreBindingConstraints,
                List.copyOf(bids), List.copyOf(types), settlements,
                localTradeOccurred, publishedClearingPrice, activeBuyBids, activeSellBids,
                localTradeOccurred ? unboundedClearingPrice : Double.NaN,
                localTradeOccurred ? allocation.trades().get(allocation.trades().size() - 1).sellerId() : null,
                localTradeOccurred ? allocation.trades().get(allocation.trades().size() - 1).buyerId() : null);
    }
}
