package lem.strategy.r8;

import lem.config.SimulationConfig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Parameters of the manipulating prosumers in R8 (a group of one or more, all with the
 * same values). Checked in the constructor, so an invalid combination never reaches a run.
 *
 * @param households  ids of the manipulators, e.g. [P11] or [P02, P06, P14]: not empty, no duplicates; stored
 *                    unmodifiable and sorted by number
 * @param behavior    NEVER (bids like MA), ALWAYS (always at its limit), ADAPTIVE (step rule)
 * @param fixedLimit  true: limits are the fixed values below; false: only the household's own limits shifted by x
 * @param sellLimit   fixed seller limit in EUR/kWh (default 0.077)
 * @param buyLimit    fixed buyer limit in EUR/kWh (default 0.36)
 * @param x           share by which the own limit may be shifted, in [0, 1] (default 0)
 * @param step        price step of the ADAPTIVE rule and of the depth {@code moving} / {@code price_before} in
 *                    EUR/kWh, above 0 (default 0.001)
 * @param trigger     TRIGGER: the rule that decides in which slots the bid goes beyond the own limit;
 *                    set exactly with TRIGGER, otherwise null
 * @param triggerDepth TRIGGER: how far beyond the own limit; set exactly with TRIGGER, otherwise null
 * @param buyTrigger  TRIGGER ({@code --trigger-buy}): own rule for the buyer role; null without the
 *                    switch (then {@code trigger} decides for both roles); only allowed with TRIGGER
 * @param priceCondition TRIGGER ({@code --price-condition}): price condition with a margin per role that
 *                    decides instead of {@code trigger}; null without the switch; then {@code trigger} and
 *                    {@code buyTrigger} are null and {@code triggerDepth} is set
 */
public record ManipulatorParams(List<String> households, Behavior behavior, boolean fixedLimit, double sellLimit,
        double buyLimit, double x, double step, TriggerRule trigger, TriggerDepth triggerDepth,
        TriggerRule buyTrigger, PriceCondition priceCondition) {

    public static final boolean DEFAULT_FIXED_LIMIT = true;
    public static final double DEFAULT_SELL_LIMIT = 0.077;
    public static final double DEFAULT_BUY_LIMIT = SimulationConfig.GRID_BUY_PRICE;
    /** Highest buyer limit U the constructor accepts: 2 x GRID_BUY_PRICE. */
    public static final double MAX_BUY_LIMIT = 2.0 * SimulationConfig.GRID_BUY_PRICE;
    public static final double DEFAULT_X = 0.0;
    public static final double DEFAULT_STEP = 0.001;

    /** Bidding behavior of the manipulator. */
    public enum Behavior {
        NEVER, ALWAYS, ADAPTIVE, TRIGGER;

        public static Behavior fromToken(String token) {
            return switch (token.trim().toUpperCase(java.util.Locale.ROOT)) {
                case "NEVER" -> NEVER;
                case "ALWAYS" -> ALWAYS;
                case "ADAPTIVE" -> ADAPTIVE;
                case "TRIGGER" -> TRIGGER;
                default -> throw new IllegalArgumentException(
                        "Unknown behavior (available: never, always, adaptive, trigger): " + token);
            };
        }
    }

    public ManipulatorParams {
        Objects.requireNonNull(households, "households");
        Objects.requireNonNull(behavior, "behavior");
        if (households.isEmpty()) throw new IllegalArgumentException("The manipulator needs a household id.");
        for (String id : households) {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Empty household id in --manipulator.");
        }
        if (new HashSet<>(households).size() != households.size()) {
            throw new IllegalArgumentException("Duplicate household in --manipulator: " + households);
        }
        List<String> sorted = new ArrayList<>(households);
        // Manipulators are prosumers P01-P28 only: the text order of the ids equals the number order.
        sorted.sort(Comparator.naturalOrder());
        households = List.copyOf(sorted);
        if (!(x >= 0.0 && x <= 1.0)) throw new IllegalArgumentException("x must lie in [0, 1]; found " + x);
        if (!(step > 0.0)) throw new IllegalArgumentException("The step must be above 0; found " + step);
        // Wide range (with --clearing-price unbounded); Main checks the narrow range (0; 0.36] without it.
        if (!(sellLimit >= 0.0 && sellLimit <= SimulationConfig.GRID_BUY_PRICE)) {
            throw new IllegalArgumentException("--limit-sell must lie in [0; 0.36]; found " + sellLimit);
        }
        if (!(buyLimit > 0.0 && buyLimit <= MAX_BUY_LIMIT)) {
            throw new IllegalArgumentException("--limit-buy must lie in (0; 0.72]; found " + buyLimit);
        }
        if (behavior == Behavior.TRIGGER && ((trigger == null) == (priceCondition == null) || triggerDepth == null)) {
            throw new IllegalArgumentException(
                    "--behavior trigger needs exactly one of --trigger \"<rule>\" and --price-condition (and a depth).");
        }
        if (behavior != Behavior.TRIGGER && (trigger != null || triggerDepth != null)) {
            throw new IllegalArgumentException("--trigger and --depth belong only to --behavior trigger.");
        }
        if (behavior != Behavior.TRIGGER && buyTrigger != null) {
            throw new IllegalArgumentException("--trigger-buy belongs only to --behavior trigger.");
        }
        if (behavior != Behavior.TRIGGER && priceCondition != null) {
            throw new IllegalArgumentException("--price-condition belongs only to --behavior trigger.");
        }
        if (priceCondition != null && buyTrigger != null) {
            throw new IllegalArgumentException("--price-condition excludes --trigger-buy.");
        }
    }

    /**
     * Reference bid of same households and step, ALWAYS, fixed limit off, x = 0 (each bids exactly its own
     * limit).
     */
    public ManipulatorParams asOwnLimit() {
        return new ManipulatorParams(households, Behavior.ALWAYS, false, sellLimit, buyLimit, 0.0, step, null, null,
                null, null);
    }

    /** Standard values of all options except households and behavior (not for TRIGGER: see {@link #defaultsTrigger}). */
    public static ManipulatorParams defaults(List<String> households, Behavior behavior) {
        return new ManipulatorParams(households, behavior, DEFAULT_FIXED_LIMIT, DEFAULT_SELL_LIMIT, DEFAULT_BUY_LIMIT,
                DEFAULT_X, DEFAULT_STEP, null, null, null, null);
    }

    /** Standard values with the behavior TRIGGER, the given rule and depth. */
    public static ManipulatorParams defaultsTrigger(List<String> households, TriggerRule trigger, TriggerDepth depth) {
        return new ManipulatorParams(households, Behavior.TRIGGER, DEFAULT_FIXED_LIMIT, DEFAULT_SELL_LIMIT,
                DEFAULT_BUY_LIMIT, DEFAULT_X, DEFAULT_STEP, trigger, depth, null, null);
    }
}
