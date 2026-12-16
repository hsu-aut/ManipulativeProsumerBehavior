package lem.forecast;

import lem.config.SimulationConfig;
import lem.data.BatteryScheduler;
import lem.model.Participant;
import lem.model.Role;
import lem.model.TrueType;

import java.util.ArrayList;
import java.util.List;

/**
 * Forecast types: what a household expects shortly before the slot and bids on. PV and household load carry the
 * relative forecast error; the heat-pump load is controlled and known (no error). Battery, variant (b): the same
 * self-consumption rule applied to the forecast net value with the actual SOC before the slot. The actual types
 * (physics, settlement) stay unchanged.
 */
public final class ForecastTypes {
    private ForecastTypes() { }

    public static List<TrueType> of(List<TrueType> actualTypes, ForecastErrors errors) {
        List<TrueType> result = new ArrayList<>(actualTypes.size());
        for (TrueType actual : actualTypes) result.add(of(actual, errors));
        return result;
    }

    private static TrueType of(TrueType actual, ForecastErrors errors) {
        Participant participant = actual.participant();
        int number = participant.number();
        int slot = actual.slot();
        double maxGeneration = participant.pvNominalPowerKW() * SimulationConfig.SLOT_HOURS; // 1 kW/kWp
        double generation = Math.min(maxGeneration,
                Math.max(0.0, actual.generationKWh() * (1.0 + errors.pvError(number, slot))));
        double householdLoad = Math.max(0.0, actual.baseLoadKWh() * (1.0 + errors.loadError(number, slot)));
        double heatPumpLoad = actual.heatPumpLoadKWh();
        double totalLoad = householdLoad + heatPumpLoad;
        double rawNet = generation - totalLoad;
        double directSelfConsumption = Math.min(generation, totalLoad);
        double charge = 0.0;
        double discharge = 0.0;
        double loss = 0.0;
        double socAfter = actual.batterySocAfter();
        if (participant.hasBattery()) {
            BatteryScheduler.Step step = BatteryScheduler.step(actual.batterySocBefore(), rawNet,
                    participant.batteryCapacityKWh());
            charge = step.chargeKWh();
            discharge = step.dischargeKWh();
            loss = step.lossKWh();
            socAfter = step.socAfter();
        }
        double net = rawNet - charge + discharge;
        Role role = net > SimulationConfig.MIN_ENERGY_KWH ? Role.SELL
                : net < -SimulationConfig.MIN_ENERGY_KWH ? Role.BUY : Role.INACTIVE;
        double quantity = role == Role.SELL ? net : role == Role.BUY ? -net : 0.0;
        return new TrueType(participant, slot, generation, householdLoad, heatPumpLoad, totalLoad, rawNet,
                directSelfConsumption, charge, discharge, loss, actual.batterySocBefore(), socAfter, net, role, quantity,
                actual.sellerOpportunityCost(), actual.buyerWillingnessToPay());
    }
}
