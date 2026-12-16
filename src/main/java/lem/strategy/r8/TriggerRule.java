package lem.strategy.r8;

import lem.config.SimulationConfig;
import lem.model.Role;
import lem.model.TrueType;
import lem.observation.AgentObservation;
import lem.observation.FillStatus;
import lem.observation.OwnSlotOutcome;
import lem.observation.PublicSlotOutcome;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.regex.Pattern;

/**
 * Trigger rule of the behavior TRIGGER: decides per own active slot whether the bid goes beyond
 * the own limit (rule true, by the {@link TriggerDepth}) or stays at the own limit f / w (rule false).
 *
 * <p>A rule is one condition {@code signal:from-to} (true for from <= value < to) or two conditions joined by
 * {@code +} (both true) or {@code /} (the first decides if its signal is known, otherwise the second). A signal that is
 * unknown (no trade, no previous day, too little own history) makes its condition false (A2). Signals read only the
 * {@link AgentObservation}, and only the slots named in L4 (t-1, t-96, and slots up to t-2 for the actual quantity, I9).
 *
 * @param text       the rule as written (whitespace removed, lower case), for run.json and the CSV column
 * @param combine    how the conditions are joined
 * @param conditions one or two conditions
 */
public record TriggerRule(String text, Combine combine, List<Condition> conditions) {

    /** How two conditions are joined. */
    public enum Combine { SINGLE, AND, FIRST }

    /** Mean absolute quantity error over this many own slots (A4). */
    static final int ERROR_SLOTS = 8;
    /** Slots t-1 is not yet metered when the bid for t is placed: actual quantities are used up to t-LAG only (A7). */
    static final int ACTUAL_LAG = 2;
    /** Slots per day for {@code price_previous_day}. */
    static final int DAY = SimulationConfig.SLOTS_PER_DAY;

    /** The signals of L4. */
    public enum Signal {
        HOUR("hour"), FORECAST("forecast"), ROLE("role"), PRICE_BEFORE("price_before"), PRICE_PREVIOUS_DAY("price_previous_day"),
        LAST_SERVED("last_served"), OWN_ERROR("own_error"), BIDS_BEFORE("bids_before");

        private final String token;

        Signal(String token) {
            this.token = token;
        }

        static Signal fromToken(String token) {
            for (Signal signal : values()) if (signal.token.equals(token)) return signal;
            StringBuilder names = new StringBuilder();
            for (Signal signal : values()) names.append(names.length() == 0 ? "" : ", ").append(signal.token);
            throw new IllegalArgumentException("Unknown signal for --trigger (available: " + names + "): " + token);
        }

        /** Value of the signal for the current slot of the observation; empty if unknown. */
        public OptionalDouble value(AgentObservation observation) {
            TrueType type = observation.ownType();
            int slot = type.slot();
            switch (this) {
                case HOUR:
                    return OptionalDouble.of((slot % DAY) / (DAY / 24));
                case FORECAST:
                    return OptionalDouble.of(type.quantityKWh());
                case ROLE:
                    return OptionalDouble.of(type.role() == Role.SELL ? 1.0 : 0.0);
                case PRICE_BEFORE:
                    return priceAt(observation, slot - 1);
                case PRICE_PREVIOUS_DAY:
                    return priceAt(observation, slot - DAY);
                case LAST_SERVED: {
                    OwnSlotOutcome last = ManipulatorRule.reference(observation, type.role());
                    return last == null ? OptionalDouble.empty()
                            : OptionalDouble.of(last.fillStatus() == FillStatus.FULL ? 1.0 : 0.0);
                }
                case OWN_ERROR:
                    return meanError(observation, type.role(), slot);
                case BIDS_BEFORE: {
                    PublicSlotOutcome before = publicAt(observation, slot - 1);
                    if (before == null || before.activeBuyBidCount() == 0) return OptionalDouble.empty();
                    return OptionalDouble.of((double) before.activeSellBidCount() / before.activeBuyBidCount());
                }
                default:
                    throw new IllegalStateException("Signal " + this);
            }
        }
    }

    /** One condition: {@code from <= value(signal) < to}. */
    public record Condition(Signal signal, double from, double to) {
        public Condition {
            Objects.requireNonNull(signal, "signal");
            if (!(Double.isFinite(from) && Double.isFinite(to) && from < to)) {
                throw new IllegalArgumentException("Condition " + signal.token + ": from must be below to; found "
                        + from + "-" + to);
            }
        }

        /** TRUE / FALSE; null if the signal is unknown. */
        Boolean evaluate(AgentObservation observation) {
            OptionalDouble value = signal.value(observation);
            if (value.isEmpty()) return null;
            return value.getAsDouble() >= from && value.getAsDouble() < to;
        }
    }

    public TriggerRule {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(combine, "combine");
        conditions = List.copyOf(conditions);
        if (conditions.size() != (combine == Combine.SINGLE ? 1 : 2)) {
            throw new IllegalArgumentException("A rule has one condition or two joined by + or /; found "
                    + conditions.size() + " for " + combine);
        }
    }

    /** Parses the value of {@code --trigger}; rejects unknown signals, from >= to, more than two conditions, syntax. */
    public static TriggerRule parse(String raw) {
        String text = raw.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        if (text.isEmpty()) throw new IllegalArgumentException("--trigger needs a rule, e.g. \"price_before:0.10-0.15\".");
        int plus = text.indexOf('+'), slash = text.indexOf('/');
        int operators = (int) text.chars().filter(c -> c == '+' || c == '/').count();
        if (operators > 1) {
            throw new IllegalArgumentException("--trigger allows at most two conditions (joined by + or /): " + raw);
        }
        Combine combine = operators == 0 ? Combine.SINGLE : plus >= 0 ? Combine.AND : Combine.FIRST;
        String[] parts = operators == 0 ? new String[] {text} : text.split(Pattern.quote(plus >= 0 ? "+" : "/"), -1);
        List<Condition> conditions = new java.util.ArrayList<>();
        for (String part : parts) conditions.add(parseCondition(part, raw));
        return new TriggerRule(text, combine, conditions);
    }

