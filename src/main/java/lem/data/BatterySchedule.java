package lem.data;

/** Deterministic behind-the-meter BESS dispatch for one participant and one season-week. */
public record BatterySchedule(
        double[] chargeKWh,
        double[] dischargeKWh,
        double[] lossesKWh,
        double[] socBefore,
        double[] socAfter) {

    public double chargeKWh(int slot) { return chargeKWh[slot]; }
    public double dischargeKWh(int slot) { return dischargeKWh[slot]; }
    public double lossesKWh(int slot) { return lossesKWh[slot]; }
    public double socBefore(int slot) { return socBefore[slot]; }
    public double socAfter(int slot) { return socAfter[slot]; }
}
