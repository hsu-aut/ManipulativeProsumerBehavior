package lem.data;

import lem.model.Participant;
import lem.model.ParticipantKind;
import lem.config.SimulationConfig;

import java.util.List;

/**
 * Configured portfolio of 33 households (composition {@link Composition}) with deterministic PV, heat-pump and
 * BESS ownership. Block order: prosumers P01... as PVHPB, PVHP, PVonly; consumers C01... as ConsHP, then ConsOnly.
 * Batteries exist only at PVHPB households.
 */
public final class CommunityFactory {
    private static final double ANNUAL_BASE_CONSUMPTION_KWH = 3000.0;
    private static final double BUYER_DISCOUNT_STEP_EUR_PER_KWH = 0.003;

    private CommunityFactory() { }

    public static List<Participant> community(Composition z) {
        java.util.ArrayList<Participant> result = new java.util.ArrayList<>();
        int prosumers = z.prosumerCount();
        int next = 1;
        for (int i = 0; i < z.pvhpb(); i++) addProsumer(result, next++, "PVHPB", true, true);
        for (int i = 0; i < z.pvhp(); i++) addProsumer(result, next++, "PVHP", true, false);
        for (int i = 0; i < z.pvOnly(); i++) addProsumer(result, next++, "PVonly", false, false);
        next = 1;
        for (int i = 0; i < z.consHp(); i++) addConsumer(result, next++, prosumers, "ConsHP", true, false);
        for (int i = 0; i < z.consOnly(); i++) addConsumer(result, next++, prosumers, "ConsOnly", false, false);
        return List.copyOf(result);
    }

    private static void addProsumer(List<Participant> result, int number, String resourceClass,
            boolean hasHeatPump, boolean hasBattery) {
        String id = String.format("P%02d", number);
        result.add(new Participant(id, number, ParticipantKind.PROSUMER, resourceClass,
                ANNUAL_BASE_CONSUMPTION_KWH, SimulationConfig.PROSUMER_NOMINAL_PV_POWER_KW,
                hasHeatPump, hasHeatPump ? SimulationConfig.HEAT_PUMP_ANNUAL_CONSUMPTION_KWH : 0.0,
                hasBattery, hasBattery ? SimulationConfig.BATTERY_CAPACITY_KWH : 0.0,
                buyerDiscount(number)));
    }

    private static void addConsumer(List<Participant> result, int number, int prosumers, String resourceClass,
            boolean hasHeatPump, boolean hasBattery) {
        String id = String.format("C%02d", number);
        int communityNumber = prosumers + number;
        result.add(new Participant(id, communityNumber, ParticipantKind.CONSUMER, resourceClass,
                ANNUAL_BASE_CONSUMPTION_KWH, 0.0, hasHeatPump,
                hasHeatPump ? SimulationConfig.HEAT_PUMP_ANNUAL_CONSUMPTION_KWH : 0.0,
                hasBattery, hasBattery ? SimulationConfig.BATTERY_CAPACITY_KWH : 0.0,
                buyerDiscount(communityNumber)));
    }

    private static double buyerDiscount(int communityNumber) {
        return (communityNumber % 6) * BUYER_DISCOUNT_STEP_EUR_PER_KWH;
    }
}
