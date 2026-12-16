package lem.model;

/** Physical type used only for simulation evaluation and availability verification. */
public record TrueType(
        Participant participant,
        int slot,
        double generationKWh,
        double baseLoadKWh,
        double heatPumpLoadKWh,
        double totalLoadKWh,
        double rawNetKWh,
        double directSelfConsumptionKWh,
        double batteryChargeKWh,
        double batteryDischargeKWh,
        double batteryLossKWh,
        double batterySocBefore,
        double batterySocAfter,
        double netKWh,
        Role role,
        double quantityKWh,
        double sellerOpportunityCost,
        double buyerWillingnessToPay) {
}
