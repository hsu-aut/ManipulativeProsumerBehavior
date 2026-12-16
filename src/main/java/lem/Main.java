package lem;

import lem.config.ExperimentConfig;
import lem.config.ExperimentPreset;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.forecast.ForecastErrorModel;
import lem.forecast.ForecastErrorParams;
import lem.forecast.ForecastSetup;
import lem.io.CsvOutputs;
import lem.io.GitState;
import lem.io.RawDataMode;
import lem.io.RunRecord;
import lem.market.ClearingRules;
import lem.market.MarketMechanism;
import lem.market.QuantitySettlement;
import lem.market.ReferenceMarket;
import lem.model.DailyResult;
import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.Participant;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.strategy.MaBackgroundStrategy;
import lem.strategy.r8.ManipulatorLimits;
import lem.strategy.r8.ManipulatorParams;
import lem.strategy.r8.PriceCondition;
import lem.strategy.r8.R8ManipulatorStrategy;
import lem.strategy.r8.TriggerDepth;
import lem.strategy.r8.TriggerRule;
import lem.strategy.r8.Withholding;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class Main {
    private Main() { }

    public static void main(String[] args) throws Exception {
        if (Arrays.asList(args).contains("--help")) {
            printUsage();
            return;
        }
        RuntimeConfig runtime;
        try {
            runtime = parseArgs(args);
        } catch (IllegalArgumentException ex) {
            System.err.println("Error: " + ex.getMessage());
            System.err.println("Run with --help to see available options.");
            System.exit(2);
            return;
        }
        runMarket(runtime.simulationConfig(), runtime.experimentConfig(), runtime.randomness(),
                runtime.manipulator(), runtime.withholding(), runtime.rawData(), runtime.publicData(),
                runtime.composition(), args);
    }

    /**
     * The market of this environment. Per seed one directory with the usual CSV files and run.json. The
     * reference run MA_REFERENCE ("MA_Reference": all households MA, no manipulator) always runs. With
     * {@code --manipulator} the run R8_MANIPULATOR follows with the same seed: MA households plus the
     * manipulating prosumers (one or more); then R8_OWN_LIMIT, the same households bidding their
     * own limits.
     */
    private static void runMarket(SimulationConfig config, ExperimentConfig experiment, Randomness randomness,
            ManipulatorParams manipulator, Withholding withholding, RawDataMode rawData, boolean publicData,
            Composition z, String[] args) throws Exception {
        for (long seed : randomness.seeds()) {
            SimulationConfig seedConfig = new SimulationConfig(config.dataDir(),
                    config.outputDir().resolve(String.format(Locale.ROOT, "seed_%04d", seed)));
            MarketMechanism market = new ReferenceMarket(seed, null, settlement(randomness));
            runOnce(seedConfig, experiment, market, System.nanoTime(), randomness.forecastSetup(seed), manipulator,
                    withholding, rawData, publicData, z);
            Files.writeString(seedConfig.outputDir().resolve("run.json"),
                    seedRecord(config, experiment, randomness, seed, manipulator, withholding, rawData,
                            publicData, z, args).toJson(),
                    StandardCharsets.UTF_8);
        }
    }

    /**
     * @param manipulator R8 manipulator; null without {@code --manipulator}
     * @param withholding used only for the run R8_MANIPULATOR (never for Own limit); NONE without it
     */
    private static void runOnce(SimulationConfig config, ExperimentConfig experiment, MarketMechanism market,
            long startedNanos, ForecastSetup forecast, ManipulatorParams manipulator, Withholding withholding,
            RawDataMode rawData, boolean publicData, Composition z) throws Exception {
        if (experiment.seasons().isEmpty()) throw new IllegalArgumentException("At least one season must be selected.");
        Files.createDirectories(config.outputDir());

        List<Participant> participants = CommunityFactory.community(z);
        validatePortfolio(participants, z);
        BaseLoadProfile baseLoad = BaseLoadProfile.load(config.baseloadPath());
        HeatPumpProfile heatPump = HeatPumpProfile.load(config.heatPumpPath());
        Map<Season, PvProfile> pvBySeason = new EnumMap<>(Season.class);
        for (Season season : experiment.seasons()) {
            pvBySeason.put(season, PvProfile.loadWeek(config.pvPath(), season.weekStart()));
        }
        // EEG groups as seller limits, all households bid with the upstream MA implementation (fresh per run).
        DailySimulation simulation = new DailySimulation(participants, baseLoad, pvBySeason, heatPump,
                TruePriceModel.EEG_GROUPS, forecast);

        List<DailyResult> daily = new ArrayList<>();
        for (Season season : experiment.seasons()) for (ManipulationScenario scenario : experiment.mainScenarios()) {
            if (scenario == ManipulationScenario.R8_MANIPULATOR) {
                daily.add(simulation.runWithStrategy(season, market, scenario, Set.copyOf(manipulator.households()),
                        () -> new R8ManipulatorStrategy(manipulator, withholding)));
            } else if (scenario == ManipulationScenario.R8_OWN_LIMIT) {
                daily.add(simulation.runWithStrategy(season, market, scenario, Set.copyOf(manipulator.households()),
                        () -> new R8ManipulatorStrategy(manipulator.asOwnLimit())));
            } else {
                daily.add(simulation.runWithStrategy(season, market, scenario, Set.of(), MaBackgroundStrategy::new));
            }
        }

        CsvOutputs.writeAll(config.outputDir(), daily, manipulator, withholding, rawData, publicData,
                forecast.active());

        long runtimeMillis = (System.nanoTime() - startedNanos) / 1_000_000L;
        Files.writeString(config.outputDir().resolve("run_config_used.json"),
                experiment.toJson(config, runtimeMillis), StandardCharsets.UTF_8);
        Files.writeString(config.outputDir().resolve("run_summary.txt"),
                runSummaryText(experiment, runtimeMillis, daily), StandardCharsets.UTF_8);
        printSummary(config, experiment, participants, daily, runtimeMillis);
    }

    /**
     * number of households per resource class as in {@code z}; equipment per class (PVHPB: PV, heat pump,
     * battery; PVHP: PV, heat pump; PVonly: PV only; ConsHP: heat pump only; ConsOnly: nothing); community numbers
     * 1...n without gap and unique.
     */
    static void validatePortfolio(List<Participant> participants, Composition z) {
        if (participants.size() != z.total()) {
            throw new IllegalStateException("Portfolio must have " + z.total() + " participants in " + z.cliName()
                    + "; found " + participants.size() + ".");
        }
        for (String resourceClass : CLASSES) {
            long found = participants.stream().filter(p -> resourceClass.equals(p.resourceClass())).count();
            if (found != z.count(resourceClass)) {
                throw new IllegalStateException("Portfolio must have " + z.count(resourceClass) + " households of class "
                        + resourceClass + " in " + z.cliName() + "; found " + found + ".");
            }
        }
        for (Participant p : participants) {
            boolean pv = p.pvNominalPowerKW() > 0.0;
            boolean[] expected = switch (p.resourceClass()) { // PV, heat pump, battery
                case "PVHPB" -> new boolean[] {true, true, true};
                case "PVHP" -> new boolean[] {true, true, false};
                case "PVonly" -> new boolean[] {true, false, false};
                case "ConsHP" -> new boolean[] {false, true, false};
                case "ConsOnly" -> new boolean[] {false, false, false};
                default -> throw new IllegalStateException("Unknown resource class " + p.resourceClass() + " at "
                        + p.id() + ".");
            };
            if (pv != expected[0] || p.hasHeatPump() != expected[1] || p.hasBattery() != expected[2]) {
                throw new IllegalStateException("Equipment of " + p.id() + " does not match class " + p.resourceClass()
                        + " (PV " + pv + ", heat pump " + p.hasHeatPump() + ", battery " + p.hasBattery() + ").");
            }
        }
        java.util.Set<Integer> numbers = new java.util.TreeSet<>();
        for (Participant p : participants) {
            if (!numbers.add(p.number())) {
                throw new IllegalStateException("Duplicate community number " + p.number() + " at " + p.id() + ".");
            }
        }
        for (int n = 1; n <= participants.size(); n++) {
            if (!numbers.contains(n)) {
                throw new IllegalStateException("Community numbers must be 1..." + participants.size()
                        + " without gap; missing " + n + ".");
            }
        }
    }

    private static final List<String> CLASSES = List.of("PVHPB", "PVHP", "PVonly", "ConsHP", "ConsOnly");
    static final String COMPOSITION_OPTION = "--composition";

    /** {@code --composition z0|z1|z2|z3|z4}, default z0. */
    static Composition parseComposition(List<String> argv) {
        int index = argv.indexOf(COMPOSITION_OPTION);
        if (index < 0) return Composition.Z0;
        if (argv.subList(index + 1, argv.size()).contains(COMPOSITION_OPTION)) {
            throw new IllegalArgumentException("Give " + COMPOSITION_OPTION + " only once.");
        }
        return Composition.parse(requireValue(argv, index + 1, COMPOSITION_OPTION));
    }

    static RuntimeConfig parseArgs(String[] args) {
        Path data = Path.of("data"), output = Path.of("output");
        ExperimentPreset preset = ExperimentPreset.LEAN_MAIN;
        List<String> argv = Arrays.asList(args);
        for (int i = 0; i < argv.size(); i++) {
            String arg = argv.get(i);
            if ("--data".equals(arg)) data = Path.of(requireValue(argv, ++i, arg));
            else if ("--output".equals(arg)) output = Path.of(requireValue(argv, ++i, arg));
            else if ("--preset".equals(arg)) preset = ExperimentPreset.fromToken(requireValue(argv, ++i, arg));
        }

        ExperimentConfig experiment = ExperimentConfig.forPreset(preset);
        for (int i = 0; i < argv.size(); i++) {
            String arg = argv.get(i);
            if ("--data".equals(arg) || "--output".equals(arg) || "--preset".equals(arg)
                    || RAW_DATA_OPTION.equals(arg) || PUBLIC_DATA_OPTION.equals(arg)
                    || WITHHOLD_SHARE_OPTION.equals(arg)
                    || WITHHOLD_ROLE_OPTION.equals(arg) || COMPOSITION_OPTION.equals(arg)) {
                requireValue(argv, ++i, arg);
            } else if ("--seasons".equals(arg)) {
                experiment = experiment.withSeasons(parseSeasons(requireValue(argv, ++i, arg)));
            } else if (RANDOMNESS_OPTIONS.contains(arg) || R8_OPTIONS.contains(arg)) {
                requireValue(argv, ++i, arg);
            } else if (!arg.isBlank()) {
                throw new IllegalArgumentException("Unknown argument: " + arg + ". Use --help for options.");
            }
        }
        Randomness randomness = parseRandomness(argv);
        Composition composition = parseComposition(argv);
        ManipulatorParams manipulator = parseManipulator(argv, composition);
        Withholding withholding = parseWithholding(argv, manipulator, composition);
        RawDataMode rawData = parseRawData(argv, manipulator);
        boolean publicData = parsePublicData(argv);
        experiment = experiment.withMainScenarios(manipulator == null
                ? List.of(ManipulationScenario.MA_REFERENCE)
                : List.of(ManipulationScenario.MA_REFERENCE, ManipulationScenario.R8_MANIPULATOR,
                        ManipulationScenario.R8_OWN_LIMIT));
        return new RuntimeConfig(new SimulationConfig(data, output), experiment, randomness, manipulator, rawData,
                publicData, withholding, composition);
    }

    private static final String RAW_DATA_OPTION = "--raw-data";
    private static final String PUBLIC_DATA_OPTION = "--public";

    /** Public slot data: {@code --public on|off}, default off. */
    static boolean parsePublicData(List<String> argv) {
        int index = argv.indexOf(PUBLIC_DATA_OPTION);
        if (index < 0) return false;
        if (argv.subList(index + 1, argv.size()).contains(PUBLIC_DATA_OPTION)) {
            throw new IllegalArgumentException("Give " + PUBLIC_DATA_OPTION + " only once.");
        }
        String value = requireValue(argv, index + 1, PUBLIC_DATA_OPTION).trim();
        if (value.equalsIgnoreCase("on")) return true;
        if (value.equalsIgnoreCase("off")) return false;
        throw new IllegalArgumentException("Unknown mode for --public (available: on, off): " + value);
    }

    /**
     * Single bids: {@code --raw-data off|manipulator|all}, default off; {@code manipulator} needs
     * --manipulator.
     */
    static RawDataMode parseRawData(List<String> argv, ManipulatorParams manipulator) {
        int index = argv.indexOf(RAW_DATA_OPTION);
        if (index < 0) return RawDataMode.OFF;
        if (argv.subList(index + 1, argv.size()).contains(RAW_DATA_OPTION)) {
            throw new IllegalArgumentException("Give " + RAW_DATA_OPTION + " only once.");
        }
        RawDataMode mode = RawDataMode.fromToken(requireValue(argv, index + 1, RAW_DATA_OPTION));
        if (mode == RawDataMode.MANIPULATOR && manipulator == null) {
            throw new IllegalArgumentException("--raw-data manipulator needs --manipulator <household>.");
        }
        return mode;
    }

    private static final String MANIPULATOR_OPTION = "--manipulator";
    private static final String BEHAVIOR_OPTION = "--behavior";
    private static final List<String> R8_OPTIONS = List.of(MANIPULATOR_OPTION, BEHAVIOR_OPTION, "--fixed-limit",
            "--trigger", "--depth", "--trigger-buy", "--price-condition");

    /**
     * R8 call: {@code --manipulator <id>[,<id>...] --behavior never|always|adaptive|trigger
     * [--fixed-limit on|off]}; with {@code trigger}
     * also {@code --trigger "<rule>"} (required) and {@code --depth limit|fixed:<d>|price_before|moving}
     * (default limit) and optionally {@code --trigger-buy "<rule>"} (own rule for the buyer role). Alternatively,
     * instead of {@code --trigger} (and {@code --trigger-buy}) {@code --price-condition <Delta_sell>,<Delta_buy>}.
     * A comma list without spaces gives a group; every member gets the same values, the
     * order does not matter (sorted by number). Null without any of these options. Rejects other options without
     * --manipulator, a missing --behavior, an empty entry, an unknown household,
     * a duplicate household (consumers without PV are allowed, buy side only), --trigger/--trigger-buy/--depth without trigger, trigger without
     * --trigger and invalid values.
     */
    static ManipulatorParams parseManipulator(List<String> argv, Composition z) {
        Map<String, String> values = new java.util.LinkedHashMap<>();
        for (int i = 0; i < argv.size(); i++) {
            String arg = argv.get(i);
            if (!R8_OPTIONS.contains(arg)) continue;
            if (values.put(arg, requireValue(argv, ++i, arg)) != null) {
                throw new IllegalArgumentException("Give " + arg + " only once.");
            }
        }
        if (values.isEmpty()) return null;
        if (!values.containsKey(MANIPULATOR_OPTION)) {
            throw new IllegalArgumentException(values.keySet() + " need --manipulator <household>.");
        }
        if (!values.containsKey(BEHAVIOR_OPTION)) {
            throw new IllegalArgumentException("--manipulator needs --behavior never|always|adaptive|trigger.");
        }
        ManipulatorParams.Behavior behavior = ManipulatorParams.Behavior.fromToken(values.get(BEHAVIOR_OPTION));
        boolean trigger = behavior == ManipulatorParams.Behavior.TRIGGER;
        if (!trigger && (values.containsKey("--trigger") || values.containsKey("--depth")
                || values.containsKey("--trigger-buy") || values.containsKey("--price-condition"))) {
            throw new IllegalArgumentException(
                    "--trigger, --trigger-buy, --price-condition and --depth belong only to --behavior trigger; "
                            + "found --behavior " + values.get(BEHAVIOR_OPTION));
        }
        boolean priceCondition = values.containsKey("--price-condition");
        if (priceCondition && (values.containsKey("--trigger") || values.containsKey("--trigger-buy"))) {
            throw new IllegalArgumentException("--price-condition excludes --trigger and --trigger-buy.");
        }
        if (trigger && !priceCondition && !values.containsKey("--trigger")) {
            throw new IllegalArgumentException(
                    "--behavior trigger needs --trigger \"<rule>\" or --price-condition <Delta_sell>,<Delta_buy>.");
        }
        List<String> ids = new ArrayList<>();
        for (String entry : values.get(MANIPULATOR_OPTION).split(",", -1)) {
            String id = entry.trim().toUpperCase(Locale.ROOT);
            if (id.isEmpty()) {
                throw new IllegalArgumentException("--manipulator has an empty entry: " + values.get(MANIPULATOR_OPTION));
            }
            Participant household = CommunityFactory.community(z).stream().filter(p -> p.id().equals(id))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown household for --manipulator: " + id
                            + " (not in the community " + z.cliName() + ")"));
            if (ids.contains(id)) {
                throw new IllegalArgumentException("--manipulator names " + id + " twice: "
                        + values.get(MANIPULATOR_OPTION));
            }
            ids.add(id);
        }
        boolean fixedLimit = ManipulatorParams.DEFAULT_FIXED_LIMIT;
        if (values.containsKey("--fixed-limit")) {
            fixedLimit = switch (normalize(values.get("--fixed-limit"))) {
                case "ON" -> true;
                case "OFF" -> false;
                default -> throw new IllegalArgumentException("--fixed-limit must be on or off; found "
                        + values.get("--fixed-limit"));
            };
        }
        return new ManipulatorParams(ids, behavior, fixedLimit, ManipulatorParams.DEFAULT_SELL_LIMIT,
                ManipulatorParams.DEFAULT_BUY_LIMIT, ManipulatorParams.DEFAULT_X, ManipulatorParams.DEFAULT_STEP,
                trigger && !priceCondition ? TriggerRule.parse(values.get("--trigger")) : null,
                trigger ? (values.containsKey("--depth") ? TriggerDepth.parse(values.get("--depth"))
                        : TriggerDepth.LIMIT) : null,
                values.containsKey("--trigger-buy") ? TriggerRule.parse(values.get("--trigger-buy")) : null,
                priceCondition ? parsePriceCondition(values.get("--price-condition")) : null);
    }

    /** {@code --price-condition <Delta_sell>,<Delta_buy>}: exactly two numbers in [0; 0.25] in EUR/kWh. */
    private static PriceCondition parsePriceCondition(String raw) {
        String[] parts = raw.split(",", -1);
        if (parts.length != 2) {
            throw new IllegalArgumentException("--price-condition needs two values <Delta_sell>,<Delta_buy>; found " + raw);
        }
        try {
            return new PriceCondition(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim()));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("--price-condition needs two numbers <Delta_sell>,<Delta_buy>; found " + raw);
        }
    }

    private static final String WITHHOLD_SHARE_OPTION = "--withhold";
    private static final String WITHHOLD_ROLE_OPTION = "--withhold-role";

    /**
     * Quantity withholding: {@code --withhold <share> --withhold-role sell|buy}, both only
     * together. Only with a manipulator (one household or a group) and {@code --behavior always
     * --fixed-limit off} (the price is the own limit, no combination with price manipulation); share in [0; 1]
     * (0 = control). Returns {@link Withholding#NONE} without both options; rejects everything else with a message.
     */
    static Withholding parseWithholding(List<String> argv, ManipulatorParams manipulator, Composition z) {
        boolean hasShare = argv.contains(WITHHOLD_SHARE_OPTION), hasRole = argv.contains(WITHHOLD_ROLE_OPTION);
        if (!hasShare && !hasRole) return Withholding.NONE;
        for (String option : List.of(WITHHOLD_SHARE_OPTION, WITHHOLD_ROLE_OPTION)) {
            int index = argv.indexOf(option);
            if (index >= 0 && argv.subList(index + 1, argv.size()).contains(option)) {
                throw new IllegalArgumentException("Give " + option + " only once.");
            }
        }
        if (!hasShare || !hasRole) {
            throw new IllegalArgumentException(WITHHOLD_SHARE_OPTION + " and " + WITHHOLD_ROLE_OPTION
                    + " belong together; one of them is missing.");
        }
        if (manipulator == null) {
            throw new IllegalArgumentException(WITHHOLD_SHARE_OPTION + " needs --manipulator <household>.");
        }
        if (manipulator.behavior() != ManipulatorParams.Behavior.ALWAYS || manipulator.fixedLimit()) {
            throw new IllegalArgumentException(WITHHOLD_SHARE_OPTION + " needs --behavior always --fixed-limit off "
                    + "(price = own limit, no price manipulation).");
        }
        for (String id : manipulator.households()) { // pure consumers are manipulators only as buyers
            if (CommunityFactory.community(z).stream().anyMatch(p -> p.id().equals(id) && !p.isProsumer())) {
                throw new IllegalArgumentException(WITHHOLD_SHARE_OPTION + " only for prosumers: " + id);
            }
        }
        String rawShare = requireValue(argv, argv.indexOf(WITHHOLD_SHARE_OPTION) + 1, WITHHOLD_SHARE_OPTION);
        double share;
        try {
            share = Double.parseDouble(rawShare);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid value for " + WITHHOLD_SHARE_OPTION + ": " + rawShare);
        }
        if (!(share >= 0.0 && share <= 1.0)) {
            throw new IllegalArgumentException(WITHHOLD_SHARE_OPTION + " must lie in [0, 1]; found " + rawShare);
        }
        String rawRole = requireValue(argv, argv.indexOf(WITHHOLD_ROLE_OPTION) + 1, WITHHOLD_ROLE_OPTION).trim();
        Role role;
        if (rawRole.equalsIgnoreCase("sell")) role = Role.SELL;
        else if (rawRole.equalsIgnoreCase("buy")) role = Role.BUY;
        else throw new IllegalArgumentException(
                "Unknown role for " + WITHHOLD_ROLE_OPTION + " (available: sell, buy): " + rawRole);
        return new Withholding(share, role);
    }

    /** Profile of one seed directory. */
    private static RunRecord seedRecord(SimulationConfig config, ExperimentConfig experiment, Randomness randomness,
            long seed, ManipulatorParams manipulator, Withholding withholding, RawDataMode rawData, boolean publicData,
            Composition z, String[] args) throws java.io.IOException {
        boolean forecastOn = randomness.forecastModel() == ForecastErrorModel.ON;
        // P11 only fixes the EEG group of number 11 (same in every composition); Z4 has no P11, so read it from Z0.
        Participant p11 = CommunityFactory.community(Composition.Z0).stream().filter(p -> p.id().equals("P11")).findFirst()
                .orElseThrow();
        Map<String, Object> eegP11 = new java.util.LinkedHashMap<>();
        eegP11.put("group", TruePriceModel.eegGroup(p11));
        eegP11.put("remuneration_eur_kwh", TruePriceModel.EEG_GROUPS.sellerCost(p11));
        Map<String, Object> market = new java.util.LinkedHashMap<>();
        market.put("type", "REFERENCE");
        market.put("clearing_rules", ClearingRules.STANDARD.name());
        market.put("clearing_price_bounded_to",
                List.of(ClearingRules.lowerBound(), ClearingRules.upperBound()));
        market.put("min_quantity_kwh", ClearingRules.MIN_QUANTITY_KWH);
        RunRecord record = RunRecord.start(LocalDate.now(), GitState.current(), "lem.Main",
                        "lem.Main " + String.join(" ", args))
                .put("composition", z.cliName())
                .put("count_per_class", classCounts(z))
                .put("seed", seed)
                .put("market", market)
                .put("true_price_model", TruePriceModel.EEG_GROUPS.name())
                .put("eeg_group_p11", eegP11)
                .put("tie_break", "RANDOM")
                .put("others", "MA (upstream implementation Market_Strategy_Evaluation d72db6c), limits per household, fixed battery schedule")
                .put("manipulator", manipulatorJson(manipulator, withholding, z))
                .put("raw_data", rawData.token());
        // the field exists only with --public on (without it run.json stays as before).
        if (publicData) record.put("public", "on");
        int members = manipulator == null ? 0 : manipulator.households().size();
        record.put("scenario", manipulator == null
                        ? "MA_REFERENCE (output: MA_Reference): all households bid with MA, no manipulator"
                        : "MA_REFERENCE (output: MA_Reference): all households bid with MA, no manipulator; "
                                + "R8_MANIPULATOR (output: Manipulator): MA households plus "
                                + (members == 1 ? "one manipulator" : "a group of " + members + " manipulators")
                                + "; R8_OWN_LIMIT (output: Own limit): MA households plus "
                                + (members == 1 ? "one household bidding its own limit"
                                        : members + " households bidding their own limit")
                                + " (reference bid)")
                .put("i6_volume_for_agents", "blocked (R3)")
                .put("forecast_error_model", randomness.forecastModel())
                .put("settlement", settlement(randomness).label());
        if (forecastOn) {
            record.put("forecast_errors", forecastJson(randomness.forecastParams()));
        }
        return record.put("seasons", experiment.seasons().stream().map(Enum::name).toList())
                .put("markets", List.of(MarketType.REFERENCE.name()))
                .put("scenarios", experiment.mainScenarios().stream().map(Enum::name).toList())
                .put("input_data", RunRecord.inputs(config.dataDir(), experiment.seasons(), z));
    }

    /** Households per resource class of a composition, for run.json. */
    private static Map<String, Object> classCounts(Composition z) {
        Map<String, Object> counts = new java.util.LinkedHashMap<>();
        for (String resourceClass : CLASSES) counts.put(resourceClass, z.count(resourceClass));
        return counts;
    }

    /** Settlement of the market: from the setup with forecast errors, otherwise GRID. */
    private static QuantitySettlement settlement(Randomness randomness) {
        return randomness.forecastModel() == ForecastErrorModel.ON ? randomness.settlement() : QuantitySettlement.GRID;
    }

    /**
     * Field "manipulator" of run.json (R8): household, EEG group, f, w, behavior, fixed limits, x, step, L, U.
     * with two or more members, household, EEG group, f, w, L and U move into the list "households" (one
     * object per member, in the order of the group); the other fields appear once. With one member unchanged.
     */
    private static Map<String, Object> manipulatorJson(ManipulatorParams p, Withholding withholding,
            Composition z) {
        if (p == null) return null;
        List<Map<String, Object>> members = new ArrayList<>();
        for (String id : p.households()) {
            Participant household = CommunityFactory.community(z).stream().filter(h -> h.id().equals(id))
                    .findFirst().orElseThrow();
            double f = TruePriceModel.EEG_GROUPS.sellerCost(household);
            double w = TruePriceModel.EEG_GROUPS.buyerValue(household);
            ManipulatorLimits limits = ManipulatorLimits.of(p, f, w);
            Map<String, Object> member = new java.util.LinkedHashMap<>();
            member.put("household", id);
            boolean consumer = !household.isProsumer(); // no EEG group, no f, no L
            if (consumer) member.put("type", "consumer");
            member.put("eeg_group", consumer ? null : TruePriceModel.eegGroup(household));
            member.put("f_eur_kwh", consumer ? null : f);
            member.put("w_eur_kwh", w);
            member.put("L", consumer ? null : limits.sell());
            member.put("U", limits.buy());
            members.add(member);
        }
        Map<String, Object> fixed = new java.util.LinkedHashMap<>();
        fixed.put("on", p.fixedLimit());
        fixed.put("limit_sell", p.sellLimit());
        fixed.put("limit_buy", p.buyLimit());
        boolean single = members.size() == 1;
        Map<String, Object> json = new java.util.LinkedHashMap<>();
        if (single) {
            Map<String, Object> only = members.get(0);
            for (String key : List.of("household", "type", "eeg_group", "f_eur_kwh", "w_eur_kwh")) {
                if (only.containsKey(key)) json.put(key, only.get(key));
            }
        } else {
            json.put("households", members);
        }
        json.put("behavior", p.behavior().name().toLowerCase(Locale.ROOT));
        json.put("reference_bid", "own_limit");
        json.put("fixed_limits", fixed);
        json.put("x", p.x());
        json.put("step", p.step());
        if (single) {
            json.put("L", members.get(0).get("L"));
            json.put("U", members.get(0).get("U"));
        }
        if (p.trigger() != null) json.put("trigger", p.trigger().text()); // only with --behavior trigger
        if (p.priceCondition() != null) { // instead of "trigger"
            Map<String, Object> condition = new java.util.LinkedHashMap<>();
            condition.put("delta_sell", p.priceCondition().deltaSell());
            condition.put("delta_buy", p.priceCondition().deltaBuy());
            json.put("price_condition", condition);
        }
        if (p.behavior() == ManipulatorParams.Behavior.TRIGGER) json.put("depth", p.triggerDepth().text());
        if (p.buyTrigger() != null) json.put("trigger_buy", p.buyTrigger().text()); // only with the switch
        if (withholding.active()) { // only with --withhold
            Map<String, Object> withheld = new java.util.LinkedHashMap<>();
            withheld.put("share", withholding.share());
            withheld.put("role", withholding.roleToken());
            json.put("withhold", withheld);
        }
        return json;
    }

    private static final List<String> FORECAST_PARAMETERS = List.of("--sigma-pv-common-short",
            "--sigma-pv-individual-short", "--sigma-load-short", "--rho-pv-hour", "--rho-load-hour");
    private static final Set<String> RANDOMNESS_OPTIONS = Set.of("--seeds", "--forecast-errors", "--settlement",
            "--sigma-pv-common-short", "--sigma-pv-individual-short", "--sigma-load-short", "--rho-pv-hour",
            "--rho-load-hour");

    /**
     * Seeds and forecast error model of one invocation.
     *
     * @param forecastParams null unless the forecast error model is ON
     * @param settlement     settlement of quantity differences; null unless the forecast error model is ON
     */
    record Randomness(List<Long> seeds, ForecastErrorModel forecastModel, ForecastErrorParams forecastParams,
            QuantitySettlement settlement) {
        Randomness {
            seeds = List.copyOf(seeds);
        }

        ForecastSetup forecastSetup(long seed) {
            return forecastModel == ForecastErrorModel.ON ? ForecastSetup.on(forecastParams, seed, settlement)
                    : ForecastSetup.OFF;
        }
    }

    /** Forecast error parameters for run.json; sigma for the short horizon, rho per hour and per 15 min. */
    static Map<String, Object> forecastJson(ForecastErrorParams p) {
        if (p == null) return null;
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("sigma_pv_common_short", p.sigmaPvCommonShort());
        m.put("sigma_pv_individual_short", p.sigmaPvIndividualShort());
        m.put("sigma_load_short", p.sigmaLoadShort());
        m.put("rho_pv_hour", p.rhoPvHour());
        m.put("rho_load_hour", p.rhoLoadHour());
        m.put("rho_pv_15min", ForecastErrorParams.quarterHourRho(p.rhoPvHour()));
        m.put("rho_load_15min", ForecastErrorParams.quarterHourRho(p.rhoLoadHour()));
        m.put("horizon", "short (bid shortly before the slot), fixed sigma");
        m.put("heat_pump", "without error; shift with actual PV (simplification)");
        m.put("battery", "variant (b): bid from forecast, operation regulates to actual values");
        return m;
    }

    /**
     * Seeds are required (ties are broken by lot). Forecast error model optional: with
     * {@code --forecast-errors on} the five parameters and {@code --settlement grid} are required.
     */
    static Randomness parseRandomness(List<String> argv) {
        List<Long> seeds = null;
        ForecastErrorModel forecastModel = ForecastErrorModel.OFF;
        Map<String, Double> forecastValues = new java.util.HashMap<>();
        QuantitySettlement settlement = null;
        for (int i = 0; i < argv.size(); i++) {
            String arg = argv.get(i);
            if ("--forecast-errors".equals(arg)) {
                forecastModel = switch (normalize(requireValue(argv, ++i, arg))) {
                    case "ON" -> ForecastErrorModel.ON;
                    case "OFF" -> ForecastErrorModel.OFF;
                    default -> throw new IllegalArgumentException("Unknown forecast error model: " + argv.get(i));
                };
            } else if (FORECAST_PARAMETERS.contains(arg)) {
                String raw = requireValue(argv, ++i, arg);
                try {
                    forecastValues.put(arg, Double.parseDouble(raw));
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Invalid value for " + arg + ": " + raw);
                }
            } else if ("--settlement".equals(arg)) {
                settlement = switch (normalize(requireValue(argv, ++i, arg))) {
                    case "GRID" -> QuantitySettlement.GRID;
                    default -> throw new IllegalArgumentException("Unknown settlement (available: grid): " + argv.get(i));
                };
            } else if ("--seeds".equals(arg)) {
                if (seeds != null) throw new IllegalArgumentException("Give --seeds only once.");
                seeds = parseSeeds(requireValue(argv, ++i, arg));
            }
        }
        if (seeds == null) {
            throw new IllegalArgumentException("--seeds is required (ties are broken by lot).");
        }
        if (forecastModel == ForecastErrorModel.OFF) {
            if (!forecastValues.isEmpty() || settlement != null) {
                throw new IllegalArgumentException(
                        "Forecast error parameters and --settlement need --forecast-errors on.");
            }
            return new Randomness(seeds, ForecastErrorModel.OFF, null, null);
        }
        for (String name : FORECAST_PARAMETERS) {
            if (!forecastValues.containsKey(name)) {
                throw new IllegalArgumentException("--forecast-errors on needs " + name + " (no default values).");
            }
        }
        if (settlement == null) {
            throw new IllegalArgumentException("--forecast-errors on needs --settlement grid (settlement not decided, "
                    + "no default).");
        }
        ForecastErrorParams params = new ForecastErrorParams(forecastValues.get("--sigma-pv-common-short"),
                forecastValues.get("--sigma-pv-individual-short"), forecastValues.get("--sigma-load-short"),
                forecastValues.get("--rho-pv-hour"), forecastValues.get("--rho-load-hour"));
        return new Randomness(seeds, forecastModel, params, settlement);
    }

    /** "7", "1-10" or "1-3,7"; non-negative, no duplicates, order kept. */
    private static List<Long> parseSeeds(String raw) {
        List<Long> result = new ArrayList<>();
        for (String token : split(raw)) {
            int dash = token.indexOf('-', 1);
            long first;
            long last;
            try {
                first = Long.parseLong(dash < 0 ? token : token.substring(0, dash).trim());
                last = dash < 0 ? first : Long.parseLong(token.substring(dash + 1).trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid seed: " + token);
            }
            if (first < 0 || last < first) throw new IllegalArgumentException("Invalid seed range: " + token);
            for (long seed = first; seed <= last; seed++) {
                if (result.contains(seed)) throw new IllegalArgumentException("Duplicate seed: " + seed);
                result.add(seed);
            }
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Missing seed.");
        return result;
    }

    private static String requireValue(List<String> argv, int index, String option) {
        if (index >= argv.size() || argv.get(index).isBlank() || argv.get(index).startsWith("--")) {
            throw new IllegalArgumentException("Missing value for " + option);
        }
        return argv.get(index);
    }

    private static List<Season> parseSeasons(String raw) {
        if ("ALL".equals(normalize(raw))) return List.of(Season.values());
        return split(raw).stream().map(token -> Season.valueOf(normalize(token))).toList();
    }

    private static List<String> split(String raw) {
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(token -> !token.isBlank())
                .toList();
    }

    private static String normalize(String token) {
        return token.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private static String runSummaryText(ExperimentConfig experiment, long runtimeMillis, List<DailyResult> daily) {
        return String.format(Locale.US, """
                Robust LEM Experiment Run Summary
                =================================
                Experiment: %s
                Runtime seconds: %.3f

                Rows generated:
                - weekly scenario results: %d
                """, experiment.describe(), runtimeMillis / 1000.0, daily.size());
    }

    private static void printSummary(SimulationConfig config, ExperimentConfig experiment, List<Participant> participants,
            List<DailyResult> results, long runtimeMillis) {
        long hp = participants.stream().filter(Participant::hasHeatPump).count();
        long batteries = participants.stream().filter(Participant::hasBattery).count();
        System.out.printf("Robust LEM simulation complete: %d participants (%d heat pumps, %d batteries).%n",
                participants.size(), hp, batteries);
        System.out.println("Experiment: " + experiment.describe());
        System.out.println("Output directory: " + config.outputDir().toAbsolutePath());
        System.out.println("Season    Week start   Market                 Scenario                  Welfare   FGP      Volume  Match");
        for (DailyResult r : results) System.out.printf(Locale.US, "%-9s %-12s %-22s %-25s %7.3f %7.3f %7.2f %5.1f%%%n",
                r.season().label(), r.season().weekStart(), r.marketType().label(), r.scenario().label(),
                r.socialWelfareEUR(), r.participantUtilityEUR(), r.lemVolumeKWh(), r.matchRate() * 100.0);
        System.out.printf(Locale.US, "Runtime: %.3f seconds.%n", runtimeMillis / 1000.0);
    }

    private static void printUsage() {
        System.out.println("""
                Robust LEM simulation options:
                  --preset smoke|lean_main   (smoke: summer week only; default lean_main: all four weeks)
                  --data <path>
                  --output <path>
                  --seasons WINTER,SPRING,SUMMER,AUTUMN|all
                  --seeds 7 | 1-10 or 1-3,7   (required: one sub-directory seed_NNNN per seed)
                  --manipulator P11 --behavior never|always|adaptive|trigger   (R8: one manipulating prosumer between
                                            MA households, or a group P02,P06,P14 without spaces, each deciding alone
                                            with the same values; runs MA_REFERENCE, R8_MANIPULATOR and R8_OWN_LIMIT)
                    [--fixed-limit on|off]
                  --trigger "<rule>"   (only with --behavior trigger, required: in which slots the bid goes beyond the
                                            own limit. One condition signal:from-to (from <= value < to) or two joined by
                                            + (both) or / (first decides if its signal is known, else the second); signals:
                                            hour, forecast, role, price_before, price_previous_day, last_served,
                                            own_error, bids_before; always in quotes, e.g. "price_before:0.10-0.25+hour:9-16")
                  --trigger-buy "<rule>"   (only with --behavior trigger, optional: own rule for the buyer role, same
                                            form as --trigger; without it --trigger decides for both roles; the depth is shared)
                  --price-condition <Delta_sell>,<Delta_buy>   (only with --behavior trigger, instead of --trigger and
                                            --trigger-buy; EUR/kWh, each 0 to 0.25, e.g. 0.03,0.05: the seller bids beyond f
                                            if p - f >= Delta_sell, the buyer beyond w if w - p >= Delta_buy;
                                            p = clearing price of the slot before, no trade = no)
                  --depth limit|fixed:<EUR/kWh>|price_before|moving   (only with --behavior trigger, default limit:
                                            how far beyond the own limit; fixed:d = f-d / w+d with d above 0)
                  --raw-data off|manipulator|all   (single_bids.csv per seed, one row per active
                                            or withheld bid; manipulated = price or quantity deviation;
                                            manipulator = bids of the manipulator only, needs --manipulator; default off)
                  --withhold <share 0..1> --withhold-role sell|buy   (only together, only with
                                            --manipulator (one household or a group) with --behavior always --fixed-limit off:
                                            in this role the bid quantity is q * (1 - share); share 0 = control)
                  --public on|off   (public.csv per seed, one row per scenario, season and
                                            slot with trade flag, clearing price and active bid counts; default off)
                  --composition z0|z1|z2|z3|z4   (default z0: household mix of the community;
                                            PVHPB/PVHP/PVonly/ConsHP/ConsOnly: z0 10/6/6/8/3, z1 7/5/4/12/5, z2 5/3/3/16/6,
                                            z3 13/8/7/4/1, z4 2/2/1/20/8; --manipulator is checked against the chosen community)
                  --forecast-errors on|off  (on: bid from the forecast; needs all of)
                    --sigma-pv-common-short S --sigma-pv-individual-short S --sigma-load-short S
                    --rho-pv-hour R --rho-load-hour R   (sigma: short horizon; rho per hour, internally rho^0.25)
                    --settlement grid        (quantity differences via the grid at normal prices, no penalty)

                Default: --preset lean_main
                """);
    }

    /**
     * @param composition from {@code --composition}; Z0 without it
     * @param manipulator R8 manipulator from {@code --manipulator}; null without it
     * @param withholding from {@code --withhold}; {@link Withholding#NONE} without it
     */
    record RuntimeConfig(SimulationConfig simulationConfig, ExperimentConfig experimentConfig,
            Randomness randomness, ManipulatorParams manipulator, RawDataMode rawData,
            boolean publicData, Withholding withholding, Composition composition) { }
}
