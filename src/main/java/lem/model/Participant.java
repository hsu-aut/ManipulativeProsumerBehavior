package lem.model;

/**
 * A fixed household portfolio. Consumers have zero PV capacity by definition. {@code number} is the community
 * number set by the factory (P i = i, C j = number of prosumers + j); it drives random series, lots and EEG group.
 */
public record Participant(
        String id,
        int number,
        ParticipantKind kind,
        String resourceClass,
        double annualBaseConsumptionKWh,
        double pvNominalPowerKW,
        boolean hasHeatPump,
        double heatPumpAnnualConsumptionKWh,
        boolean hasBattery,
        double batteryCapacityKWh,
        double buyerValueDiscount) {

    public boolean isProsumer() {
        return kind == ParticipantKind.PROSUMER;
    }
}
