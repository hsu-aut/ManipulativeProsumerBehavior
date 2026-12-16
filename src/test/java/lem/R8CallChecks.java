package lem;

import lem.io.RawDataMode;
import lem.model.ManipulationScenario;
import lem.model.Role;
import lem.strategy.r8.ManipulatorParams;
import lem.strategy.r8.Withholding;

import java.util.Arrays;
import java.util.List;

/**
 * R8, TC9: the call. Every rejection comes with a message that names the problem; without
 * {@code --manipulator} nothing changes. Lives in package lem because it uses the package-private parts of Main;
 * started from {@code lem.strategy.r8.R8ManipulatorChecks}.
 */
public final class R8CallChecks {
    private R8CallChecks() { }

    public static void run() {
        checkParsing();
        checkGroupCall();
        checkWithholdingCall();
    }

    /** {@code --withhold} with {@code --withhold-role}: what is accepted and what is rejected. */
    private static void checkWithholdingCall() {
        String[] base = {"--seeds", "1", "--manipulator", "P01", "--behavior", "always",
                "--fixed-limit", "off"};
        check(Main.parseArgs(base).withholding() == Withholding.NONE,
                "without the options the withholding is NONE.");
        check(Main.parseArgs(with(base, "--withhold", "0.25", "--withhold-role", "sell")).withholding()
                        .equals(new Withholding(0.25, Role.SELL)),
                "0.25 sell is read as share 0.25, SELL.");
        check(Main.parseArgs(with(base, "--withhold-role", "BUY", "--withhold", "1")).withholding()
                        .equals(new Withholding(1.0, Role.BUY)),
                "the order of the options does not matter; BUY and 1 are accepted.");
        check(Main.parseArgs(with(base, "--withhold", "0", "--withhold-role", "sell"))
                        .withholding().equals(new Withholding(0.0, Role.SELL)),
                "share 0 (the control) is accepted.");
        Main.RuntimeConfig group = Main.parseArgs(new String[] {"--seeds", "1", "--manipulator",
                "P01,P03", "--behavior", "always", "--fixed-limit", "off", "--withhold", "0.5",
                "--withhold-role", "sell"});
        check(group.withholding().equals(new Withholding(0.5, Role.SELL)) && group.manipulator().households().size() == 2,
                "a group P01,P03 with 0.5 sell is accepted as (0.5, SELL).");
        String[] pair = {"--withhold", "0.5", "--withhold-role", "sell"};
        String[] trigger = {"--seeds", "1", "--manipulator", "P01", "--behavior", "trigger",
                "--trigger", "hour:0-24", "--fixed-limit", "off"};
        String needsAlways = "needs --behavior always --fixed-limit off";
        Object[][] errors = {
                {"belong together", with(base, "--withhold", "0.5")},
                {"belong together", with(base, "--withhold-role", "sell")},
                {"must lie in [0, 1]", with(base, "--withhold", "1.01", "--withhold-role", "sell")},
                {"must lie in [0, 1]", with(base, "--withhold", "-0.1", "--withhold-role", "sell")},
                {"must lie in [0, 1]", with(base, "--withhold", "NaN", "--withhold-role", "sell")},
                {"Invalid value for --withhold", with(base, "--withhold", "much", "--withhold-role", "buy")},
                {"Unknown role for --withhold-role", with(base, "--withhold", "0.5", "--withhold-role", "both")},
                {"Give --withhold only once.", with(base, "--withhold", "0.5", "--withhold", "0.5",
                        "--withhold-role", "buy")},
                {"Give --withhold-role only once.", with(base, "--withhold", "0.5", "--withhold-role",
                        "buy", "--withhold-role", "buy")},
                {needsAlways, with(trigger, pair)},
                {needsAlways, withoutFixedLimit(base, pair, "on")},
                {needsAlways, withoutFixedLimit(base, pair, null)},
                {needsAlways, new String[] {"--seeds", "1", "--manipulator", "P01", "--behavior",
                        "adaptive", "--fixed-limit", "off", "--withhold", "0.5", "--withhold-role", "sell"}},
                // a consumer as manipulator only without withholding (alone or in a group)
                {"--withhold only for prosumers: C01", new String[] {"--seeds", "1",
                        "--manipulator", "C01", "--behavior", "always", "--fixed-limit", "off", "--withhold", "0.5",
                        "--withhold-role", "buy"}},
                {"--withhold only for prosumers: C01", new String[] {"--seeds", "1",
                        "--manipulator", "P01,C01", "--behavior", "always", "--fixed-limit", "off", "--withhold",
                        "0.5", "--withhold-role", "buy"}},
                {"needs --manipulator", new String[] {"--seeds", "1", "--withhold", "0.5",
                        "--withhold-role", "sell"}},
                {"needs --manipulator", with(new String[] {"--seeds", "1"}, pair)},
        };
        for (Object[] row : errors) {
            String[] args = (String[]) row[1];
            try {
                Main.parseArgs(args);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage() != null && expected.getMessage().contains((String) row[0]),
                        "the rejection of " + Arrays.toString(args) + " must say '" + row[0] + "'; it says: "
                                + expected.getMessage());
                continue;
            }
            throw new AssertionError("must be rejected: " + Arrays.toString(args));
        }
    }

    /** The base call of the withholding checks with --fixed-limit set to {@code fixed} (null: option left out). */
    private static String[] withoutFixedLimit(String[] base, String[] pair, String fixed) {
        List<String> args = new java.util.ArrayList<>(Arrays.asList(base).subList(0, base.length - 2));
        if (fixed != null) args.addAll(List.of("--fixed-limit", fixed));
        args.addAll(Arrays.asList(pair));
        return args.toArray(String[]::new);
    }

    /** a comma list gives a group, sorted by number; invalid lists are rejected with a message. */
    private static void checkGroupCall() {
        String[] baseline = {"--seeds", "1", "--behavior", "always"};
        ManipulatorParams lower = Main.parseArgs(with(baseline, "--manipulator", "p02,P04")).manipulator();
        check(lower.households().equals(List.of("P02", "P04")),
                "p02,P04 is accepted as [P02, P04], found " + lower.households());
        ManipulatorParams shuffled = Main.parseArgs(with(baseline, "--manipulator", "P14,P02,P06")).manipulator();
        ManipulatorParams sorted = Main.parseArgs(with(baseline, "--manipulator", "P02,P06,P14")).manipulator();
        check(shuffled.households().equals(List.of("P02", "P06", "P14")) && shuffled.equals(sorted),
                "P14,P02,P06 is sorted by number to [P02, P06, P14], found " + shuffled.households());
        check(Main.parseArgs(with(baseline, "--manipulator", "P10,P09")).manipulator().households()
                        .equals(List.of("P09", "P10")), "sorted by number (P09 before P10).");
        check(Main.parseArgs(with(baseline, "--manipulator", "P11")).manipulator().households().equals(List.of("P11")),
                "one household as before.");
        check(Main.parseArgs(with(baseline, "--manipulator", "C05")).manipulator().households()
                        .equals(List.of("C05")), "a consumer is accepted as manipulator.");
        Object[][] errors = {
                {"names P02 twice", with(baseline, "--manipulator", "P02,P02")},
                {"names P02 twice", with(baseline, "--manipulator", "P02,p02")},
                {"empty entry", with(baseline, "--manipulator", "P02,,P04")},
                {"empty entry", with(baseline, "--manipulator", "P02,")},
                {"names C01 twice", with(baseline, "--manipulator", "P02,C01,c01")}, // consumers are allowed
                {"Unknown household for --manipulator: P99", with(baseline, "--manipulator", "P02,P99")},
        };
        for (Object[] row : errors) {
            String[] args = (String[]) row[1];
            try {
                Main.parseArgs(args);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage() != null && expected.getMessage().contains((String) row[0]),
                        "the rejection of " + Arrays.toString(args) + " must say '" + row[0] + "'; it says: "
                                + expected.getMessage());
                continue;
            }
            throw new AssertionError("must be rejected: " + Arrays.toString(args));
        }
        // The constructor itself guards the data form (L2).
        Object[][] constructor = {
                {"needs a household id", List.of()},
                {"Duplicate household", List.of("P02", "P02")},
        };
        for (Object[] row : constructor) {
            @SuppressWarnings("unchecked")
            List<String> ids = (List<String>) row[1];
            try {
                ManipulatorParams.defaults(ids, ManipulatorParams.Behavior.ALWAYS);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains((String) row[0]), "constructor with " + ids
                        + " must say '" + row[0] + "'; it says: " + expected.getMessage());
                continue;
            }
            throw new AssertionError("constructor must reject " + ids);
        }
        boolean unmodifiable = false;
        try {
            sorted.households().add("P20");
        } catch (UnsupportedOperationException expected) {
            unmodifiable = true;
        }
        check(unmodifiable, "households is unmodifiable.");
    }

    private static void checkParsing() {
        Main.RuntimeConfig plain = Main.parseArgs(new String[] {"--seeds", "1"});
        check(plain.manipulator() == null
                        && plain.experimentConfig().mainScenarios().equals(List.of(ManipulationScenario.MA_REFERENCE)),
                "TC9: without --manipulator only MA_REFERENCE runs and there is no manipulator.");

        Main.RuntimeConfig r8 = Main.parseArgs(new String[] {"--seeds", "1-3", "--manipulator", "P11",
                "--behavior", "adaptive"});
        check(r8.experimentConfig().mainScenarios()
                        .equals(List.of(ManipulationScenario.MA_REFERENCE, ManipulationScenario.R8_MANIPULATOR,
                                ManipulationScenario.R8_OWN_LIMIT)),
                "TC9: with --manipulator the runs are MA_REFERENCE, R8_MANIPULATOR and R8_OWN_LIMIT, in this order.");
        check(r8.manipulator().equals(ManipulatorParams.defaults(List.of("P11"), ManipulatorParams.Behavior.ADAPTIVE))
                        && r8.manipulator().fixedLimit() && r8.manipulator().sellLimit() == 0.077
                        && r8.manipulator().buyLimit() == 0.36 && r8.manipulator().x() == 0.0
                        && r8.manipulator().step() == 0.001,
                "TC9: standard values 0.077 / 0.36 / x 0 / step 0.001 with the fixed limit on.");

        check(plain.rawData() == RawDataMode.OFF, "the default of --raw-data is off.");
        check(Main.parseArgs(new String[] {"--seeds", "1", "--raw-data", "all"}).rawData()
                        == RawDataMode.ALL,
                "--raw-data all works without --manipulator.");
        check(Main.parseArgs(new String[] {"--seeds", "1", "--manipulator", "P11", "--behavior",
                        "never", "--raw-data", "manipulator"}).rawData() == RawDataMode.MANIPULATOR,
                "--raw-data manipulator works with --manipulator.");

        check(!plain.publicData(), "the default of --public is off.");
        check(Main.parseArgs(new String[] {"--seeds", "1", "--public", "on"}).publicData(),
                "--public on works without --manipulator.");
        check(!Main.parseArgs(new String[] {"--seeds", "1", "--public", "off"}).publicData(),
                "--public off is accepted and off.");

        String[] baseline = {"--seeds", "1"};
        String[] trig = {"--seeds", "1", "--manipulator", "P11", "--behavior", "trigger"};
        Main.RuntimeConfig rule = Main.parseArgs(with(trig, "--trigger", "price_before:0.10-0.25+own_error:0-0.05"));
        check(rule.manipulator().trigger().combine() == lem.strategy.r8.TriggerRule.Combine.AND
                        && rule.manipulator().trigger().conditions().size() == 2
                        && rule.manipulator().triggerDepth().equals(lem.strategy.r8.TriggerDepth.LIMIT),
                "a rule with + is read, the depth defaults to limit.");
        check(Main.parseArgs(with(trig, "--trigger", "price_before:0.10-0.25/price_previous_day:0.10-0.25"))
                        .manipulator().trigger().combine() == lem.strategy.r8.TriggerRule.Combine.FIRST,
                "a rule with / is read.");
        check(Main.parseArgs(with(trig, "--trigger", "hour:9-16", "--depth", "moving")).manipulator().triggerDepth()
                        .kind() == lem.strategy.r8.TriggerDepth.Kind.MOVING,
                "--depth moving is accepted.");
        Main.RuntimeConfig buy = Main.parseArgs(with(trig, "--trigger", "price_before:0.10-0.15", "--trigger-buy",
                "hour:6-10"));
        check(buy.manipulator().buyTrigger() != null && buy.manipulator().buyTrigger().text().equals("hour:6-10")
                        && buy.manipulator().trigger().text().equals("price_before:0.10-0.15"),
                "--trigger-buy is read next to --trigger.");
        check(Main.parseArgs(with(trig, "--trigger", "hour:9-16")).manipulator().buyTrigger() == null,
                "without --trigger-buy buyTrigger is null.");
        lem.strategy.r8.ManipulatorParams priceCall = Main.parseArgs(with(trig, "--price-condition", "0.03,0.05"))
                .manipulator();
        check(priceCall.priceCondition().equals(new lem.strategy.r8.PriceCondition(0.03, 0.05))
                        && priceCall.trigger() == null && priceCall.buyTrigger() == null
                        && priceCall.triggerDepth().equals(lem.strategy.r8.TriggerDepth.LIMIT),
                "--price-condition is read, no rule, the depth defaults to limit.");
        check(Main.parseArgs(with(trig, "--price-condition", "0,0.25")).manipulator().priceCondition()
                        .equals(new lem.strategy.r8.PriceCondition(0.0, 0.25)),
                "the limits 0 and 0.25 are accepted.");
        Object[][] errors = {
                // --price-condition
                {"belong only to --behavior trigger",
                        with(baseline, "--manipulator", "P11", "--behavior", "always", "--price-condition", "0.03,0.05")},
                {"excludes --trigger", with(trig, "--price-condition", "0.03,0.05", "--trigger", "hour:9-16")},
                {"excludes --trigger", with(trig, "--price-condition", "0.03,0.05", "--trigger-buy", "hour:9-16")},
                {"each margin must lie in [0; 0.25]", with(trig, "--price-condition", "-0.01,0.05")},
                {"each margin must lie in [0; 0.25]", with(trig, "--price-condition", "0.03,-0.01")},
                {"each margin must lie in [0; 0.25]", with(trig, "--price-condition", "0.251,0.05")},
                {"each margin must lie in [0; 0.25]", with(trig, "--price-condition", "0.03,0.26")},
                {"needs two values", with(trig, "--price-condition", "0.03")},
                {"needs two values", with(trig, "--price-condition", "0.03,0.05,0.07")},
                {"needs two numbers", with(trig, "--price-condition", "much,little")},
                {"Give --price-condition only once.", with(trig, "--price-condition", "0.03,0.05", "--price-condition",
                        "0.03,0.05")},
                // --trigger-buy
                {"belong only to --behavior trigger",
                        with(baseline, "--manipulator", "P11", "--behavior", "always", "--trigger-buy", "hour:9-16")},
                {"Unknown signal", with(trig, "--trigger", "hour:9-16", "--trigger-buy", "weather:0-1")},
                {"from must be below to", with(trig, "--trigger", "hour:9-16", "--trigger-buy", "hour:16-9")},
                {"Give --trigger-buy only once.", with(trig, "--trigger", "hour:9-16", "--trigger-buy",
                        "hour:6-10", "--trigger-buy", "hour:6-10")},
                // --trigger, --depth
                {"belong only to --behavior trigger",
                        with(baseline, "--manipulator", "P11", "--behavior", "always", "--trigger", "hour:9-16")},
                {"needs --trigger", with(trig)},
                {"Unknown signal", with(trig, "--trigger", "weather:0-1")},
                {"from must be below to", with(trig, "--trigger", "hour:16-9")},
                {"at most two conditions", with(trig, "--trigger", "hour:0-5+hour:6-9+hour:10-12")},
                {"belong only to --behavior trigger",
                        with(baseline, "--manipulator", "P11", "--behavior", "always", "--depth", "limit")},
                {"d above 0", with(trig, "--trigger", "hour:9-16", "--depth", "fixed:0")},
                {"d above 0", with(trig, "--trigger", "hour:9-16", "--depth", "fixed:-0.001")},
                {"Unknown depth", with(trig, "--trigger", "hour:9-16", "--depth", "deep")},
                {"Invalid condition", with(trig, "--trigger", "hour")},
                // --public
                {"Unknown mode for --public (available: on, off): yes", with(baseline, "--public", "yes")},
                {"Give --public only once.", with(baseline, "--public", "on", "--public", "off")},
                // --raw-data
                {"--raw-data manipulator needs --manipulator <household>.", with(baseline, "--raw-data", "manipulator")},
                {"Unknown mode for --raw-data (available: off, manipulator, all): everything",
                        with(baseline, "--raw-data", "everything")},
                {"Give --raw-data only once.", with(baseline, "--raw-data", "all", "--raw-data", "off")},
                // expected message fragment, arguments
                {"need --manipulator", with(baseline, "--behavior", "never")},
                {"need --manipulator", with(baseline, "--fixed-limit", "off")},
                {"needs --behavior", with(baseline, "--manipulator", "P11")},
                {"Unknown household", with(baseline, "--manipulator", "P99", "--behavior", "never")},
                {"Unknown household", with(baseline, "--manipulator", "C12", "--behavior", "never")},
                {"Unknown behavior", with(baseline, "--manipulator", "P11", "--behavior", "sometimes")},
                {"--fixed-limit must be", with(baseline, "--manipulator", "P11", "--behavior", "never", "--fixed-limit", "maybe")},
                {"only once", with(baseline, "--manipulator", "P11", "--manipulator", "P01", "--behavior", "never")},
                {"Unknown argument: --x", with(baseline, "--manipulator", "P11", "--behavior", "never", "--x", "0.1")},
                {"Unknown argument: --scenarios", with(baseline, "--scenarios", "MA_REFERENCE")},
                {"Unknown argument: --world", new String[] {"--world", "xyz", "--seeds", "1"}},
                {"--seeds is required", new String[] {}},
        };
        for (Object[] row : errors) {
            String[] args = (String[]) row[1];
            try {
                Main.parseArgs(args);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage() != null && expected.getMessage().contains((String) row[0]),
                        "TC9: the rejection of " + Arrays.toString(args) + " must say '" + row[0] + "'; it says: "
                                + expected.getMessage());
                continue;
            }
            throw new AssertionError("TC9: must be rejected: " + Arrays.toString(args));
        }
    }

    private static String[] with(String[] base, String... more) {
        String[] result = Arrays.copyOf(base, base.length + more.length);
        System.arraycopy(more, 0, result, base.length, more.length);
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
