package lem.strategy.r8;

import lem.DailySimulation;
import lem.Main;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.forecast.ForecastSetup;
import lem.market.QuantitySettlement;
import lem.metrics.PriceSetters;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;
import lem.observation.MarketHistory;
import lem.strategy.BidStrategy;
import lem.strategy.MaBackgroundStrategy;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * part 2: outputs under forecast errors (C5 to C8, TC5, TC6). Main case parameters, the market,
 * P11 as manipulator. Counts of the checked rows and slots go to the report stream.
 */
public final class ForecastOutputChecks {
    private static final String P11 = R8ManipulatorChecks.P11;
    private static final List<Season> WEEKS = List.of(Season.WINTER, Season.SPRING, Season.SUMMER);
    private static final Set<String> METADATA = Set.of("run_config_used.json", "run_summary.txt", "run.json");
    private static final String[] FORECAST_ARGS = {"--forecast-errors", "on", "--sigma-pv-common-short",
            "0.0948683298050514", "--sigma-pv-individual-short", "0.0316227766016838", "--sigma-load-short", "0.5",
            "--rho-pv-hour", "0.8", "--rho-load-hour", "0", "--settlement", "grid"};

    private ForecastOutputChecks() { }

    public static void run(Path data, PrintStream report) throws Exception {
        Path root = Files.createTempDirectory("lem-forecast-outputs");
        try {
            checkSamePrognoses(data, root, report);   // C5, TC5
            checkReplay(data, report);                // C6, TC5
            checkDecomposition(data, root, report);   // C7, C8, TC6
            checkActualQuantity(data, root, report);
            checkTriggerLimits(data, report);
        } finally {
            deleteRecursively(root);
        }
    }

    // ---- C5: same random numbers --------------------------------------------------------------------------------

    private static void checkSamePrognoses(Path data, Path root, PrintStream report) throws Exception {
        Path a = runMain(root.resolve("c5_a"), data, "summer", "1", true, "always", "all");
        Path b = runMain(root.resolve("c5_b"), data, "summer", "1", true, "always", "all");
        Path other = runMain(root.resolve("c5_other"), data, "summer", "2", true, "always", "all");
        List<Path> files = files(a.resolve("seed_0001"));
        check(files.size() >= 5 && files.stream().anyMatch(p -> p.getFileName().toString().equals("single_bids.csv")),
                "the run writes single_bids.csv and the other CSV files.");
        for (Path file : files) {
            Path twin = b.resolve("seed_0001").resolve(a.resolve("seed_0001").relativize(file));
            check(Files.exists(twin) && Arrays.equals(Files.readAllBytes(file), Files.readAllBytes(twin)),
                    "same seed twice must give byte-identical " + file.getFileName());
        }
        check(!Arrays.equals(Files.readAllBytes(a.resolve("seed_0001").resolve("single_bids.csv")),
                        Files.readAllBytes(other.resolve("seed_0002").resolve("single_bids.csv"))),
                "another seed must change single_bids.csv.");

        List<String[]> rows = readCsv(a.resolve("seed_0001").resolve("single_bids.csv"));
        String[] header = rows.get(0);
        int sc = idx(header, "scenario"), slot = idx(header, "slot"), hh = idx(header, "household"),
                role = idx(header, "role"), fq = idx(header, "forecast_quantity_kwh"), aq = idx(header, "actual_quantity_kwh");
        Map<String, Map<String, String>> byScenario = new TreeMap<>();
        int differing = 0;
        for (String[] row : rows.subList(1, rows.size())) {
            if (!row[fq].equals(row[aq])) differing++;
            if (row[hh].equals(P11)) continue;
            byScenario.computeIfAbsent(row[sc], k -> new TreeMap<>()).put(row[slot] + "|" + row[hh] + "|" + row[role], row[fq]);
        }
        check(byScenario.keySet().equals(Set.of("MA_Reference", "Manipulator", "Own limit")),
                "three scenarios expected, found " + byScenario.keySet());
        Map<String, String> reference = byScenario.get("MA_Reference");
        check(!reference.isEmpty() && reference.equals(byScenario.get("Manipulator"))
                        && reference.equals(byScenario.get("Own limit")),
                "forecast quantity and role of every non-manipulator must be equal in the three scenarios.");
        check(differing > 0, "forecast_quantity_kwh differs from actual_quantity_kwh in some rows (else the test is empty).");
        report.println("single_bids.csv " + (rows.size() - 1) + " rows, " + reference.size()
                + " non-manipulator rows per scenario equal in 3 scenarios, " + differing + " rows with forecast != actual, "
                + files.size() + " files byte-identical for the same seed");
    }

