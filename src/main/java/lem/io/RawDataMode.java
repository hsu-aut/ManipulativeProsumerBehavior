package lem.io;

/** {@code --raw-data off|manipulator|all}, which bids go to {@code single_bids.csv}. */
public enum RawDataMode {
    OFF("off"), MANIPULATOR("manipulator"), ALL("all");

    private final String token;

    RawDataMode(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    public static RawDataMode fromToken(String raw) {
        for (RawDataMode mode : values()) if (mode.token.equalsIgnoreCase(raw.trim())) return mode;
        throw new IllegalArgumentException("Unknown mode for --raw-data (available: off, manipulator, all): " + raw);
    }
}