    private static Condition parseCondition(String part, String raw) {
        int colon = part.indexOf(':');
        String range = colon < 0 ? "" : part.substring(colon + 1);
        int dash = range.indexOf('-');
        if (colon <= 0 || dash <= 0 || dash == range.length() - 1) {
            throw new IllegalArgumentException("Invalid condition '" + part + "' in --trigger " + raw
                    + " (form: signal:from-to).");
        }
        Signal signal = Signal.fromToken(part.substring(0, colon));
        try {
            return new Condition(signal, Double.parseDouble(range.substring(0, dash)),
                    Double.parseDouble(range.substring(dash + 1)));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid number in condition '" + part + "' of --trigger " + raw);
        }
    }

    /** True if the rule holds in the current slot of the observation. */
    public boolean holds(AgentObservation observation) {
        Boolean first = conditions.get(0).evaluate(observation);
        return switch (combine) {
            case SINGLE -> Boolean.TRUE.equals(first);
            case AND -> Boolean.TRUE.equals(first) && Boolean.TRUE.equals(conditions.get(1).evaluate(observation));
            case FIRST -> first != null ? first : Boolean.TRUE.equals(conditions.get(1).evaluate(observation));
        };
    }

    /**
     * Price for the current slot of the behavior TRIGGER: rule true, bid beyond the own limit by the depth
     * ({@code TRIGGER_ON} if it really lies beyond, otherwise {@code OWN_LIMIT}); rule false: the own limit f / w.
     * The MA price of the manipulator is not used.
     */
    static ManipulatorRule.Decision decide(AgentObservation observation, ManipulatorParams params) {
        TrueType type = observation.ownType();
        Role role = type.role();
        if (role == Role.INACTIVE) throw new IllegalArgumentException("An inactive household does not bid.");
        boolean sell = role == Role.SELL;
        double own = sell ? type.sellerOpportunityCost() : type.buyerWillingnessToPay(); // f or w
        ManipulatorLimits limits = ManipulatorLimits.of(params, type.sellerOpportunityCost(),
                type.buyerWillingnessToPay());
        double limit = sell ? limits.sell() : limits.buy(); // L or U
        ManipulatorRule.Decision ownLimit = new ManipulatorRule.Decision(own, ManipulatorRule.Reason.OWN_LIMIT);
        if (params.priceCondition() != null) { // decides instead of the rule
            if (!params.priceCondition().holds(observation)) return ownLimit;
        } else {
            TriggerRule rule = !sell && params.buyTrigger() != null ? params.buyTrigger() : params.trigger(); // 
            if (!rule.holds(observation)) return ownLimit;
        }

        TriggerDepth depth = params.triggerDepth();
        double step = params.step();
        double target;
        switch (depth.kind()) {
            case MOVING: {
                ManipulatorRule.Decision walked = ManipulatorRule.adaptive(observation, params, limits, own);
                return walked.reason() == ManipulatorRule.Reason.MA
                        || walked.reason() == ManipulatorRule.Reason.RETURN_TO_MA ? ownLimit : walked;
            }
            case FIXED:
                target = sell ? Math.max(limit, own - depth.amount()) : Math.min(limit, own + depth.amount());
                break;
            case PRICE_BEFORE: {
                OptionalDouble before = Signal.PRICE_BEFORE.value(observation);
                if (before.isEmpty()) return ownLimit;
                target = sell ? Math.max(limit, before.getAsDouble() - step)
                        : Math.min(limit, before.getAsDouble() + step);
                break;
            }
            default:
                target = limit;
                break;
        }
        boolean beyond = sell ? target < own - ManipulatorRule.EPS : target > own + ManipulatorRule.EPS;
        return beyond ? new ManipulatorRule.Decision(target, ManipulatorRule.Reason.TRIGGER_ON) : ownLimit;
    }

    private static PublicSlotOutcome publicAt(AgentObservation observation, int slot) {
        List<PublicSlotOutcome> history = observation.publicHistory();
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).slot() == slot) return history.get(i);
            if (history.get(i).slot() < slot) return null;
        }
        return null;
    }

    private static OptionalDouble priceAt(AgentObservation observation, int slot) {
        PublicSlotOutcome outcome = publicAt(observation, slot);
        return outcome == null ? OptionalDouble.empty() : outcome.clearingPrice();
    }

    /** Mean of |actual - reported quantity| over the last {@link #ERROR_SLOTS} own active slots of the role up to t-2. */
    private static OptionalDouble meanError(AgentObservation observation, Role role, int slot) {
        List<OwnSlotOutcome> own = observation.ownHistory();
        double sum = 0.0;
        int n = 0;
        for (int i = own.size() - 1; i >= 0 && n < ERROR_SLOTS; i--) {
            OwnSlotOutcome outcome = own.get(i);
            if (outcome.role() != role || outcome.fillStatus() == FillStatus.NO_ACTIVE_BID
                    || outcome.slot() > slot - ACTUAL_LAG) continue;
            sum += Math.abs(outcome.actualQuantityKWh() - outcome.reportedQuantityKWh());
            n++;
        }
        return n < ERROR_SLOTS ? OptionalDouble.empty() : OptionalDouble.of(sum / n);
    }
}
