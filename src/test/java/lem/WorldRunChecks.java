package lem;

import lem.model.ManipulationScenario;
import lem.model.Season;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The market sets
 * the main case (reference market with the clearing, EEG groups, all households MA, lot, settlement GRID; forecast
 * errors optional with --forecast-errors on) and rejects contradicting options with a clear message instead
 * of overriding them silently.
 */
public final class WorldRunChecks {
    private static final Set<String> METADATA = Set.of("run_config_used.json", "run_summary.txt", "run.json");

    private WorldRunChecks() { }

    public static void run(Path data) throws Exception {
        checkParsing();
        checkForecastParsing();
        Path root = Files.createTempDirectory("lem-world-checks");
        PrintStream out = System.out;
        try {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            checkForecastRun(data, root, out);
            System.setOut(out);
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            Path baseline = runMain(root.resolve("baseline"), "--data", data.toString(), "--seasons", "SPRING", "--seeds", "3,4");
            Path again = runMain(root.resolve("baseline_again"), "--data", data.toString(), "--seasons", "SPRING",
                    "--seeds", "3");
            Path autumn = runMain(root.resolve("autumn"), "--data", data.toString(), "--seasons", "autumn", "--seeds", "1");
            System.setOut(out);

            // TC3: autumn week seed 1 in Market: 672 slots, trade, prices inside the corridor, run.json names AUTUMN.
            Path autumnIntervals = autumn.resolve("seed_0001").resolve("interval_metrics.csv");
            check(Files.readAllLines(autumnIntervals, StandardCharsets.UTF_8).size() - 1 == 672,
                    "Autumn week: 672 interval rows expected.");
            checkPrices(autumnIntervals);
            String autumnJson = Files.readString(autumn.resolve("seed_0001").resolve("run.json"), StandardCharsets.UTF_8);
            check(autumnJson.contains("AUTUMN"), "run.json of the autumn week must name AUTUMN. Found:\n" + autumnJson);

            check(names(baseline).equals(List.of("seed_0003", "seed_0004")), "The market writes one directory per seed.");
            Path r3 = baseline.resolve("seed_0003");
            check(sameFiles(r3, again.resolve("seed_0003")), "Market: the same seed twice is byte-identical.");
            check(!sameFiles(r3, baseline.resolve("seed_0004")), "Market: another seed changes the results.");
            check(!Files.exists(r3.resolve("charts")) && Files.exists(r3.resolve("interval_metrics.csv")),
                    "the market writes CSV only.");

            String json = Files.readString(r3.resolve("run.json"), StandardCharsets.UTF_8);
            for (String expected : List.of("\"seed\": 3,", "\"clearing_rules\": \"STANDARD\"",
                    "\"min_quantity_kwh\": 0.001", "\"true_price_model\": \"EEG_GROUPS\"", "\"group\": 3",
                    "\"remuneration_eur_kwh\": 0.0794", "\"tie_break\": \"RANDOM\"", "\"manipulator\": null",
                    "\"forecast_error_model\": \"OFF\"", "\"settlement\": \"GRID\"", "\"i6_volume_for_agents\"",
                    "\"scenario\": \"MA_REFERENCE", "\"others\": \"MA (upstream")) {
                check(json.contains(expected), "run.json of the market must contain " + expected + ". Found:\n" + json);
            }
            checkPrices(r3.resolve("interval_metrics.csv"));
            checkAgainstDirectRun(data, r3.resolve("interval_metrics.csv"), 3L);
        } finally {
            System.setOut(out);
            deleteRecursively(root);
        }
    }

