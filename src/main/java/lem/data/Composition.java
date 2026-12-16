package lem.data;

import java.util.Locale;

/**
 * Household composition of the community: number of households per resource class.
 * Z0 is the composition used so far; Z1-Z4 shift the mix of batteries, heat pumps and consumers.
 */
public enum Composition {
    Z0(10, 6, 6, 8, 3),
    Z1(7, 5, 4, 12, 5),
    Z2(5, 3, 3, 16, 6),
    Z3(13, 8, 7, 4, 1),
    Z4(2, 2, 1, 20, 8);

    private final int pvhpb;
    private final int pvhp;
    private final int pvOnly;
    private final int consHp;
    private final int consOnly;

    Composition(int pvhpb, int pvhp, int pvOnly, int consHp, int consOnly) {
        this.pvhpb = pvhpb;
        this.pvhp = pvhp;
        this.pvOnly = pvOnly;
        this.consHp = consHp;
        this.consOnly = consOnly;
    }

    /** Households of class {@code PVHPB} (PV, heat pump, battery). */
    public int pvhpb() { return pvhpb; }

    /** Households of class {@code PVHP}. */
    public int pvhp() { return pvhp; }

    /** Households of class {@code PVonly}. */
    public int pvOnly() { return pvOnly; }

    /** Households of class {@code ConsHP}. */
    public int consHp() { return consHp; }

    /** Households of class {@code ConsOnly}. */
    public int consOnly() { return consOnly; }

    public int prosumerCount() { return pvhpb + pvhp + pvOnly; }

    public int consumerCount() { return consHp + consOnly; }

    public int total() { return prosumerCount() + consumerCount(); }

    /** Households with a heat pump: classes PVHPB, PVHP and ConsHP. */
    public int heatPumpCount() { return pvhpb + pvhp + consHp; }

    /** Households with a battery: class PVHPB. */
    public int batteryCount() { return pvhpb; }

    /** Number of households of a resource class; 0 for an unknown class. */
    public int count(String resourceClass) {
        return switch (resourceClass) {
            case "PVHPB" -> pvhpb;
            case "PVHP" -> pvhp;
            case "PVonly" -> pvOnly;
            case "ConsHP" -> consHp;
            case "ConsOnly" -> consOnly;
            default -> 0;
        };
    }

    /** Lower-case name as used by {@code --composition} and in run.json: z0 ... z4. */
    public String cliName() { return name().toLowerCase(Locale.ROOT); }

    public static Composition parse(String text) {
        for (Composition z : values()) if (z.cliName().equals(text.trim().toLowerCase(Locale.ROOT))) return z;
        throw new IllegalArgumentException("--composition must be z0, z1, z2, z3 or z4; found " + text);
    }
}