    // ---- C6: MaReplay under forecast errors ---------------------------------------------------------------------

    /** MA wrapper: compares the replay of P11 with the MA state of P11 in every slot. */
    private static final class ReplayProbe implements BidStrategy {
        final MaBackgroundStrategy inner = new MaBackgroundStrategy();
        final Map<Integer, Boolean> replayEqual = new TreeMap<>();
        final Map<Integer, TrueType> forecastP11 = new TreeMap<>();
        /** Last own outcome in ownHistory as seen when bidding in the given slot (null if none yet). */
        final Map<Integer, lem.observation.OwnSlotOutcome> lastOwnSeenAt = new TreeMap<>();

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            List<Bid> bids = inner.createBids(types, scenario, forced, history);
            TrueType own = types.stream().filter(t -> t.participant().id().equals(P11)).findFirst().orElseThrow();
            var replay = MaReplay.household(history.observationFor(own));
            var ma = inner.household(P11);
            replayEqual.put(own.slot(), replay.price(Role.SELL) == ma.price(Role.SELL)
                    && replay.price(Role.BUY) == ma.price(Role.BUY));
            forecastP11.put(own.slot(), own);
            var ownHistory = history.observationFor(own).ownHistory();
            lastOwnSeenAt.put(own.slot(), ownHistory.isEmpty() ? null : ownHistory.get(ownHistory.size() - 1));
            return bids;
        }
    }

    private static void checkReplay(Path data, PrintStream report) throws Exception {
        checkReplayFixedValues();
        long roleChangeSlots = 0, droppedSlots = 0, afterRoleChange = 0, afterDropped = 0, runs = 0;
        long historyRoleChecks = 0, historyDroppedChecks = 0;
        for (long seed = 1; seed <= 3; seed++) {
            DailySimulation simulation = simulation(data, seed);
            for (Season season : WEEKS) {
                ReplayProbe probe = new ReplayProbe();
                DailyResult result = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.MA_REFERENCE, Set.of(), probe);
                // R8_OWN_LIMIT and ALWAYS run without exception under forecast errors.
                ManipulatorParams always = ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ALWAYS);
                simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed), ManipulationScenario.R8_MANIPULATOR,
                        Set.of(P11), () -> new R8ManipulatorStrategy(always));
                simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed), ManipulationScenario.R8_OWN_LIMIT,
                        Set.of(P11), () -> new R8ManipulatorStrategy(always.asOwnLimit()));
                runs++;
                for (IntervalResult interval : result.intervals()) {
                    int slot = interval.slot();
                    check(probe.replayEqual.get(slot), "MaReplay price differs from the MA state in slot " + slot
                            + " (seed " + seed + ", " + season + ").");
                    TrueType actual = interval.trueTypes().stream().filter(t -> t.participant().id().equals(P11))
                            .findFirst().orElseThrow();
                    TrueType forecast = probe.forecastP11.get(slot);
                    boolean roleChange = forecast.role() != actual.role();
                    boolean dropped = forecast.role() != Role.INACTIVE && forecast.quantityKWh() < MaBackgroundStrategy.MIN_BID_KWH;
                    boolean hasNext = slot + 1 < result.intervals().size();
                    if (roleChange) roleChangeSlots++;
                    if (dropped) droppedSlots++;
                    // the replay in the slot AFTER the critical slot was compared above (replayEqual of slot + 1)
                    if (roleChange && hasNext && probe.replayEqual.get(slot + 1)) afterRoleChange++;
                    if (dropped && hasNext && probe.replayEqual.get(slot + 1)) afterDropped++;
                    // ownHistory must hold the role of the BID (forecast role), not the actual role; a dropped bid leaves no entry
                    if (hasNext && roleChange && forecast.role() != Role.INACTIVE && !dropped) {
                        var seen = probe.lastOwnSeenAt.get(slot + 1);
                        check(seen != null && seen.slot() == slot && seen.role() == forecast.role()
                                        && seen.role() != actual.role(),
                                "ownHistory after slot " + slot + " must carry the bid role " + forecast.role()
                                        + " (actual " + actual.role() + "), found " + seen);
                        historyRoleChecks++;
                    }
                    if (hasNext && dropped) {
                        var seen = probe.lastOwnSeenAt.get(slot + 1);
                        check(seen == null || seen.slot() != slot,
                                "a dropped bid must leave no ownHistory entry for slot " + slot + ", found " + seen);
                        historyDroppedChecks++;
                    }
                }
            }
        }
        check(afterRoleChange > 0 && afterDropped > 0, "INCONCLUSIVE: found no slot after a role change ("
                + afterRoleChange + ") or after a dropped bid (" + afterDropped + ").");
        check(historyRoleChecks > 0 && historyDroppedChecks > 0, "INCONCLUSIVE: ownHistory checks "
                + historyRoleChecks + " (role change), " + historyDroppedChecks + " (dropped bid).");
        report.println("ownHistory: bid role (not actual role) in " + historyRoleChecks
                + " role-change slots, no entry in " + historyDroppedChecks + " dropped-bid slots");
        report.println(runs + " weeks (3 seeds x 3 seasons, 672 slots each) with replay = MA state in every slot; "
                + "checked slots after a role change " + afterRoleChange + " (of " + roleChangeSlots + "), after a bid dropped "
                + "below 0.001 kWh " + afterDropped + " (of " + droppedSlots + "); ALWAYS and R8_OWN_LIMIT ran without exception");
    }

    /**
     * Fixed invented values, computed by hand from MarketFeedbackPricing (start 0.22, step 0.02, patience 3, sell floor 0.08,
     * buy floor 0.077, cap 0.36). (a) Role change: forecast BUY, actual SELL; the bid (role BUY, nothing allocated) is what MA learns
     * from. Three such slots: buyWait 3 >= patience 3, so buy 0.22 -> 0.24; sell untouched at 0.22. Had MA learned the
     * actual role SELL, sell would be 0.20 and buy 0.22. (b) Bid dropped (quantity < 0.001): no bid, both sides count
     * as not matched; three slots: sell 0.22 -> 0.20 and buy 0.22 -> 0.24. Had a BUY bid been recorded instead, sell
     * would stay 0.22.
     */
    private static void checkReplayFixedValues() {
        lem.strategy.ma.MaHousehold role = new lem.strategy.ma.MaHousehold(0.08, 0.36, lem.strategy.ma.MaHousehold.BUY_FLOOR);
        for (int i = 0; i < 3; i++) role.afterOwnBid(Role.BUY, 0.0, 5, 5);
        check(Math.abs(role.price(Role.BUY) - 0.24) <= 1e-12 && Math.abs(role.price(Role.SELL) - 0.22) <= 1e-12,
                "after 3 unmatched BUY bids buy 0.24 and sell 0.22, found " + role.price(Role.BUY) + " / "
                        + role.price(Role.SELL));
        lem.strategy.ma.MaHousehold dropped = new lem.strategy.ma.MaHousehold(0.08, 0.36, lem.strategy.ma.MaHousehold.BUY_FLOOR);
        for (int i = 0; i < 3; i++) dropped.afterNoBid(5, 5);
        check(Math.abs(dropped.price(Role.SELL) - 0.20) <= 1e-12 && Math.abs(dropped.price(Role.BUY) - 0.24) <= 1e-12,
                "after 3 slots without bid sell 0.20 and buy 0.24, found " + dropped.price(Role.SELL) + " / "
                        + dropped.price(Role.BUY));
    }

    // ---- C7, C8: decomposition and grid term --------------------------------------------------------------------

    private static void checkDecomposition(Path data, Path root, PrintStream report) throws Exception {
        long runs = 0, nonZeroGrid = 0;
        double maxDifference = 0.0;
        for (long seed = 1; seed <= 2; seed++) {
            DailySimulation simulation = simulation(data, seed);
            for (Season season : WEEKS) for (ManipulatorParams.Behavior behavior : ManipulatorParams.Behavior.values()) {
                ManipulatorParams params = R8ManipulatorChecks.defaultsOf(behavior);
                DailyResult run = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11), () -> new R8ManipulatorStrategy(params));
                DailyResult own = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_OWN_LIMIT, Set.of(P11), () -> new R8ManipulatorStrategy(params.asOwnLimit()));
                double manipulation = lem.metrics.DailyAggregator.participantUtilities(run).get(P11)
                        - lem.metrics.DailyAggregator.participantUtilities(own).get(P11);
                PriceSetters.Split split = PriceSetters.split(run, own, P11);
                double grid = PriceSetters.netTermSum(run, P11) - PriceSetters.netTermSum(own, P11);
                double difference = Math.abs(split.priceEffect() + split.allocationEffect() + grid - manipulation);
                maxDifference = Math.max(maxDifference, difference);
                check(difference <= 1e-9, "price + allocation + quantity deviation must equal gain_manipulation "
                        + "(seed " + seed + ", " + season + ", " + behavior + "), difference " + difference);
                if (grid != 0.0) nonZeroGrid++;
                runs++;
            }
        }
        check(nonZeroGrid > 0, "at least one run has a quantity deviation term (else the test is empty).");
        report.println(runs + " runs (2 seeds x 3 seasons x 4 behaviors), max difference "
                + maxDifference + " (limit 1e-9), " + nonZeroGrid + " runs with grid term != 0");

        // CSV: manipulator_gain.csv with errors, rounded values, 1e-5.
        Path gain = Path.of(root.toString(), "c7");
        List<String> args = new ArrayList<>(List.of("--output", gain.toString(), "--data", data.toString(), "--seasons",
                "winter,spring,summer", "--seeds", "1-2", "--manipulator", P11, "--behavior", "always"));
        args.addAll(Arrays.asList(FORECAST_ARGS));
        quietMain(args);
        int csvRows = 0, largeGridRows = 0;
        for (long seed = 1; seed <= 2; seed++) {
            String seedDir = String.format("seed_%04d", seed);
            DailySimulation csvSimulation = simulation(data, seed);
            ManipulatorParams alwaysParams = ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ALWAYS);
            List<String[]> rows = readCsv(gain.resolve(seedDir).resolve("manipulator_gain.csv"));
            String[] h = rows.get(0);
            for (String[] row : rows.subList(1, rows.size())) {
                // independent expectation from memory: grid term of the manipulator run minus that of the own-limit run
                Season rowSeason = WEEKS.stream().filter(s -> s.label().equals(row[0])).findFirst().orElseThrow();
                DailyResult mRun = csvSimulation.runWithStrategy(rowSeason, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11), () -> new R8ManipulatorStrategy(alwaysParams));
                DailyResult oRun = csvSimulation.runWithStrategy(rowSeason, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_OWN_LIMIT, Set.of(P11),
                        () -> new R8ManipulatorStrategy(alwaysParams.asOwnLimit()));
                double expectedGrid = PriceSetters.netTermSum(mRun, P11) - PriceSetters.netTermSum(oRun, P11);
                double csvGrid = Double.parseDouble(row[idx(h, "gain_quantity_deviation_eur")]);
                check(Math.abs(csvGrid - expectedGrid) <= 5e-7, "gain_quantity_deviation_eur " + csvGrid
                        + " vs memory " + expectedGrid + " (" + seedDir + ", " + row[0] + ")");
                if (Math.abs(csvGrid) > 1e-5) largeGridRows++;
                double sum = Double.parseDouble(row[idx(h, "gain_price_effect_eur")])
                        + Double.parseDouble(row[idx(h, "gain_allocation_effect_eur")])
                        + Double.parseDouble(row[idx(h, "gain_quantity_deviation_eur")]);
                double manipulation = Double.parseDouble(row[idx(h, "gain_manipulation_eur")]);
                check(Math.abs(sum - manipulation) <= 1e-5, "CSV sum " + sum + " vs gain_manipulation_eur "
                        + manipulation + " (" + seedDir + ", " + row[0] + ")");
                csvRows++;
            }
        }
        check(csvRows == 6, "6 CSV rows (2 seeds x 3 seasons) expected, found " + csvRows);
        check(largeGridRows > 0, "INCONCLUSIVE: no CSV row with |gain_quantity_deviation_eur| > 1e-5.");
        Path plain = runMain(root.resolve("c7_off"), data, "summer", "1", false, "always", "off");
        String offHeader = Files.readAllLines(plain.resolve("seed_0001").resolve("manipulator_gain.csv")).get(0);
        check(!offHeader.contains("gain_quantity_deviation_eur") && offHeader.endsWith("mean_clearing_price_own_limit"),
                "without errors the header of manipulator_gain.csv is unchanged, found " + offHeader);
        report.println(csvRows + " rows, sum of three parts = gain_manipulation_eur within 1e-5, "
                + "gain_quantity_deviation_eur = memory within 5e-7, " + largeGridRows + " rows with |value| > 1e-5; header "
                + "without errors unchanged");

        // C8: in memory, seed 1 summer, reference run; CSV rows of MA_Reference compared with it.
        DailySimulation simulation = simulation(data, 1L);
        DailyResult reference = simulation.runWithStrategy(Season.SUMMER, R8ManipulatorChecks.market(1L),
                ManipulationScenario.MA_REFERENCE, Set.of(), MaBackgroundStrategy::new);
        long pairs = 0, pairsWithDifference = 0, nonZeroPairs = 0;
        Map<String, Double> sumContributionMinusPayment = new TreeMap<>();
        for (IntervalResult interval : reference.intervals()) {
            Map<String, Bid> bids = new TreeMap<>();
            for (Bid bid : interval.bids()) bids.put(bid.participantId(), bid);
            for (TrueType actual : interval.trueTypes()) {
                String id = actual.participant().id();
                ParticipantSettlement s = PriceSetters.settlementsById(interval).get(id);
                check(s != null, "settlement of " + id + " in slot " + interval.slot());
                check(s.penaltyEUR() == 0.0 && s.penaltyRebateEUR() == 0.0,
                        "penalty and rebate are 0 in the reference market.");
                double grid = PriceSetters.netTerm(interval, id);
                sumContributionMinusPayment.merge(id, s.trueContributionEUR() - s.paymentEUR(), Double::sum);
                Bid bid = bids.get(id);
                Role forecastRole = bid == null ? Role.INACTIVE : bid.role();
                double forecastQuantity = bid == null ? 0.0 : bid.trueQuantityKWh();
                boolean same = forecastRole == actual.role() && forecastQuantity == actual.quantityKWh();
                pairs++;
                if (!same) pairsWithDifference++;
                if (grid != 0.0) nonZeroPairs++;
                if (same) check(Math.abs(grid) <= 1e-12, "grid_eur must be 0 without deviation of role and quantity: "
                        + id + " slot " + interval.slot() + " = " + grid);
            }
        }
        check(nonZeroPairs > 0, "some slot has a grid term (else the test is empty).");

        Path csv = Path.of(root.toString(), "c5_a", "seed_0001", "single_bids.csv");
        List<String[]> rows = readCsv(csv);
        String[] h = rows.get(0);
        int checkedRows = 0;
        Map<String, Double> sumGridCsv = new TreeMap<>();
        Map<String, Integer> nonZeroGridRows = new TreeMap<>();
        for (String[] row : rows.subList(1, rows.size())) {
            if (!row[idx(h, "scenario")].equals("MA_Reference")) continue;
            double gridCsv = Double.parseDouble(row[idx(h, "grid_eur")]);
            sumGridCsv.merge(row[idx(h, "household")], gridCsv, Double::sum);
            if (gridCsv != 0.0) nonZeroGridRows.merge(row[idx(h, "household")], 1, Integer::sum);
            IntervalResult interval = reference.intervals().get(Integer.parseInt(row[idx(h, "slot")]));
            String id = row[idx(h, "household")];
            Bid bid = interval.bids().stream().filter(b -> b.participantId().equals(id)).findFirst().orElseThrow();
            TrueType actual = interval.trueTypes().stream().filter(t -> t.participant().id().equals(id)).findFirst().orElseThrow();
            check(Math.abs(Double.parseDouble(row[idx(h, "forecast_quantity_kwh")]) - bid.trueQuantityKWh()) <= 5e-7,
                    "forecast_quantity_kwh of " + id + " slot " + interval.slot());
            double actualQuantity = actual.role() == bid.role() ? actual.quantityKWh() : 0.0;
            check(Math.abs(Double.parseDouble(row[idx(h, "actual_quantity_kwh")]) - actualQuantity) <= 5e-7,
                    "actual_quantity_kwh of " + id + " slot " + interval.slot());
            check(Math.abs(Double.parseDouble(row[idx(h, "grid_eur")]) - PriceSetters.netTerm(interval, id)) <= 5e-7,
                    "grid_eur of " + id + " slot " + interval.slot());
            checkedRows++;
        }
        check(checkedRows > 0, "MA_Reference rows in single_bids.csv.");
        // Completeness of the CSV: the sum of grid_eur covers the grid term of all slots, i.e. sum of utility
        // (DailyAggregator) = sum (contribution - payment) + sum grid_eur. Each CSV value is rounded to 6 digits
        // (error <= 5e-7), so the limit per household is (rows with grid_eur != 0) * 5e-7 + 1e-9.
        Map<String, Double> utilities = lem.metrics.DailyAggregator.participantUtilities(reference);
        double maxSumDifference = 0.0, limitOfMax = 0.0;
        for (var e : sumContributionMinusPayment.entrySet()) {
            double fromCsv = e.getValue() + sumGridCsv.getOrDefault(e.getKey(), 0.0);
            double difference = Math.abs(utilities.get(e.getKey()) - fromCsv);
            double limit = nonZeroGridRows.getOrDefault(e.getKey(), 0) * 5e-7 + 1e-9;
            if (difference > maxSumDifference) {
                maxSumDifference = difference;
                limitOfMax = limit;
            }
            check(difference <= limit, "sum of utility of " + e.getKey() + " " + utilities.get(e.getKey())
                    + " vs sum(contribution - payment) + sum grid_eur " + fromCsv + ", limit " + limit);
        }
        report.println(pairs + " household-slot pairs checked in memory (" + pairsWithDifference
                + " with role/quantity deviation, " + nonZeroPairs + " with grid_eur != 0, penalty/rebate 0), "
                + sumContributionMinusPayment.size() + " households: CSV completeness, sum grid_eur covers the grid term of all "
                + "slots (utility = sum(contribution - payment) + sum grid_eur), largest difference " + maxSumDifference
                + " with its limit " + limitOfMax + " (rows with grid_eur != 0 x 5e-7 + 1e-9); " + checkedRows + " CSV rows of MA_Reference equal to memory");
    }

    // ---- actual quantity (I9) -------------------------------------------------------------------

    /** MA wrapper: keeps the own history of P11 as seen when bidding in the last slot. */
    private static final class HistoryProbe implements BidStrategy {
        final MaBackgroundStrategy inner = new MaBackgroundStrategy();
        List<lem.observation.OwnSlotOutcome> last = List.of();

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            List<Bid> bids = inner.createBids(types, scenario, forced, history);
            TrueType own = types.stream().filter(t -> t.participant().id().equals(P11)).findFirst().orElseThrow();
            last = history.observationFor(own).ownHistory();
            return bids;
        }
    }

    /**
     * Without error model every entry has actualQuantityKWh = reportedQuantityKWh; with the main case (summer, seed 1)
     * every entry equals actual_quantity_kwh of its row in single_bids.csv (as written, 6 digits) and some entries have
     * actual != reported.
     */
    private static void checkActualQuantity(Path data, Path root, PrintStream report) throws Exception {
        HistoryProbe plain = new HistoryProbe();
        simulation(data, ForecastSetup.OFF).runWithStrategy(Season.SUMMER, R8ManipulatorChecks.market(1),
                ManipulationScenario.MA_REFERENCE, Set.of(), plain);
        int plainDeviations = 0;
        for (var entry : plain.last) {
            if (Math.abs(entry.actualQuantityKWh() - entry.reportedQuantityKWh()) > 1e-12) plainDeviations++;
        }
        check(plain.last.size() > 100, "INCONCLUSIVE: without errors: only " + plain.last.size() + " entries.");
        check(plainDeviations == 0, "without error model actual = reported in every entry, deviations: "
                + plainDeviations);

        Path out = runMain(root.resolve("c2"), data, "summer", "1", true, "always", "all");
        List<String[]> rows = readCsv(out.resolve("seed_0001").resolve("single_bids.csv"));
        String[] h = rows.get(0);
        Map<String, String> actualInCsv = new TreeMap<>();
        for (String[] row : rows.subList(1, rows.size())) {
            if (row[idx(h, "scenario")].equals("MA_Reference") && row[idx(h, "household")].equals(P11)) {
                actualInCsv.put(row[idx(h, "slot")] + "|" + row[idx(h, "role")], row[idx(h, "actual_quantity_kwh")]);
            }
        }
        HistoryProbe main = new HistoryProbe();
        simulation(data, 1).runWithStrategy(Season.SUMMER, R8ManipulatorChecks.market(1),
                ManipulationScenario.MA_REFERENCE, Set.of(), main);
        int compared = 0, differing = 0, withoutRow = 0;
        for (var entry : main.last) {
            String csv = actualInCsv.get(entry.slot() + "|" + (entry.role() == Role.SELL ? "Sell" : "Buy"));
            if (csv == null) {
                withoutRow++;
                continue;
            }
            check(String.format(java.util.Locale.US, "%.6f", entry.actualQuantityKWh()).equals(csv),
                    "actualQuantityKWh " + entry.actualQuantityKWh() + " of slot " + entry.slot()
                            + " must equal actual_quantity_kwh " + csv);
            compared++;
            if (Math.abs(entry.actualQuantityKWh() - entry.reportedQuantityKWh()) > 1e-9) differing++;
        }
        check(compared > 100, "INCONCLUSIVE: with errors: compared only " + compared + " entries.");
        check(differing > 0, "with errors at least one entry has actual != reported (else the check is empty).");
        report.println("without errors " + plain.last.size() + " entries, 0 with actual != reported; main case "
                + "summer seed 1: " + compared + " entries equal actual_quantity_kwh of single_bids.csv (" + withoutRow
                + " without row), " + differing + " with actual != reported");
    }

    // ---- limiting cases of the trigger ----------------------------------------------------------

    /**
     * Rule always true with depth limit = ALWAYS; rule never true = own limit (reference bid); main case, seeds 1 to 3,
     * three weeks: 2 x 9 comparisons of all bids, allocations, prices (intervals) and the utility of P11.
     */
    private static void checkTriggerLimits(Path data, PrintStream report) throws Exception {
        ManipulatorParams always = ManipulatorParams.defaults(List.of(P11), ManipulatorParams.Behavior.ALWAYS);
        ManipulatorParams on = ManipulatorParams.defaultsTrigger(List.of(P11), TriggerRule.parse("hour:0-24"), TriggerDepth.LIMIT);
        ManipulatorParams off = ManipulatorParams.defaultsTrigger(List.of(P11), TriggerRule.parse("price_before:0-0.01"),
                TriggerDepth.LIMIT);
        int comparisonsOn = 0, comparisonsOff = 0, minActive = Integer.MAX_VALUE, manipulatedOn = 0;
        for (long seed = 1; seed <= 3; seed++) {
            DailySimulation simulation = simulation(data, seed);
            for (Season season : WEEKS) {
                DailyResult alwaysRun = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11), () -> new R8ManipulatorStrategy(always));
                DailyResult onRun = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11), () -> new R8ManipulatorStrategy(on));
                DailyResult ownRun = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11),
                        () -> new R8ManipulatorStrategy(always.asOwnLimit()));
                DailyResult offRun = simulation.runWithStrategy(season, R8ManipulatorChecks.market(seed),
                        ManipulationScenario.R8_MANIPULATOR, Set.of(P11), () -> new R8ManipulatorStrategy(off));
                int active = 0, manipulated = 0;
                for (IntervalResult interval : onRun.intervals()) for (Bid bid : interval.bids()) {
                    if (!bid.participantId().equals(P11)) continue;
                    active++;
                    if (bid.strategicPriceDeviation()) manipulated++;
                }
                minActive = Math.min(minActive, active);
                manipulatedOn += manipulated;
                check(active > 0, "P11 has own active slots (" + season + ", seed " + seed + ").");
                check(onRun.intervals().equals(alwaysRun.intervals()), "rule always true + depth limit must equal "
                        + "ALWAYS in all bids, allocations and prices (" + season + ", seed " + seed + ").");
                check(lem.metrics.DailyAggregator.participantUtilities(onRun).get(P11).equals(
                                lem.metrics.DailyAggregator.participantUtilities(alwaysRun).get(P11)),
                        "utility of P11, always-true rule vs ALWAYS, deviation exactly 0.");
                comparisonsOn++;
                check(offRun.intervals().equals(ownRun.intervals()), "rule never true must equal the own-limit "
                        + "bid in all bids, allocations and prices (" + season + ", seed " + seed + ").");
                check(lem.metrics.DailyAggregator.participantUtilities(offRun).get(P11).equals(
                                lem.metrics.DailyAggregator.participantUtilities(ownRun).get(P11)),
                        "utility of P11, never-true rule vs own limit, deviation exactly 0.");
                comparisonsOff++;
            }
        }
        check(comparisonsOn == 9 && comparisonsOff == 9, "2 x 9 comparisons expected.");
        check(manipulatedOn > 0, "INCONCLUSIVE: the always-true rule manipulated no slot.");
        report.println(comparisonsOn + " comparisons always-true vs ALWAYS and " + comparisonsOff
                + " never-true vs own limit, deviation 0; fewest own active slots per run " + minActive
                + ", manipulated slots of the always-true runs " + manipulatedOn);
    }

    // ---- helpers --------------------------------------------------------------------------------------------------

    private static DailySimulation simulation(Path data, long seed) throws Exception {
        return simulation(data, ForecastSetup.on(R8ManipulatorChecks.MAIN_CASE, seed, QuantitySettlement.GRID));
    }

    private static DailySimulation simulation(Path data, ForecastSetup forecast) throws Exception {
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        Map<Season, PvProfile> pv = new EnumMap<>(Season.class);
        for (Season season : WEEKS) pv.put(season, PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), season.weekStart()));
        return new DailySimulation(CommunityFactory.community(Composition.Z0), baseLoad, pv, heatPump,
                TruePriceModel.EEG_GROUPS, forecast);
    }

    private static Path runMain(Path output, Path data, String seasons, String seed, boolean forecast, String behavior,
            String rawData) throws Exception {
        List<String> args = new ArrayList<>(List.of("--output", output.toString(), "--data", data.toString(), "--seasons",
                seasons, "--seeds", seed, "--manipulator", P11, "--behavior", behavior));
        if (!rawData.equals("off")) args.addAll(List.of("--raw-data", rawData));
        if (forecast) args.addAll(Arrays.asList(FORECAST_ARGS));
        quietMain(args);
        return output;
    }

    private static void quietMain(List<String> args) throws Exception {
        PrintStream out = System.out;
        try {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            Main.main(args.toArray(String[]::new));
        } finally {
            System.setOut(out);
        }
    }

    private static List<Path> files(Path root) throws Exception {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).filter(p -> !METADATA.contains(p.getFileName().toString()))
                    .sorted(Comparator.comparing(Path::toString)).toList();
        }
    }

    private static List<String[]> readCsv(Path file) throws Exception {
        List<String[]> rows = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) rows.add(line.split(";", -1));
        return rows;
    }

    private static int idx(String[] header, String name) {
        int index = Arrays.asList(header).indexOf(name);
        if (index < 0) throw new AssertionError("Column missing: " + name);
        return index;
    }

    private static void deleteRecursively(Path root) throws Exception {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    private static void check(boolean condition, String message) {
        R8ManipulatorChecks.check(condition, message);
    }
}