    private static void checkParsing() {
        Main.RuntimeConfig baseline = Main.parseArgs(new String[] {"--seeds", "3"});
        check(baseline.experimentConfig().mainScenarios().equals(List.of(ManipulationScenario.MA_REFERENCE)),
                "the market without manipulator runs the reference run only.");
        check(baseline.randomness().seeds().equals(List.of(3L)), "the market breaks ties by lot with the given seed.");
        check(Main.parseArgs(new String[] {"--seeds", "1"}).experimentConfig().seasons().size() == 4,
                "Without --seasons the default preset runs four weeks.");

        // TC1 (C4): autumn is the last entry (the lot depends on the ordinal).
        check(Season.AUTUMN.ordinal() == 3, "Season.AUTUMN must have ordinal 3 (the lot depends on the ordinal).");
        check(Season.AUTUMN.weekStart().equals(java.time.LocalDate.of(2019, 10, 14)), "The autumn week starts on 14.10.2019.");

        // TC2 (C1): standard weeks.
        List<Season> all4 = List.of(Season.WINTER, Season.SPRING, Season.SUMMER, Season.AUTUMN);
        check(Main.parseArgs(new String[] {"--seeds", "1"}).experimentConfig().seasons().equals(all4),
                "the market without --seasons: four weeks.");
        check(Main.parseArgs(new String[] {"--seeds", "1", "--seasons", "winter,spring,summer"})
                .experimentConfig().seasons().equals(List.of(Season.WINTER, Season.SPRING, Season.SUMMER)),
                "With --seasons winter,spring,summer: three.");
        check(Main.parseArgs(new String[] {"--seeds", "1", "--seasons", "all"})
                .experimentConfig().seasons().equals(all4), "With --seasons all: four.");
        check(Main.parseArgs(new String[] {"--seeds", "1", "--preset", "smoke"})
                .experimentConfig().seasons().equals(List.of(Season.SUMMER)), "With --preset smoke: summer only.");
        String[][] errors = {
                {"--world", "market"},
                {"--seeds", "3", "--tie-break", "list_order"},
                {"--seeds", "3", "--markets", "REFERENCE"},
                {"--seeds", "3", "--scenarios", "MA_REFERENCE"},
                {"--seeds", "3", "--diagnostics", "all"},
                {"--seeds", "3", "--outputs", "svg"},
                {"--world", "xyz"},
                {"--world"}};
        for (String[] args : errors) {
            try {
                Main.parseArgs(args);
                throw new AssertionError("Contradicting options must be rejected: " + Arrays.toString(args));
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage() != null && !expected.getMessage().isBlank(),
                        "The rejection must explain itself: " + Arrays.toString(args));
            }
        }
    }

    private static final String[] FORECAST_FLAGS = {"--sigma-pv-common-short", "--sigma-pv-individual-short",
            "--sigma-load-short", "--rho-pv-hour", "--rho-load-hour"};
    /** Main case of sigma_load 0.5, rho_load 0, sigma_PV 0.1*sqrt(0.9) / 0.1*sqrt(0.1), rho_PV 0.8. */
    private static final String[] FORECAST_MAIN = {"0.0948683298050514", "0.0316227766016838", "0.5", "0.8", "0"};

    /** args: the market with errors; {@code skip} = index of a left-out parameter (0-4), 5 = --settlement, 6 = seed. */
    private static String[] forecastArgs(int skip, String... extra) {
        List<String> a = new ArrayList<>();
        if (skip != 6) a.addAll(List.of("--seeds", "3"));
        a.addAll(List.of("--forecast-errors", "on"));
        for (int i = 0; i < 5; i++) if (i != skip) a.addAll(List.of(FORECAST_FLAGS[i], FORECAST_MAIN[i]));
        if (skip != 5) a.addAll(List.of("--settlement", "grid"));
        a.addAll(Arrays.asList(extra));
        return a.toArray(String[]::new);
    }

    /** the market accepts the forecast errors with all required values and rejects missing ones. */
    static void checkForecastParsing() {
        Main.RuntimeConfig on = Main.parseArgs(forecastArgs(-1));
        check(on.randomness().forecastModel() == lem.forecast.ForecastErrorModel.ON,
                "The market accepts --forecast-errors on.");
        lem.forecast.ForecastErrorParams p = on.randomness().forecastParams();
        check(p.sigmaPvCommonShort() == 0.0948683298050514 && p.sigmaPvIndividualShort() == 0.0316227766016838
                        && p.sigmaLoadShort() == 0.5 && p.rhoPvHour() == 0.8 && p.rhoLoadHour() == 0.0,
                "the five parameters arrive unchanged, found " + p);
        check(on.randomness().settlement() == lem.market.QuantitySettlement.GRID
                        && on.randomness().seeds().equals(List.of(3L)),
                "settlement and seed are kept.");
        check(on.randomness().forecastSetup(3L).active() && on.randomness().forecastSetup(3L).seed() == 3L,
                "the setup for the seed is active.");
        Main.RuntimeConfig off = Main.parseArgs(new String[] {"--seeds", "3", "--forecast-errors", "off"});
        check(!off.randomness().forecastSetup(3L).active(), "--forecast-errors off = no forecast setup.");
        check(!Main.parseArgs(new String[] {"--seeds", "3"}).randomness().forecastSetup(3L).active(),
                "without the switch no forecast setup.");
        for (int skip = 0; skip <= 6; skip++) {
            String part = skip < 5 ? FORECAST_FLAGS[skip] : skip == 5 ? "needs --settlement grid" : "--seeds is required";
            try {
                Main.parseArgs(forecastArgs(skip));
                throw new AssertionError("missing item " + skip + " must be rejected.");
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage() != null && expected.getMessage().contains(part),
                        "rejection of item " + skip + " must name '" + part + "', found "
                                + expected.getMessage());
            }
        }
        try {
            Main.parseArgs(new String[] {"--seeds", "3", "--forecast-errors", "off", "--sigma-load-short",
                    "0.5"});
            throw new AssertionError("off with parameters must be rejected.");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("need --forecast-errors on"),
                    "message of off with parameters, found " + expected.getMessage());
        }
    }

    /**
     * summer, seed 1, main case. Bids differ from actual quantities for every household
     * with PV (in memory; the columns follow in part 2), weekly_metrics.csv differs from the error-free run, run.json
     * names model, parameters and settlement.
     */
    static void checkForecastRun(Path data, Path root, PrintStream report) throws Exception {
        Path on = runMain(root.resolve("fc_on"), "--data", data.toString(), "--seasons", "summer", "--seeds", "1", "--forecast-errors", "on", FORECAST_FLAGS[0], FORECAST_MAIN[0], FORECAST_FLAGS[1],
                FORECAST_MAIN[1], FORECAST_FLAGS[2], FORECAST_MAIN[2], FORECAST_FLAGS[3], FORECAST_MAIN[3],
                FORECAST_FLAGS[4], FORECAST_MAIN[4], "--settlement", "grid");
        Path off = runMain(root.resolve("fc_off"), "--data", data.toString(), "--seasons", "summer", "--seeds", "1", "--forecast-errors", "off");
        String weeklyOn = Files.readString(on.resolve("seed_0001").resolve("weekly_metrics.csv"), StandardCharsets.UTF_8);
        String weeklyOff = Files.readString(off.resolve("seed_0001").resolve("weekly_metrics.csv"), StandardCharsets.UTF_8);
        // only the common columns count (with errors four sham offer columns follow); the counter-test
        // with all sigma = 0 must make this comparison fail, else it would say nothing.
        check(sharedColumnsDiffer(weeklyOn, weeklyOff),
                "weekly_metrics.csv with errors must differ from the run without in the common columns.");
        String[] zero = {"--data", data.toString(), "--seasons", "summer", "--seeds", "1",
                "--forecast-errors", "on", FORECAST_FLAGS[0], "0", FORECAST_FLAGS[1], "0", FORECAST_FLAGS[2], "0",
                FORECAST_FLAGS[3], "0", FORECAST_FLAGS[4], "0", "--settlement", "grid"};
        Path zeroRun = runMain(root.resolve("fc_zero"), zero);
        String weeklyZero = Files.readString(zeroRun.resolve("seed_0001").resolve("weekly_metrics.csv"),
                StandardCharsets.UTF_8);
        check(!sharedColumnsDiffer(weeklyZero, weeklyOff),
                "with all sigma = 0 the common columns must equal the run without errors.");
        checkFakeColumns(weeklyOn, weeklyOff, weeklyZero, data, root);
        String json = Files.readString(on.resolve("seed_0001").resolve("run.json"), StandardCharsets.UTF_8);
        for (String expected : List.of("\"forecast_error_model\": \"ON\"", "\"settlement\": \"GRID\"", "\"seed\": 1,",
                "\"sigma_load_short\": 0.5", "\"rho_load_15min\": 0.0", "\"rho_load_hour\": 0.0",
                "\"rho_pv_hour\": 0.8", "\"sigma_pv_common_short\": 0.0948683298050514",
                "\"sigma_pv_individual_short\": 0.0316227766016838", "\"rho_pv_15min\"")) {
            check(json.contains(expected), "run.json must contain " + expected + ". Found:\n" + json);
        }
        String jsonOff = Files.readString(off.resolve("seed_0001").resolve("run.json"), StandardCharsets.UTF_8);
        check(jsonOff.contains("\"forecast_error_model\": \"OFF\"") && jsonOff.contains("\"settlement\": \"GRID\"")
                        && !jsonOff.contains("forecast_errors") && !jsonOff.contains("placeholder"),
                "without errors run.json keeps its fields and gets no new ones. Found:\n" + jsonOff);

        // In memory: same wiring as Main (EEG groups, MA, the market with GRID), main case parameters.
        lem.model.Season season = lem.model.Season.SUMMER;
        lem.data.PvProfile pv = lem.data.PvProfile.loadWeek(data.resolve(lem.config.SimulationConfig.PV_FILE),
                season.weekStart());
        DailySimulation simulation = new DailySimulation(lem.data.CommunityFactory.community(lem.data.Composition.Z0),
                lem.data.BaseLoadProfile.load(data.resolve(lem.config.SimulationConfig.BASELOAD_FILE)),
                java.util.Map.of(season, pv),
                lem.data.HeatPumpProfile.load(data.resolve(lem.config.SimulationConfig.HEAT_PUMP_FILE)),
                lem.model.TruePriceModel.EEG_GROUPS,
                Main.parseArgs(forecastArgs(-1)).randomness().forecastSetup(1L));
        lem.model.DailyResult run = simulation.runWithStrategy(season,
                new lem.market.ReferenceMarket(1L, null, lem.market.QuantitySettlement.GRID),
                ManipulationScenario.MA_REFERENCE, Set.of(), lem.strategy.MaBackgroundStrategy::new);
        java.util.Map<String, Integer> differing = new java.util.TreeMap<>();
        for (lem.model.IntervalResult interval : run.intervals()) {
            for (lem.model.TrueType t : interval.trueTypes()) {
                if (t.participant().pvNominalPowerKW() > 0) differing.putIfAbsent(t.participant().id(), 0);
                for (lem.model.Bid b : interval.bids()) {
                    if (b.participantId().equals(t.participant().id())
                            && (b.role() != t.role() || b.trueQuantityKWh() != t.quantityKWh())) {
                        differing.merge(t.participant().id(), 1, Integer::sum);
                    }
                }
            }
        }
        check(!differing.isEmpty(), "the community has households with PV.");
        for (var entry : differing.entrySet()) {
            check(entry.getValue() > 0, "household " + entry.getKey()
                    + " has PV but no slot where the forecast bid differs from the actual quantity.");
        }
        report.println("households with PV " + differing.size() + ", slots with forecast != actual per household: "
                + differing);
    }

    private static final List<String> FAKE_COLUMNS = List.of("sham_offers_count", "sham_offers_reported_kwh",
            "sham_offers_traded_kwh", "sham_offers_trade_share");

    /** True if any row differs in the columns the shorter file has; both files need the same number of rows. */
    private static boolean sharedColumnsDiffer(String a, String b) {
        String[] la = a.split("\\R"), lb = b.split("\\R");
        check(la.length == lb.length && la.length > 1, "both weekly files need the same number of rows.");
        int columns = Math.min(la[0].split(";", -1).length, lb[0].split(";", -1).length);
        for (int i = 0; i < la.length; i++) {
            String[] ca = la[i].split(";", -1), cb = lb[i].split(";", -1);
            for (int c = 0; c < columns; c++) if (!ca[c].equals(cb[c])) return true;
        }
        return false;
    }

    /** sham offer columns only with errors in the market; zero for all sigma = 0. */
    private static void checkFakeColumns(String weeklyOn, String weeklyOff, String weeklyZero, Path data, Path root)
            throws Exception {
        String[] on = weeklyOn.split("\\R"), off = weeklyOff.split("\\R"), zero = weeklyZero.split("\\R");
        List<String> header = Arrays.asList(on[0].split(";", -1));
        check(header.subList(header.size() - 4, header.size()).equals(FAKE_COLUMNS) && header.size() == 46,
                "four sham offer columns at the end of the header, found " + on[0]);
        check(off[0].split(";", -1).length == 42 && !off[0].contains("sham_offers"),
                "without errors the header stays (42 columns), found " + off[0]);
        check(zero[0].equals(on[0]), "all sigma = 0 has the same header as the main case.");
        int scenario = header.indexOf("scenario");
        int count = header.indexOf("sham_offers_count");
        boolean found = false;
        for (String line : Arrays.asList(on).subList(1, on.length)) {
            String[] c = line.split(";", -1);
            if (c[scenario].equals("MA_Reference")) {
                found = true;
                check(Integer.parseInt(c[count]) > 0, "sham offers > 0 in MA_Reference, found " + c[count]);
                double share = Double.parseDouble(c[count + 3]);
                check(Double.parseDouble(c[count + 2]) <= Double.parseDouble(c[count + 1]) + 1e-9 && share >= 0 && share <= 1,
                        "traded <= reported and share in 0..1 in " + line);
            }
        }
        check(found, "MA_Reference row in weekly_metrics.csv.");
        for (String line : Arrays.asList(zero).subList(1, zero.length)) {
            String[] c = line.split(";", -1);
            for (int i = count; i < count + 4; i++) {
                check(Double.parseDouble(c[i]) == 0.0, "all sigma = 0 gives 0 sham offers, found " + line);
            }
        }
    }

    /** Clearing prices of the market lie in the corridor and move (MA), unlike the constant 0.22 of UNIFORM. */
    private static void checkPrices(Path intervals) throws IOException {
        List<String> lines = Files.readAllLines(intervals, StandardCharsets.UTF_8);
        List<String> header = Arrays.asList(lines.get(0).split(";", -1));
        int price = header.indexOf("clearing_price_eur_per_kwh");
        int trade = header.indexOf("local_trade_occurred");
        int scenario = header.indexOf("scenario");
        check(price >= 0 && trade >= 0, "interval_metrics.csv must have the price and trade columns.");
        Set<String> prices = new HashSet<>();
        int trades = 0;
        for (String line : lines.subList(1, lines.size())) {
            String[] cells = line.split(";", -1);
            check(cells[scenario].equals("MA_Reference"), "the market labels its run MA_Reference, never Truthful; found "
                    + cells[scenario] + ".");
            if (!Boolean.parseBoolean(cells[trade])) continue;
            trades++;
            double p = Double.parseDouble(cells[price]);
            check(p >= 0.077 - 1e-9 && p <= 0.36 + 1e-9, "Market: clearing price " + p + " outside the corridor.");
            prices.add(cells[price]);
        }
        check(trades > 0 && prices.size() > 5, "Market: prices must move with MA (" + prices.size() + " prices).");
    }

    /**
     * The CSV of Main in the market must match a run built directly from the parts (EEG groups, MA, the upstream
     * clearing, lot with the seed): local volume, clearing price and welfare per slot. Catches a Main that writes the
     * right run.json but wires a wrong part (e.g. wrong true prices or list order).
     */
    private static void checkAgainstDirectRun(Path data, Path intervals, long seed) throws Exception {
        lem.data.BaseLoadProfile baseLoad = lem.data.BaseLoadProfile.load(data.resolve(lem.config.SimulationConfig.BASELOAD_FILE));
        lem.data.HeatPumpProfile heatPump = lem.data.HeatPumpProfile.load(data.resolve(lem.config.SimulationConfig.HEAT_PUMP_FILE));
        lem.model.Season season = lem.model.Season.SPRING;
        lem.data.PvProfile pv = lem.data.PvProfile.loadWeek(data.resolve(lem.config.SimulationConfig.PV_FILE), season.weekStart());
        DailySimulation simulation = new DailySimulation(lem.data.CommunityFactory.community(lem.data.Composition.Z0), baseLoad,
                java.util.Map.of(season, pv), heatPump, lem.model.TruePriceModel.EEG_GROUPS,
                lem.forecast.ForecastSetup.OFF);
        lem.model.DailyResult direct = simulation.runWithStrategy(season,
                new lem.market.ReferenceMarket(seed, null, lem.market.QuantitySettlement.GRID),
                ManipulationScenario.MA_REFERENCE, Set.of(), lem.strategy.MaBackgroundStrategy::new);
        List<String> lines = Files.readAllLines(intervals, StandardCharsets.UTF_8);
        List<String> header = Arrays.asList(lines.get(0).split(";", -1));
        int slotCol = header.indexOf("slot"), volume = header.indexOf("local_volume_kwh"),
                price = header.indexOf("clearing_price_eur_per_kwh"), welfare = header.indexOf("social_welfare_eur");
        check(lines.size() - 1 == direct.intervals().size(), "One CSV row per slot.");
        for (String line : lines.subList(1, lines.size())) {
            String[] c = line.split(";", -1);
            lem.model.IntervalResult r = direct.intervals().get(Integer.parseInt(c[slotCol]));
            check(Math.abs(Double.parseDouble(c[volume]) - r.localVolumeKWh()) <= 5e-7
                            && Math.abs(Double.parseDouble(c[welfare]) - r.socialWelfareEUR()) <= 5e-7
                            && (c[price].isEmpty() ? Double.isNaN(r.clearingPriceEURPerKWh())
                                    : Math.abs(Double.parseDouble(c[price]) - r.clearingPriceEURPerKWh()) <= 5e-7),
                    "Main in the market must equal the directly built main case in slot " + r.slot() + ".");
        }
    }

    private static Path runMain(Path output, String... args) throws Exception {
        List<String> all = new ArrayList<>(List.of("--output", output.toString()));
        all.addAll(Arrays.asList(args));
        Main.main(all.toArray(String[]::new));
        return output;
    }

    private static List<String> names(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isDirectory).map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private static boolean sameFiles(Path a, Path b) throws IOException {
        List<Path> fa = files(a);
        List<Path> fb = files(b);
        if (!fa.stream().map(a::relativize).toList().equals(fb.stream().map(b::relativize).toList())) return false;
        for (int i = 0; i < fa.size(); i++) if (!Arrays.equals(Files.readAllBytes(fa.get(i)), Files.readAllBytes(fb.get(i)))) return false;
        return true;
    }

    private static List<Path> files(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).filter(p -> !METADATA.contains(p.getFileName().toString()))
                    .sorted(Comparator.comparing(Path::toString)).toList();
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
