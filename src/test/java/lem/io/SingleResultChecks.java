package lem.io;

import lem.Main;
import lem.strategy.r8.ManipulatorParams;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * part 2, TC5: the single bids ({@code --raw-data}) agree with the weekly figures. End to end through
 * {@code Main}: summer week, seed 1, P11 as manipulator with ALWAYS (fixed limits on, so it manipulates). The call
 * checks (TC7) live in {@code lem.R8CallChecks}.
 */
public final class SingleResultChecks {
    private static final String HEADER = "season;scenario;slot;time;household;eeg_group;role;true_price;reported_price;"
            + "forecast_quantity_kwh;actual_quantity_kwh;reported_quantity_kwh;allocated_quantity_kwh;payment_eur;utility_slot_eur;grid_eur;manipulated;price_setter;"
            + "clearing_price;clearing_price_bounded";
    /** Values in the CSV are rounded to 6 digits; sums over up to ~2000 rows of one household or ~70000 rows of a week. */
    private static final double TOLERANCE_HOUSEHOLD = 1e-4;
    private static final double TOLERANCE_WEEK = 1e-3;

    private SingleResultChecks() { }

    public static void run(Path data) throws Exception {
        Path root = Files.createTempDirectory("lem-single_bids");
        try {
            Path all = runMain(root.resolve("all"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", "P11", "--behavior", "always", "--raw-data", "all",
                    "--public", "on");
            Path seed = all.resolve("seed_0001");
            List<String> lines = Files.readAllLines(seed.resolve("single_bids.csv"), StandardCharsets.UTF_8);
            check(lines.get(0).equals(HEADER), "TC5: header of single_bids.csv, found " + lines.get(0));
            List<String[]> rows = new ArrayList<>();
            for (String line : lines.subList(1, lines.size())) rows.add(line.split(";", -1));
            for (String[] row : rows) check(row.length == 20, "TC5: 20 columns per row, found " + row.length);

            checkWeeklyNumbers(seed, rows);
            checkSlots(rows);
            checkManipulatedSlots(seed, rows);
            checkPublicSlots(seed, rows);
            checkTriggerFields(seed, false, null, null, null);
            check(Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8).contains("\"public\": \"on\""),
                    "run.json names --public on.");
            check(Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8).contains("\"raw_data\": \"all\""),
                    "TC5: run.json names the mode all.");

            // Mode manipulator: exactly the P11 rows of mode all, in the same order.
            Path manipulator = runMain(root.resolve("manipulator"), "--data", data.toString(), "--seasons", "SUMMER",
                    "--seeds", "1", "--manipulator", "P11", "--behavior", "always", "--raw-data",
                    "manipulator");
            List<String> own = Files.readAllLines(manipulator.resolve("seed_0001").resolve("single_bids.csv"),
                    StandardCharsets.UTF_8);
            List<String> expectedOwn = new ArrayList<>();
            expectedOwn.add(HEADER);
            for (String line : lines.subList(1, lines.size())) if (line.split(";", -1)[4].equals("P11")) expectedOwn.add(line);
            check(expectedOwn.size() > 1 && expectedOwn.size() < lines.size(),
                    "TC5: P11 rows are some, not all rows (" + expectedOwn.size() + " of " + lines.size() + ").");
            check(own.equals(expectedOwn), "TC5: mode manipulator must hold exactly the P11 rows of mode all ("
                    + own.size() + " vs " + expectedOwn.size() + " lines).");
            check(Files.readString(manipulator.resolve("seed_0001").resolve("run.json"), StandardCharsets.UTF_8)
                    .contains("\"raw_data\": \"manipulator\""), "TC5: run.json names the mode manipulator.");

            // with TRIGGER both columns and both run.json fields appear, with the text of the call.
            Path trigger = runMain(root.resolve("trigger"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", "P11", "--behavior", "trigger", "--trigger",
                    "price_before:0.10-0.25", "--depth", "moving");
            checkTriggerFields(trigger.resolve("seed_0001"), true, "price_before:0.10-0.25", "moving", null);

            // with --trigger-buy the column and the field trigger_buy appear, behind depth.
            Path buyTrigger = runMain(root.resolve("trigger_buy"), "--data", data.toString(), "--seasons", "SUMMER",
                    "--seeds", "1", "--manipulator", "P11", "--behavior", "trigger", "--trigger",
                    "price_before:0.10-0.25", "--depth", "moving", "--trigger-buy", "hour:6-10");
            checkTriggerFields(buyTrigger.resolve("seed_0001"), true, "price_before:0.10-0.25", "moving", "hour:6-10");

            // --price-condition: run.json price_condition (no trigger) and depth, CSV text in trigger.
            Path price = runMain(root.resolve("price_condition"), "--data", data.toString(), "--seasons", "SUMMER",
                    "--seeds", "1", "--manipulator", "P11", "--behavior", "trigger",
                    "--price-condition", "0.03,0.05");
            String priceJson = Files.readString(price.resolve("seed_0001").resolve("run.json"), StandardCharsets.UTF_8);
            check(priceJson.contains("\"price_condition\": {") && priceJson.contains("\"delta_sell\": 0.03")
                            && priceJson.contains("\"delta_buy\": 0.05") && priceJson.contains("\"depth\": \"limit\"")
                            && !priceJson.contains("\"trigger\": "),
                    "run.json names price_condition and depth, no trigger. Found:\n" + priceJson);
            List<String> priceGain = Files.readAllLines(price.resolve("seed_0001").resolve("manipulator_gain.csv"),
                    StandardCharsets.UTF_8);
            check(priceGain.get(0).endsWith(";trigger;depth"), "header must end with ;trigger;depth, found "
                    + priceGain.get(0));
            check(priceGain.size() > 1, "manipulator_gain.csv has a data row.");
            for (String line : priceGain.subList(1, priceGain.size())) {
                check(line.endsWith(";price_condition:0.03,0.05;limit"),
                        "row must end with ;price_condition:0.03,0.05;limit, found " + line);
            }

            // Mode off (default): no file, a stale one from an earlier run is removed.
            check(Files.exists(seed.resolve("single_bids.csv")), "TC5: precondition, the file of mode all exists.");
            runMain(root.resolve("all"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds",
                    "1", "--manipulator", "P11", "--behavior", "always");
            check(!Files.exists(seed.resolve("single_bids.csv")),
                    "C6: without --raw-data there is no single_bids.csv (a stale one is removed).");
            check(!Files.exists(seed.resolve("public.csv")),
                    "without --public there is no public.csv (a stale one is removed).");
            check(!Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8).contains("public"),
                    "run.json has no field public without --public on.");
            check(Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8).contains("\"raw_data\": \"off\""),
                    "TC5: run.json names the mode off.");

            checkGroupOutputs(data, root, seed);
        } finally {
            deleteRecursively(root);
        }
    }

    /**
     * . {@code single} is the seed folder of a run with P11 alone (ALWAYS, no --raw-data): header
     * without {@code group}, run.json with "household" and the old scenario text. Group P11,P13: header ends with
     * {@code group}, one row per member, values per member match individual_utilities.csv, single_bids.csv (mode
     * manipulator) holds exactly both households, run.json lists both in "households"; P13,P11 gives byte-equal CSV.
     */
    private static void checkGroupOutputs(Path data, Path root, Path single) throws Exception {
        List<String> one = Files.readAllLines(single.resolve("manipulator_gain.csv"), StandardCharsets.UTF_8);
        check(one.size() == 2 && one.get(0).split(";", -1).length == 31
                        && !Arrays.asList(one.get(0).split(";", -1)).contains("group")
                        && one.get(0).endsWith(";mean_clearing_price_own_limit"),
                "one member: header as before (31 columns, no group), one row; found " + one);
        String oneJson = Files.readString(single.resolve("run.json"), StandardCharsets.UTF_8);
        check(oneJson.contains("\"household\": \"P11\"") && !oneJson.contains("\"households\"")
                        && oneJson.contains("\"L\": 0.077") && oneJson.contains("plus one manipulator; ")
                        && oneJson.contains("plus one household bidding its own limit (reference bid)"),
                "one member: run.json as before. Found:\n" + oneJson);

        String[] group = {"--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1",
                "--behavior", "always", "--raw-data", "manipulator"};
        Path pair = runMain(root.resolve("group"), with(group, "--manipulator", "P11,P13")).resolve("seed_0001");
        List<String[]> gain = readCsv(pair.resolve("manipulator_gain.csv"));
        String[] h = gain.get(0);
        check(h.length == 32 && h[31].equals("group") && Arrays.asList(h).subList(0, 31).equals(
                        Arrays.asList(one.get(0).split(";", -1))),
                "group: old header plus group at the end, found " + String.join(";", h));
        check(gain.size() == 3, "group of 2, one season: 2 rows, found " + (gain.size() - 1));
        check(gain.get(1)[indexOf(h, "household")].equals("P11") && gain.get(2)[indexOf(h, "household")].equals("P13")
                        && gain.get(1)[31].equals("P11+P13") && gain.get(2)[31].equals("P11+P13"),
                "rows P11 then P13, group P11+P13.");
        check(gain.get(1)[indexOf(h, "eeg_group")].equals("3") && gain.get(2)[indexOf(h, "eeg_group")].equals("5"),
                "EEG group per member (P11 3, P13 5).");
        for (String column : List.of("price_effect_ct", "mean_clearing_price_ma",
                "mean_clearing_price_manipulator", "mean_clearing_price_own_limit")) {
            check(gain.get(1)[indexOf(h, column)].equals(gain.get(2)[indexOf(h, column)]),
                    column + " belongs to the run and is the same in both rows.");
        }
        Map<String, String> utilities = new HashMap<>();
        List<String[]> util = readCsv(pair.resolve("individual_utilities.csv"));
        String[] uh = util.get(0);
        for (String[] u : util.subList(1, util.size())) {
            utilities.put(u[indexOf(uh, "scenario")] + "|" + u[indexOf(uh, "agent")], u[indexOf(uh, "utility_eur")]);
            if (u[indexOf(uh, "scenario")].equals("Manipulator")) {
                boolean member = u[indexOf(uh, "agent")].equals("P11") || u[indexOf(uh, "agent")].equals("P13");
                check(u[indexOf(uh, "is_manipulator")].equals(String.valueOf(member)),
                        "both members (and only they) are marked as manipulators, " + u[indexOf(uh, "agent")]);
            }
        }
        for (String[] row : gain.subList(1, gain.size())) {
            String id = row[indexOf(h, "household")];
            double expected = Double.parseDouble(utilities.get("Manipulator|" + id));
            check(Math.abs(Double.parseDouble(row[indexOf(h, "utility_manipulator_eur")]) - expected) <= 5e-7
                            && Math.abs(Double.parseDouble(row[indexOf(h, "utility_own_limit_eur")])
                                    - Double.parseDouble(utilities.get("Own limit|" + id))) <= 5e-7,
                    "utilities of " + id + " match individual_utilities.csv.");
            check(Integer.parseInt(row[indexOf(h, "manipulated_slots_buy")]) > 0,
                    "ALWAYS: " + id + " has manipulated buy slots.");
        }
        check(!gain.get(1)[indexOf(h, "utility_manipulator_eur")].equals(gain.get(2)[indexOf(h, "utility_manipulator_eur")]),
                "the two rows carry different utilities (one per member).");

        Set<String> bidders = new TreeSet<>();
        int manipulatorRows = 0;
        List<String[]> bidRows = readCsv(pair.resolve("single_bids.csv"));
        for (String[] row : bidRows.subList(1, bidRows.size())) {
            bidders.add(row[4]);
            if (row[1].equals("Manipulator")) manipulatorRows++;
        }
        check(bidders.equals(Set.of("P11", "P13")) && manipulatorRows > 0,
                "single_bids.csv (mode manipulator) holds exactly P11 and P13, found " + bidders);

        String json = Files.readString(pair.resolve("run.json"), StandardCharsets.UTF_8);
        int from = json.indexOf("\"manipulator\": {");
        String block = json.substring(from, json.indexOf("\"raw_data\"", from));
        check(block.contains("\"households\": [") && count(block, "\"household\": ") == 2
                        && block.contains("\"household\": \"P11\"") && block.contains("\"household\": \"P13\"")
                        && count(block, "\"L\": ") == 2 && count(block, "\"behavior\": ") == 1
                        && count(block, "\"step\": ") == 1,
                "run.json manipulator: households with 2 objects, the other fields once. Found:\n" + block);
        check(json.contains("a group of 2 manipulators") && json.contains("2 households bidding their own limit"),
                "scenario text names the group. Found:\n" + json);

        Path swapped = runMain(root.resolve("group_swapped"), with(group, "--manipulator", "P13,P11"))
                .resolve("seed_0001");
        int compared = 0;
        try (Stream<Path> files = Files.list(pair)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".csv")).sorted().toList()) {
                Path other = swapped.resolve(file.getFileName());
                check(Files.exists(other) && Arrays.equals(Files.readAllBytes(file), Files.readAllBytes(other)),
                        file.getFileName() + " differs between P11,P13 and P13,P11.");
                compared++;
            }
        }
        try (Stream<Path> files = Files.list(swapped)) {
            check(files.filter(p -> p.getFileName().toString().endsWith(".csv")).count() == compared,
                    "both orders write the same CSV files.");
        }
        check(compared == 7, "exactly 7 CSV compared (10 diagnostic files of other designs are gone), found "
                + compared);

        // Values per member, not those of the first: P11 (EEG group 3) and P13 (group 5) differ in f and w; with the
        // fixed limit off and x = 0.03, L and U differ too (ManipulatorLimits.of per member).
        List<String> pairIds = List.of("P11", "P13");
        checkMemberValues(pair, ManipulatorParams.defaults(pairIds, ManipulatorParams.Behavior.ALWAYS));
        Path shifted = runMain(root.resolve("group_x"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--behavior", "always", "--manipulator", "P11,P13", "--fixed-limit", "off").resolve("seed_0001");
        checkMemberValues(shifted, new ManipulatorParams(pairIds, ManipulatorParams.Behavior.ALWAYS, false,
                ManipulatorParams.DEFAULT_SELL_LIMIT, ManipulatorParams.DEFAULT_BUY_LIMIT, ManipulatorParams.DEFAULT_X,
                ManipulatorParams.DEFAULT_STEP, null, null, null, null));
        System.err.println("group P11+P13 2 rows with group, run.json households 2, " + compared
                + " CSV byte-equal for P13,P11");
    }

    /**
     * per member of {@code params} f, w, L and U in run.json ("households", 1e-12) and L, U in
     * manipulator_gain.csv (5e-7) equal the member's own values (EEG_GROUPS, ManipulatorLimits.of). Not empty: the
     * expected f and w differ between the members, and with x above 0 also L and U.
     */
    private static void checkMemberValues(Path seed, ManipulatorParams params) throws Exception {
        String json = Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8);
        List<String[]> gain = readCsv(seed.resolve("manipulator_gain.csv"));
        String[] h = gain.get(0);
        Map<String, double[]> expected = new HashMap<>();
        for (String id : params.households()) {
            lem.model.Participant p = lem.data.CommunityFactory.community(lem.data.Composition.Z0).stream()
                    .filter(x -> x.id().equals(id)).findFirst().orElseThrow();
            double f = lem.model.TruePriceModel.EEG_GROUPS.sellerCost(p), w = lem.model.TruePriceModel.EEG_GROUPS.buyerValue(p);
            lem.strategy.r8.ManipulatorLimits limits = lem.strategy.r8.ManipulatorLimits.of(params, f, w);
            expected.put(id, new double[] {f, w, limits.sell(), limits.buy()});
            int from = json.indexOf("\"household\": \"" + id + "\"");
            check(from >= 0, "run.json lists " + id + ". Found:\n" + json);
            String member = json.substring(from, json.indexOf('}', from));
            String[] keys = {"f_eur_kwh", "w_eur_kwh", "L", "U"};
            for (int k = 0; k < keys.length; k++) {
                double value = jsonNumber(member, keys[k]);
                check(Math.abs(value - expected.get(id)[k]) <= 1e-12, "run.json " + keys[k] + " of " + id
                        + " must be " + expected.get(id)[k] + ", found " + value);
            }
            int rows = 0;
            for (String[] row : gain.subList(1, gain.size())) {
                if (!row[indexOf(h, "household")].equals(id)) continue;
                rows++;
                check(Math.abs(Double.parseDouble(row[indexOf(h, "L")]) - limits.sell()) <= 5e-7
                                && Math.abs(Double.parseDouble(row[indexOf(h, "U")]) - limits.buy()) <= 5e-7,
                        "manipulator_gain.csv L/U of " + id + " must be " + limits.sell() + "/"
                                + limits.buy() + ", found " + row[indexOf(h, "L")] + "/" + row[indexOf(h, "U")]);
            }
            check(rows == 1, "one row of " + id + " for one season, found " + rows);
        }
        double[] a = expected.get(params.households().get(0)), b = expected.get(params.households().get(1));
        check(a[0] != b[0] && a[1] != b[1], "f and w of the members must differ, else the check is empty.");
        if (params.x() > 0.0) {
            check(Math.abs(a[2] - b[2]) > 1e-6 && Math.abs(a[3] - b[3]) > 1e-6,
                    "with x above 0, L and U of the members must differ, else the check is empty.");
        }
        System.err.println("values per member (x " + params.x() + "): " + params.households().get(0) + " "
                + Arrays.toString(a) + ", " + params.households().get(1) + " " + Arrays.toString(b));
    }

    private static double jsonNumber(String block, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\": ([-0-9.eE]+)").matcher(block);
        check(m.find(), key + " missing in " + block);
        return Double.parseDouble(m.group(1));
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    private static String[] with(String[] base, String... more) {
        String[] result = Arrays.copyOf(base, base.length + more.length);
        System.arraycopy(more, 0, result, base.length, more.length);
        return result;
    }

    /** Sum of allocated sell = buy = lem_volume_kwh per scenario; sum of utility_slot_eur = individual_utilities.csv. */
    private static void checkWeeklyNumbers(Path seed, List<String[]> rows) throws Exception {
        List<String[]> weekly = readCsv(seed.resolve("weekly_metrics.csv"));
        String[] wh = weekly.get(0);
        Map<String, Double> volume = new TreeMap<>();
        for (String[] w : weekly.subList(1, weekly.size())) {
            volume.put(w[indexOf(wh, "scenario")], Double.parseDouble(w[indexOf(wh, "lem_volume_kwh")]));
        }
        check(volume.size() == 3, "TC5: three scenarios in weekly_metrics.csv, found " + volume.keySet());
        Map<String, double[]> sums = new TreeMap<>(); // scenario -> {sell, buy}
        Map<String, Map<String, Double>> utility = new HashMap<>();
        for (String[] row : rows) {
            double allocated = Double.parseDouble(row[12]);
            sums.computeIfAbsent(row[1], k -> new double[2])[row[6].equals("Sell") ? 0 : 1] += allocated;
            utility.computeIfAbsent(row[1], k -> new HashMap<>()).merge(row[4], Double.parseDouble(row[14]), Double::sum);
        }
        check(sums.keySet().equals(volume.keySet()), "TC5: scenarios of single_bids.csv " + sums.keySet()
                + " must be those of weekly_metrics.csv " + volume.keySet());
        for (var entry : volume.entrySet()) {
            double[] sum = sums.get(entry.getKey());
            check(entry.getValue() > 1.0, "TC5: lem_volume_kwh must be above 1 (else the check says nothing), "
                    + entry.getKey() + " has " + entry.getValue());
            check(Math.abs(sum[0] - entry.getValue()) <= TOLERANCE_WEEK && Math.abs(sum[1] - entry.getValue()) <= TOLERANCE_WEEK,
                    "TC5: " + entry.getKey() + ": sum sold " + sum[0] + ", sum bought " + sum[1] + ", lem_volume_kwh "
                            + entry.getValue());
        }
        List<String[]> util = readCsv(seed.resolve("individual_utilities.csv"));
        String[] uh = util.get(0);
        int compared = 0;
        for (String[] u : util.subList(1, util.size())) {
            Double sum = utility.getOrDefault(u[indexOf(uh, "scenario")], Map.of()).get(u[indexOf(uh, "agent")]);
            double expected = Double.parseDouble(u[indexOf(uh, "utility_eur")]);
            if (sum == null) sum = 0.0; // household without any active bid
            check(Math.abs(sum - expected) <= TOLERANCE_HOUSEHOLD, "TC5: sum of utility_slot_eur of " + u[indexOf(uh, "agent")]
                    + " in " + u[indexOf(uh, "scenario")] + " is " + sum + ", individual_utilities.csv has " + expected);
            compared++;
        }
        check(compared >= 99, "TC5: utilities of 33 households in 3 scenarios are compared, found " + compared);
        check(Math.abs(utility.get("Manipulator").get("P11")) > 0.01, "TC5: P11 has a non-zero utility.");
    }

    /** Clearing price, bounded flag and price setters agree within every slot of a scenario. */
    private static void checkSlots(List<String[]> rows) {
        Map<String, List<String[]>> bySlot = new TreeMap<>();
        for (String[] row : rows) bySlot.computeIfAbsent(row[1] + "|" + row[2], k -> new ArrayList<>()).add(row);
        int trade = 0, noTrade = 0;
        for (var entry : bySlot.entrySet()) {
            List<String[]> slot = entry.getValue();
            Set<String> prices = new TreeSet<>(), bounded = new TreeSet<>();
            int setters = 0, sellSetters = 0, buySetters = 0;
            for (String[] row : slot) {
                prices.add(row[18]);
                bounded.add(row[19]);
                check(row[16].equals("yes") || row[16].equals("no"), "TC5: manipulated is yes/no in " + entry.getKey());
                check(row[17].equals("yes") || row[17].equals("no"), "TC5: price_setter is yes/no in " + entry.getKey());
                if (row[17].equals("yes")) {
                    setters++;
                    if (row[6].equals("Sell")) sellSetters++; else buySetters++;
                    check(Double.parseDouble(row[12]) > 0.0, "TC5: a price setter is allocated, " + entry.getKey());
                }
                check(row[6].equals("Sell") || row[6].equals("Buy"), "TC5: role Sell/Buy.");
                check(row[4].startsWith("P") ? !row[5].isEmpty() : row[5].isEmpty(),
                        "TC5: eeg_group filled for prosumers and empty for consumers: " + row[4] + " '" + row[5] + "'");
            }
            check(prices.size() == 1 && bounded.size() == 1, "TC5: one clearing price per slot: " + entry.getKey() + " " + prices);
            if (prices.iterator().next().isEmpty()) {
                noTrade++;
                check(bounded.iterator().next().isEmpty() && setters == 0,
                        "TC5: slot without trade has no clearing price, no bounded flag and no setter: " + entry.getKey());
            } else {
                trade++;
                check(bounded.iterator().next().equals("yes") || bounded.iterator().next().equals("no"),
                        "TC5: bounded is yes/no in " + entry.getKey());
                check(sellSetters == 1 && buySetters == 1, "TC5: one selling and one buying setter in " + entry.getKey()
                        + ", found " + sellSetters + " and " + buySetters);
            }
        }
        check(trade > 0 && noTrade > 0, "TC5: both kinds of slot occur (trade " + trade + ", no trade " + noTrade + ").");
    }

    /** ALWAYS: rows with manipulated=yes of P11 = manipulated_slots_sell + _buy, and above 0. */
    private static void checkManipulatedSlots(Path seed, List<String[]> rows) throws Exception {
        List<String[]> gain = readCsv(seed.resolve("manipulator_gain.csv"));
        String[] h = gain.get(0);
        int expected = Integer.parseInt(gain.get(1)[indexOf(h, "manipulated_slots_sell")])
                + Integer.parseInt(gain.get(1)[indexOf(h, "manipulated_slots_buy")]);
        int flagged = 0, flaggedOwnLimit = 0, flaggedOthers = 0;
        for (String[] row : rows) {
            if (!row[16].equals("yes")) continue;
            if (!row[4].equals("P11")) flaggedOthers++;
            else if (row[1].equals("Manipulator")) flagged++;
            else flaggedOwnLimit++;
        }
        check(expected > 0, "TC5: ALWAYS manipulates at least once, else the check says nothing.");
        check(flagged == expected, "TC5: rows with manipulated=yes of P11: " + flagged + ", manipulated slots in "
                + "manipulator_gain.csv: " + expected);
        check(flaggedOwnLimit == 0 && flaggedOthers == 0,
                "TC5: only P11 in the manipulator run is flagged, found " + flaggedOwnLimit + " / " + flaggedOthers);
    }

    /**
     * public.csv has 672 rows per scenario (3 scenarios, summer week); trade flag and price agree
     * with single_bids.csv (mode all) in every slot, and the bid counts equal the rows of the slot per role.
     */
    private static void checkPublicSlots(Path seed, List<String[]> bids) throws Exception {
        List<String> lines = Files.readAllLines(seed.resolve("public.csv"), StandardCharsets.UTF_8);
        check(lines.get(0).equals("season;scenario;slot;time;trade;clearing_price;active_buy_bids;active_sell_bids"),
                "header of public.csv, found " + lines.get(0));
        Map<String, Integer> perScenario = new TreeMap<>();
        Map<String, String[]> publicBySlot = new HashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] row = line.split(";", -1);
            check(row.length == 8, "8 columns per row, found " + row.length);
            perScenario.merge(row[0] + "|" + row[1], 1, Integer::sum);
            check(publicBySlot.put(row[1] + "|" + row[2], row) == null, "one row per scenario and slot.");
        }
        check(perScenario.size() == 3 && perScenario.values().stream().allMatch(n -> n == 672),
                "672 rows per scenario and season, three scenarios, found " + perScenario);
        Map<String, List<String[]>> bidsBySlot = new HashMap<>();
        for (String[] bid : bids) bidsBySlot.computeIfAbsent(bid[1] + "|" + bid[2], k -> new ArrayList<>()).add(bid);
        int tradeSlots = 0;
        for (var entry : publicBySlot.entrySet()) {
            String[] pub = entry.getValue();
            List<String[]> slotBids = bidsBySlot.getOrDefault(entry.getKey(), List.of());
            String price = slotBids.isEmpty() ? "" : slotBids.get(0)[18];
            check(pub[5].equals(price) && pub[4].equals(price.isEmpty() ? "no" : "yes"),
                    "trade and price of " + entry.getKey() + ": public.csv '" + pub[4] + "' '" + pub[5]
                            + "', single_bids.csv '" + price + "'");
            int sell = 0, buy = 0;
            for (String[] bid : slotBids) if (bid[6].equals("Sell")) sell++; else buy++;
            check(Integer.parseInt(pub[7]) == sell && Integer.parseInt(pub[6]) == buy,
                    "bid counts of " + entry.getKey() + ": public.csv " + pub[7] + " sell / " + pub[6]
                            + " buy, single_bids.csv " + sell + " / " + buy);
            if (!price.isEmpty()) tradeSlots++;
        }
        check(tradeSlots > 0 && tradeSlots < publicBySlot.size(),
                "both trade and no-trade slots occur, trade slots " + tradeSlots);
        System.err.println("public.csv " + (lines.size() - 1) + " rows, " + tradeSlots
                + " trade slots equal to single_bids.csv (price, flag, bid counts)");
    }

    /**
     * header and rows of manipulator_gain.csv and the field "manipulator" of run.json carry
     * trigger/depth only with the behavior TRIGGER, then at the end and with the text of the call.
     */
    private static void checkTriggerFields(Path seed, boolean expected, String rule, String depth, String buyRule)
            throws Exception {
        List<String> gain = Files.readAllLines(seed.resolve("manipulator_gain.csv"), StandardCharsets.UTF_8);
        String json = Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8);
        if (!expected) {
            check(!gain.get(0).contains("trigger") && !gain.get(0).contains("depth"),
                    "without TRIGGER no columns trigger/depth, found " + gain.get(0));
            check(!json.contains("\"trigger\"") && !json.contains("\"depth\""),
                    "without TRIGGER run.json has no trigger/depth. Found:\n" + json);
            return;
        }
        String headEnd = buyRule == null ? ";trigger;depth" : ";trigger;depth;trigger_buy";
        String rowEnd = ";" + rule + ";" + depth + (buyRule == null ? "" : ";" + buyRule);
        check(gain.get(0).endsWith(headEnd), "Header must end with " + headEnd + ", found " + gain.get(0));
        check(gain.get(0).contains("trigger_buy") == (buyRule != null),
                "column trigger_buy only with --trigger-buy, found " + gain.get(0));
        check(json.contains("\"trigger_buy\"") == (buyRule != null),
                "run.json field trigger_buy only with --trigger-buy. Found:\n" + json);
        if (buyRule != null) {
            check(json.contains("\"trigger_buy\": \"" + buyRule + "\""),
                    "run.json names the buy rule. Found:\n" + json);
        }
        check(gain.size() > 1, "manipulator_gain.csv has a data row.");
        for (String line : gain.subList(1, gain.size())) {
            check(line.endsWith(rowEnd), "Row must end with " + rowEnd + ", found " + line);
        }
        check(json.contains("\"trigger\": \"" + rule + "\""), "run.json names the rule. Found:\n" + json);
        check(json.contains("\"depth\": \"" + depth + "\""), "run.json names the depth. Found:\n" + json);
    }

    private static Path runMain(Path output, String... args) throws Exception {
        List<String> all = new ArrayList<>(List.of("--output", output.toString()));
        all.addAll(Arrays.asList(args));
        PrintStream out = System.out;
        try {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            Main.main(all.toArray(String[]::new));
        } finally {
            System.setOut(out);
        }
        return output;
    }

    private static List<String[]> readCsv(Path file) throws Exception {
        List<String[]> rows = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) rows.add(line.split(";", -1));
        return rows;
    }

    private static int indexOf(String[] header, String name) {
        int index = Arrays.asList(header).indexOf(name);
        check(index >= 0, "Column " + name + " missing.");
        return index;
    }

    private static void deleteRecursively(Path root) throws Exception {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
