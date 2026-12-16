package lem.model;

import java.util.List;

public record IntervalResult(
        Season season, ManipulationScenario scenario, MarketType marketType, int slot, String time,
        double localVolumeKWh, double submittedSupplyKWh, double submittedDemandKWh, double trueSupplyKWh,
        double trueDemandKWh, double heatPumpLoadKWh, double pvGenerationKWh, double totalConsumptionKWh,
        double selfConsumptionKWh, double selfSupplyKWh, double batteryChargeKWh, double batteryDischargeKWh,
        double batteryLossKWh, double meanBatterySoc, double mainMarketImportKWh, double mainMarketExportKWh,
        double socialWelfareEUR, double participantUtilityEUR, double matchRate,
        double sellerSideMatchRate, double buyerSideMatchRate, double lemQuota,
        double effectiveBuyerSettlementPriceEURPerKWh, double operatorBalanceEUR, double penaltiesEUR,
        double penaltyRebatesEUR, double corePaymentAdjustmentDistanceEUR, double coreMaxViolationBeforeEUR,
        int coreTestedConstraints, int coreBindingConstraints,
        List<Bid> bids, List<TrueType> trueTypes, List<ParticipantSettlement> settlements,
        boolean localTradeOccurred, double clearingPriceEURPerKWh, int activeBuyBidCount, int activeSellBidCount,
        double unboundedClearingPriceEURPerKWh, String lastPairSellerId, String lastPairBuyerId) {

    /**
     * {@code lastPairSellerId} and {@code lastPairBuyerId} are the households of the last booked trade of the
     * allocation (the pair whose prices give the unbounded clearing price); null without local trade.
     *
     * <p>Whether the corridor (ClearingRules.STANDARD, bounds the submitted prices before the merit order) changed
     * the clearing price in this slot.
     * {@code unboundedClearingPriceEURPerKWh} is the midpoint of the unbounded (as reported) prices of the same last
     * pair (NaN without local trade); it is not part of the CSV outputs, so the golden-master files are unaffected.
     */
    public boolean clearingPriceBounded() {
        return localTradeOccurred && Double.compare(clearingPriceEURPerKWh, unboundedClearingPriceEURPerKWh) != 0;
    }
}
