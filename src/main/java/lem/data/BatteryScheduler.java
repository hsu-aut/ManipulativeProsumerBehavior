package lem.data;

import lem.config.SimulationConfig;
import lem.model.Participant;
import lem.model.Season;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Physical BESS model used before bidding. */
public final class BatteryScheduler {
    private BatteryScheduler() { }

    public static Map<String, BatterySchedule> schedule(List<Participant> participants, Season season,
            BaseLoadProfile baseLoad, PvProfile pv, Map<String, double[]> heatPumpSchedule) {
        Map<String, BatterySchedule> result = new HashMap<>();
        for (Participant participant : participants) {
            result.put(participant.id(), participant.hasBattery()
                    ? dispatch(participant, season, baseLoad, pv, heatPumpSchedule.get(participant.id()))
                    : emptySchedule());
        }
        return result;
    }

    private static BatterySchedule dispatch(Participant participant, Season season, BaseLoadProfile baseLoad,
            PvProfile pv, double[] heatPumpLoad) {
        int slots = SimulationConfig.SLOTS_PER_WEEK;
        double[] charge = new double[slots];
        double[] discharge = new double[slots];
        double[] losses = new double[slots];
        double[] socBefore = new double[slots];
        double[] socAfter = new double[slots];
        double capacity = participant.batteryCapacityKWh();
        double soc = SimulationConfig.BATTERY_INITIAL_SOC;

        for (int slot = 0; slot < slots; slot++) {
            int slotWithinDay = slot % SimulationConfig.SLOTS_PER_DAY;
            double householdLoad = baseLoad.consumptionKWh(season.dateAtSlot(slot), slotWithinDay,
                    participant.annualBaseConsumptionKWh());
            double totalLoad = householdLoad + heatPumpLoad[slot];
            double generation = pv.generationEnergyKWh(slot, participant.pvNominalPowerKW());
            double rawNet = generation - totalLoad;
            socBefore[slot] = soc;
            Step step = step(soc, rawNet, capacity);
            charge[slot] = step.chargeKWh();
            discharge[slot] = step.dischargeKWh();
            losses[slot] = step.lossKWh();
            soc = step.socAfter();
            socAfter[slot] = soc;
        }
        return new BatterySchedule(charge, discharge, losses, socBefore, socAfter);
    }

    /** Result of the self-consumption rule in one slot. */
    public record Step(double chargeKWh, double dischargeKWh, double lossKWh, double socAfter) { }

    /**
     * Self-consumption rule for one slot: charge a surplus, discharge for a deficit, within power and SOC limits.
     * Used for the actual schedule and (forecast mode, variant b) with the forecast net value and the actual SOC.
     */
    public static Step step(double socBefore, double rawNet, double capacity) {
        double soc = socBefore;
        double charge = 0.0;
        double discharge = 0.0;
        double loss = 0.0;
        double maxChargeInput = SimulationConfig.BATTERY_MAX_CHARGE_POWER_KW * SimulationConfig.SLOT_HOURS;
        double maxDischargeOutput = SimulationConfig.BATTERY_MAX_DISCHARGE_POWER_KW * SimulationConfig.SLOT_HOURS;
        if (rawNet > SimulationConfig.MIN_ENERGY_KWH) {
            double remainingCapacity = Math.max(0.0, (SimulationConfig.BATTERY_SOC_MAX - soc) * capacity);
            double maxInputBySoc = remainingCapacity / SimulationConfig.BATTERY_CHARGE_EFFICIENCY;
            double input = min(rawNet, maxChargeInput, maxInputBySoc);
            charge = input;
            loss = input * (1.0 - SimulationConfig.BATTERY_CHARGE_EFFICIENCY);
            soc += input * SimulationConfig.BATTERY_CHARGE_EFFICIENCY / capacity;
        } else if (rawNet < -SimulationConfig.MIN_ENERGY_KWH) {
            double availableStored = Math.max(0.0, (soc - SimulationConfig.BATTERY_SOC_MIN) * capacity);
            double maxOutputBySoc = availableStored * SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY;
            double output = min(-rawNet, maxDischargeOutput, maxOutputBySoc);
            discharge = output;
            loss = output * (1.0 / SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY - 1.0);
            soc -= output / (SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY * capacity);
        }
        soc = Math.max(SimulationConfig.BATTERY_SOC_MIN, Math.min(SimulationConfig.BATTERY_SOC_MAX, soc));
        return new Step(charge, discharge, loss, soc);
    }

    private static BatterySchedule emptySchedule() {
        int slots = SimulationConfig.SLOTS_PER_WEEK;
        return new BatterySchedule(new double[slots], new double[slots], new double[slots], new double[slots], new double[slots]);
    }

    private static double min(double first, double second, double third) {
        return Math.min(first, Math.min(second, third));
    }
}
