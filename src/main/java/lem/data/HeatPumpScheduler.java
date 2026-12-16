package lem.data;

import lem.config.SimulationConfig;
import lem.model.Participant;
import lem.model.Season;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Common coordinated heat-pump schedule shared by both market designs. */
public final class HeatPumpScheduler {
    private HeatPumpScheduler() { }

    public static Map<String, double[]> schedule(List<Participant> participants, Season season, BaseLoadProfile baseLoad,
            PvProfile pv, HeatPumpProfile heatPump) {
        Map<String, double[]> baseline = baseline(participants, pv, heatPump);
        double[] signal = localSurplusSignal(participants, season, baseLoad, pv);
        Map<String, double[]> result = new HashMap<>();
        for (Participant participant : participants) result.put(participant.id(), shift(baseline.get(participant.id()), signal));
        return result;
    }

    private static Map<String, double[]> baseline(List<Participant> participants, PvProfile pv, HeatPumpProfile heatPump) {
        Map<String, double[]> result = new HashMap<>();
        for (Participant p : participants) {
            double[] profile = new double[SimulationConfig.SLOTS_PER_WEEK];
            if (p.hasHeatPump()) for (int slot = 0; slot < profile.length; slot++) {
                int temperatureC = (int) Math.round(pv.outdoorTemperatureC(slot));
                profile[slot] = heatPump.loadKWh(temperatureC, slot % SimulationConfig.SLOTS_PER_DAY,
                        p.heatPumpAnnualConsumptionKWh());
            }
            result.put(p.id(), profile);
        }
        return result;
    }

    private static double[] localSurplusSignal(List<Participant> participants, Season season, BaseLoadProfile baseLoad, PvProfile pv) {
        double[] result = new double[SimulationConfig.SLOTS_PER_WEEK];
        for (int slot = 0; slot < result.length; slot++) for (Participant p : participants) {
            result[slot] += pv.generationEnergyKWh(slot, p.pvNominalPowerKW())
                    - baseLoad.consumptionKWh(season.dateAtSlot(slot), slot % SimulationConfig.SLOTS_PER_DAY,
                    p.annualBaseConsumptionKWh());
        }
        return result;
    }

    static double[] shift(double[] profile, double[] signal) {
        double[] scheduled = new double[profile.length];
        double[] capacity = new double[profile.length];
        for (int slot = 0; slot < profile.length; slot++) {
            scheduled[slot] = profile[slot] * (1.0 - SimulationConfig.HEAT_PUMP_FLEX_SHARE);
            capacity[slot] = profile[slot] * (1.0 + SimulationConfig.HEAT_PUMP_FLEX_SHARE) - scheduled[slot];
        }
        for (int source = 0; source < profile.length; source++) {
            int sourceSlot = source;
            double remaining = profile[source] * SimulationConfig.HEAT_PUMP_FLEX_SHARE;
            List<Integer> candidates = nearbySlots(source);
            candidates.sort(Comparator.comparingDouble((Integer slot) -> signal[slot]).reversed().thenComparingInt(slot -> Math.abs(slot - sourceSlot)));
            for (int target : candidates) {
                double moved = Math.min(remaining, Math.max(0.0, capacity[target]));
                scheduled[target] += moved;
                capacity[target] -= moved;
                remaining -= moved;
                if (remaining <= SimulationConfig.MIN_ENERGY_KWH) break;
            }
            if (remaining > SimulationConfig.MIN_ENERGY_KWH) scheduled[source] += remaining;
        }
        return scheduled;
    }

    private static List<Integer> nearbySlots(int source) {
        List<Integer> slots = new ArrayList<>();
        int first = Math.max(0, source - SimulationConfig.HEAT_PUMP_FLEX_WINDOW_SLOTS);
        int last = Math.min(SimulationConfig.SLOTS_PER_WEEK - 1, source + SimulationConfig.HEAT_PUMP_FLEX_WINDOW_SLOTS);
        for (int slot = first; slot <= last; slot++) slots.add(slot);
        return slots;
    }
}
