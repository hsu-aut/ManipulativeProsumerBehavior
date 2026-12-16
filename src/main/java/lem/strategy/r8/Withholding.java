package lem.strategy.r8;

import lem.model.Role;

/**
 * Quantity withholding of the R8 manipulator: in the given role the reported quantity is
 * {@code q * (1 - share)}. {@code share} lies in [0; 1], {@code role} is SELL or BUY. {@link #NONE} (role null, share 0)
 * means no withholding; it is the only legal value with a null role. Not part of {@link ManipulatorParams}, so the
 * reference bid "own limit" can never withhold.
 */
public record Withholding(double share, Role role) {
    /** No withholding: the reported quantity is the true quantity in every role. */
    public static final Withholding NONE = new Withholding(0.0, null);

    public Withholding {
        if (role == null) {
            if (share != 0.0) throw new IllegalArgumentException("Withholding without a role must have share 0.");
        } else {
            if (role != Role.SELL && role != Role.BUY) {
                throw new IllegalArgumentException("Withholding role must be SELL or BUY; found " + role);
            }
            if (!(share >= 0.0 && share <= 1.0)) {
                throw new IllegalArgumentException("Withholding share must lie in [0, 1]; found " + share);
            }
        }
    }

    /** True unless this is {@link #NONE}. */
    public boolean active() {
        return role != null;
    }

    /** Token of the role in the call, run.json and the CSV files: {@code sell} or {@code buy}. */
    public String roleToken() {
        if (role == null) throw new IllegalStateException("No withholding, no role.");
        return role == Role.SELL ? "sell" : "buy";
    }
}
