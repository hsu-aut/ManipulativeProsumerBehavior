package lem.data;

import lem.config.SimulationConfig;
import lem.model.Participant;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class TypeFactory {
    private final BaseLoadProfile baseLoad;
    private final PvProfile pv;
    private final Season season;
    private final Map<String, double[]> heatPumpSchedule;
    private final Map<String, BatterySchedule> batterySchedule;
    private final TruePriceModel truePrices;

    public TypeFactory(BaseLoadProfile baseLoad, PvProfile pv, Season season, Map<String, double[]> heatPumpSchedule,
            Map<String, BatterySchedule> batterySchedule, TruePriceModel truePrices) {
        this.baseLoad = baseLoad;
        this.pv = pv;
        this.season = season;
        this.heatPumpSchedule = heatPumpSchedule;
        this.batterySchedule = batterySchedule;
        this.truePrices = java.util.Objects.requireNonNull(truePrices, "truePrices");
    }

    public List<TrueType> createTypes(List<Participant> participants, int slot) {
        List<TrueType> result = new ArrayList<>();
        int slotWithinDay = slot % SimulationConfig.SLOTS_PER_DAY;
        for (Participant participant : participants) {
            double householdLoad = baseLoad.consumptionKWh(season.dateAtSlot(slot), slotWithinDay,
                    participant.annualBaseConsumptionKWh());
            double heatPumpLoad = heatPumpSchedule.get(participant.id())[slot];
            double totalLoad = householdLoad + heatPumpLoad;
            double generation = pv.generationEnergyKWh(slot, participant.pvNominalPowerKW());
            double rawNet = generation - totalLoad;
            double directSelfConsumption = Math.min(generation, totalLoad);
            BatterySchedule battery = batterySchedule.get(participant.id());
            double charge = battery == null ? 0.0 : battery.chargeKWh(slot);
            double discharge = battery == null ? 0.0 : battery.dischargeKWh(slot);
            double loss = battery == null ? 0.0 : battery.lossesKWh(slot);
            double socBefore = battery == null ? 0.0 : battery.socBefore(slot);
            double socAfter = battery == null ? 0.0 : battery.socAfter(slot);
            double net = rawNet - charge + discharge;
            Role role = net > SimulationConfig.MIN_ENERGY_KWH ? Role.SELL
                    : net < -SimulationConfig.MIN_ENERGY_KWH ? Role.BUY : Role.INACTIVE;
            double quantity = role == Role.SELL ? net : role == Role.BUY ? -net : 0.0;
            result.add(new TrueType(participant, slot, generation, householdLoad, heatPumpLoad, totalLoad,
                    rawNet, directSelfConsumption, charge, discharge, loss, socBefore, socAfter, net, role, quantity,
                    truePrices.sellerCost(participant), truePrices.buyerValue(participant)));
        }
        return result;
    }
}
