package lem.model;

import java.util.List;
import java.util.Set;

public record DailyResult(
        Season season, ManipulationScenario scenario, MarketType marketType, double socialWelfareEUR,
        double participantUtilityEUR, double honestUtilityEUR, double manipulatorUtilityEUR, double matchRate,
        double sellerSideMatchRate, double buyerSideMatchRate, double lemQuota, double lemVolumeKWh,
        double heatPumpLoadKWh, double pvGenerationKWh,
        double totalConsumptionKWh, double selfConsumptionKWh, double selfSupplyKWh, double selfConsumptionRate,
        double autarkyDegree, double localPvUtilizationRate, double localConsumptionCoverageRate,
        double batteryChargeKWh, double batteryDischargeKWh, double batteryLossKWh, double batteryCycles,
        double meanBatterySoc, double endMeanBatterySoc, double mainMarketImportKWh, double mainMarketExportKWh,
        double localTradeShare, double effectiveBuyerSettlementPriceEURPerKWh,
        double operatorBalanceEUR, double penaltiesEUR, double penaltyRebatesEUR,
        double corePaymentAdjustmentDistanceEUR, double coreMaxViolationBeforeEUR,
        int coreTestedConstraints, int coreBindingConstraints,
        double minimumParticipantUtilityEUR, double medianParticipantUtilityEUR, List<IntervalResult> intervals,
        Set<String> manipulators) {
    /** @param manipulators ids of the manipulating participants of this run (R8: the household given by the call) */
    public DailyResult {
        manipulators = Set.copyOf(manipulators);
    }
}
