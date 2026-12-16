package lem.io;

import lem.Main;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * a pure consumer as manipulator (buy side only). End to end through {@code Main}: summer week,
 * seed 1, C05 with price condition 0.03,0.1. Checks the bids (only Buy, at least one manipulated), the empty
 * columns eeg_group and L, run.json (type consumer, f and L null). The rejection of {@code --withhold} for
 * consumers is checked in {@code lem.R8CallChecks}.
 */
public final class ConsumerBuyChecks {
    private ConsumerBuyChecks() { }

    public static void run(Path data) throws Exception {
        Path root = Files.createTempDirectory("lem-consumer-buy");
        try {
            Path output = runMain(root.resolve("c05"), "--data", data.toString(), "--seasons", "SUMMER", "--seeds", "1", "--manipulator", "C05", "--behavior", "trigger", "--price-condition",
                    "0.03,0.1", "--raw-data", "manipulator");
            Path seed = output.resolve("seed_0001");

            List<String[]> bids = readCsv(seed.resolve("single_bids.csv"));
            String[] bh = bids.get(0);
            int manipulatedBids = 0, manipulatorRows = 0;
            for (String[] row : bids.subList(1, bids.size())) {
                if (!row[indexOf(bh, "household")].equals("C05")) continue;
                if (!row[indexOf(bh, "scenario")].equals("Manipulator")) continue;
                manipulatorRows++;
                check(row[indexOf(bh, "role")].equals("Buy"), "a consumer bids only as Buy, found "
                        + row[indexOf(bh, "role")]);
                if (row[indexOf(bh, "manipulated")].equals("yes")) manipulatedBids++;
            }
            check(manipulatorRows > 0, "the manipulator run has bids of C05.");
            check(manipulatedBids > 0, "C05 manipulates at least one buy bid, found " + manipulatedBids);

            List<String[]> gain = readCsv(seed.resolve("manipulator_gain.csv"));
            String[] gh = gain.get(0);
            check(gain.size() == 2, "one season, one row, found " + (gain.size() - 1));
            String[] row = gain.get(1);
            check(row[indexOf(gh, "eeg_group")].isEmpty() && row[indexOf(gh, "L")].isEmpty(),
                    "eeg_group and L stay empty for a consumer, found '" + row[indexOf(gh, "eeg_group")]
                            + "' / '" + row[indexOf(gh, "L")] + "'");
            check(!row[indexOf(gh, "U")].isEmpty(), "U is filled.");
            check(Integer.parseInt(row[indexOf(gh, "manipulated_slots_sell")]) == 0
                            && Integer.parseInt(row[indexOf(gh, "manipulated_slots_buy")]) == manipulatedBids,
                    "manipulated sell slots 0, buy slots = manipulated bids " + manipulatedBids);

            String json = Files.readString(seed.resolve("run.json"), StandardCharsets.UTF_8);
            check(json.contains("\"household\": \"C05\"") && json.contains("\"type\": \"consumer\"")
                            && json.contains("\"eeg_group\": null") && json.contains("\"f_eur_kwh\": null")
                            && json.contains("\"L\": null"),
                    "run.json names type consumer with eeg_group, f_eur_kwh and L null. Found:\n" + json);
        } finally {
            deleteRecursively(root);
        }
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
