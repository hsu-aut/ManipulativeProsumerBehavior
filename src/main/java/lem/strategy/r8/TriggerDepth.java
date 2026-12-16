package lem.strategy.r8;

import java.util.Locale;
import java.util.Objects;

/**
 * Depth of the TRIGGER behavior: how far beyond the own limit the bid goes when the rule is true.
 * Parsed from {@code --depth limit|fixed:<EUR/kWh>|price_before|moving}.
 *
 * @param kind   the version
 * @param amount distance d of {@code fixed}, above 0; 0 for the other versions
 * @param text   the token as written (normalized), for run.json and the CSV column {@code depth}
 */
public record TriggerDepth(Kind kind, double amount, String text) {

    /** The four versions of the depth. */
    public enum Kind {
        /** L or U. */
        LIMIT,
        /** f - d or w + d, bounded by L or U. */
        FIXED,
        /** Clearing price in t-1 minus (plus) the step, bounded by L or U; only as far as needed. */
        PRICE_BEFORE,
        /** The step rule of ADAPTIVE with the own limit in place of the MA price. */
        MOVING
    }

    public static final TriggerDepth LIMIT = new TriggerDepth(Kind.LIMIT, 0.0, "limit");

    public TriggerDepth {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        if (kind == Kind.FIXED && !(amount > 0.0 && Double.isFinite(amount))) {
            throw new IllegalArgumentException("--depth fixed:<d> needs d above 0; found " + amount);
        }
    }

    public static TriggerDepth parse(String raw) {
        String token = raw.trim().toLowerCase(Locale.ROOT);
        switch (token) {
            case "limit":
                return LIMIT;
            case "price_before":
                return new TriggerDepth(Kind.PRICE_BEFORE, 0.0, token);
            case "moving":
                return new TriggerDepth(Kind.MOVING, 0.0, token);
            default:
                break;
        }
        if (token.startsWith("fixed:")) {
            double d;
            try {
                d = Double.parseDouble(token.substring("fixed:".length()));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid value for --depth fixed:<d>: " + raw);
            }
            return new TriggerDepth(Kind.FIXED, d, token);
        }
        throw new IllegalArgumentException("Unknown depth for --depth (available: limit, fixed:<EUR/kWh>, price_before, "
                + "moving): " + raw);
    }
}
