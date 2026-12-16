package lem.metrics;

import lem.config.SimulationConfig;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.Participant;
import lem.model.ParticipantSettlement;
import lem.model.Season;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class DailyAggregator {
    private DailyAggregator() { }

    /**
     * @param forcedManipulators manipulators given by the call; they define {@code manipulators} only for
     *                           R8_MANIPULATOR and R8_OWN_LIMIT, MA_REFERENCE has none
     */
    public static DailyResult aggregate(Season season, ManipulationScenario scenario, MarketType market,
            List<IntervalResult> intervals, List<Participant> participants, Set<String> forcedManipulators) {
        Set<String> manipulators = scenario == ManipulationScenario.R8_MANIPULATOR
                || scenario == ManipulationScenario.R8_OWN_LIMIT
                ? Set.copyOf(forcedManipulators) : Set.of();
        double welfare = 0, utility = 0, volume = 0, submittedSupply = 0, submittedDemand = 0, demand = 0, hp = 0, pvGeneration = 0,
                totalConsumption = 0, selfConsumption = 0, selfSupply = 0, batteryCharge = 0,
                batteryDischarge = 0, batteryLoss = 0, socSum = 0, mainMarketImport = 0, mainMarketExport = 0,
                priceNumerator = 0, balance = 0, penalties = 0, rebates = 0, coreDistance = 0,
                coreMaxViolation = 0;
        int coreConstraints = 0, coreBindingConstraints = 0;
        Map<String, Double> utilities = new HashMap<>();
        for (IntervalResult interval : intervals) {
            welfare += interval.socialWelfareEUR(); utility += interval.participantUtilityEUR(); volume += interval.localVolumeKWh();
            submittedSupply += interval.submittedSupplyKWh();
            submittedDemand += interval.submittedDemandKWh();
            demand += interval.trueDemandKWh();
            hp += interval.heatPumpLoadKWh(); pvGeneration += interval.pvGenerationKWh();
            totalConsumption += interval.totalConsumptionKWh();
            selfConsumption += interval.selfConsumptionKWh();
            selfSupply += interval.selfSupplyKWh();
            batteryCharge += interval.batteryChargeKWh();
            batteryDischarge += interval.batteryDischargeKWh();
            batteryLoss += interval.batteryLossKWh();
            socSum += interval.meanBatterySoc();
            mainMarketImport += interval.mainMarketImportKWh();
            mainMarketExport += interval.mainMarketExportKWh();
            priceNumerator += interval.effectiveBuyerSettlementPriceEURPerKWh() * interval.localVolumeKWh();
            balance += interval.operatorBalanceEUR(); penalties += interval.penaltiesEUR(); rebates += interval.penaltyRebatesEUR();
            coreDistance += interval.corePaymentAdjustmentDistanceEUR();
            coreMaxViolation = Math.max(coreMaxViolation, interval.coreMaxViolationBeforeEUR());
            coreConstraints += interval.coreTestedConstraints();
            coreBindingConstraints += interval.coreBindingConstraints();
            for (ParticipantSettlement settlement : interval.settlements()) utilities.merge(settlement.participantId(), settlement.utilityEUR(), Double::sum);
        }
        double honest = 0.0, manipulator = 0.0;
        for (Participant participant : participants) {
            double value = utilities.getOrDefault(participant.id(), 0.0);
            if (manipulators.contains(participant.id())) manipulator += value;
            else honest += value;
        }
        List<Double> values = new ArrayList<>(utilities.values());
        values.sort(Comparator.naturalOrder());
        double min = values.isEmpty() ? 0.0 : values.get(0);
        double median = values.isEmpty() ? 0.0 : values.get(values.size() / 2);
        double batteryCapacity = participants.stream().mapToDouble(Participant::batteryCapacityKWh).sum();
        double meanSoc = intervals.isEmpty() ? 0.0 : socSum / intervals.size();
        double endSoc = intervals.isEmpty() ? 0.0 : intervals.get(intervals.size() - 1).meanBatterySoc();
        double localPvUse = selfConsumption + volume;
        double localConsumptionSupply = selfSupply + volume;
        double externalExchange = mainMarketImport + mainMarketExport;
        double submittedTransactions = submittedSupply + submittedDemand;
        return new DailyResult(season, scenario, market, welfare, utility, honest, manipulator,
                submittedTransactions > SimulationConfig.MIN_ENERGY_KWH ? 2.0 * volume / submittedTransactions : 0.0,
                submittedSupply > SimulationConfig.MIN_ENERGY_KWH ? volume / submittedSupply : 0.0,
                submittedDemand > SimulationConfig.MIN_ENERGY_KWH ? volume / submittedDemand : 0.0,
                demand > SimulationConfig.MIN_ENERGY_KWH ? volume / demand : 0.0, volume, hp, pvGeneration,
                totalConsumption, selfConsumption, selfSupply,
                pvGeneration > SimulationConfig.MIN_ENERGY_KWH ? selfConsumption / pvGeneration : 0.0,
                totalConsumption > SimulationConfig.MIN_ENERGY_KWH ? selfSupply / totalConsumption : 0.0,
                pvGeneration > SimulationConfig.MIN_ENERGY_KWH ? Math.min(localPvUse, pvGeneration) / pvGeneration : 0.0,
                totalConsumption > SimulationConfig.MIN_ENERGY_KWH ? Math.min(localConsumptionSupply, totalConsumption) / totalConsumption : 0.0,
                batteryCharge, batteryDischarge, batteryLoss,
                batteryCapacity > SimulationConfig.MIN_ENERGY_KWH ? batteryDischarge / batteryCapacity : 0.0,
                meanSoc, endSoc,
                mainMarketImport, mainMarketExport,
                volume + externalExchange > SimulationConfig.MIN_ENERGY_KWH ? volume / (volume + externalExchange) : 0.0,
                volume > SimulationConfig.MIN_ENERGY_KWH ? priceNumerator / volume : 0.0,
                balance, penalties, rebates, coreDistance, coreMaxViolation, coreConstraints, coreBindingConstraints,
                min, median, List.copyOf(intervals), manipulators);
    }

    public static Map<String, Double> participantUtilities(DailyResult result) {
        Map<String, Double> values = new HashMap<>();
        for (IntervalResult interval : result.intervals()) for (ParticipantSettlement settlement : interval.settlements()) {
            values.merge(settlement.participantId(), settlement.utilityEUR(), Double::sum);
        }
        return values;
    }
}
