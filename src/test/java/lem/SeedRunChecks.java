package lem;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Z2: seeds on the command line, one directory per seed, reproducibility. */
public final class SeedRunChecks {
    /** Contain runtime, warnings, date or command, so they are excluded from byte comparisons. */
    private static final Set<String> METADATA = Set.of("run_config_used.json", "run_summary.txt", "run.json");

    private SeedRunChecks() { }

    public static void run(Path data) throws Exception {
        checkParsing();
        Path root = Files.createTempDirectory("lem-seed-checks");
        PrintStream out = System.out;
        try {
            System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            Path list = runMain(data, root.resolve("list"), "--seeds", "3,5");
            Path single = runMain(data, root.resolve("single"), "--seeds", "3");
            Path again = runMain(data, root.resolve("again"), "--seeds", "3");
            Path forecast = runMain(data, root.resolve("forecast"), "--seeds", "4", "--forecast-errors", "on",
                    "--sigma-pv-common-short", "0.1", "--sigma-pv-individual-short", "0.1", "--sigma-load-short", "0.1",
                    "--rho-pv-hour", "0.8", "--rho-load-hour", "0.8", "--settlement", "grid");
            System.setOut(out);

            check(names(list).equals(List.of("seed_0003", "seed_0005")), "A seed list must give one directory per seed.");
            check(Files.exists(single.resolve("seed_0003").resolve("run.json")),
                    "Every seed directory must contain run.json.");
            check(Files.readString(single.resolve("seed_0003").resolve("run.json")).contains("\"seed\": 3,"),
                    "run.json must record the seed.");
            check(sameFiles(single.resolve("seed_0003"), again.resolve("seed_0003"), METADATA),
                    "The same seed twice must give byte-identical files.");
            check(sameFiles(list.resolve("seed_0003"), single.resolve("seed_0003"), METADATA),
                    "A seed in a list must give the same files as a single run with this seed.");
            String forecastJson = Files.readString(forecast.resolve("seed_0004").resolve("run.json"));
            check(forecastJson.contains("\"forecast_error_model\": \"ON\"")
                            && forecastJson.contains("\"sigma_pv_common_short\": 0.1")
                            && forecastJson.contains("\"rho_pv_hour\": 0.8")
                            && forecastJson.contains("\"rho_pv_15min\": " + StrictMath.pow(0.8, 0.25))
                            && forecastJson.contains("\"settlement\": \"GRID\""),
                    "run.json must record the forecast setting, short-horizon sigmas, rho per hour and 15 min.");
            check(!sameFiles(forecast.resolve("seed_0004"), single.resolve("seed_0003"), METADATA),
                    "Forecast errors must change the results.");
            check(!sameFiles(list.resolve("seed_0003"), list.resolve("seed_0005"), METADATA),
                    "Different seeds must give different allocations.");
        } finally {
            System.setOut(out);
            deleteRecursively(root);
        }
    }

    private static void checkParsing() {
        Main.Randomness range = Main.parseRandomness(List.of("--seeds", "1-3,7"));
        check(range.seeds().equals(List.of(1L, 2L, 3L, 7L)), "Seed ranges and lists must be expanded in order.");
        check(Main.parseRandomness(List.of("--seeds", "5")).seeds().equals(List.of(5L)), "--seeds 5 must give one seed.");
        List<String> forecastOn = List.of("--forecast-errors", "on", "--sigma-pv-common-short", "0.1",
                "--sigma-pv-individual-short", "0.05", "--sigma-load-short", "0.2", "--rho-pv-hour", "0.8",
                "--rho-load-hour", "0.7", "--settlement", "grid");
        List<String> withSeed = new ArrayList<>(forecastOn);
        withSeed.addAll(List.of("--seeds", "5"));
        Main.Randomness on = Main.parseRandomness(withSeed);
        check(on.forecastSetup(5L).active()
                        && on.forecastParams().sigmaLoadShort() == 0.2 && on.forecastParams().rhoLoadHour() == 0.7,
                "Forecast ON must carry the given parameters.");
        List<String> missingParam = new ArrayList<>(withSeed);
        missingParam.subList(8, 10).clear(); // drops --rho-pv-hour 0.8
        List<String> noSettlement = new ArrayList<>(withSeed);
        noSettlement.removeAll(List.of("--settlement", "grid"));
        for (List<String> invalid : java.util.List.<List<String>>of(
                forecastOn,
                missingParam,
                noSettlement,
                List.of(),
                List.of("--seeds", "1", "--settlement", "grid"),
                List.of("--seeds", "1", "--forecast-errors", "on", "--sigma-pv-common-short", "0", "--sigma-pv-individual-short",
                        "0", "--sigma-load-short", "0", "--rho-pv-hour", "0", "--rho-load-hour", "0", "--settlement", "rebap"),
                List.of("--seeds", "1", "--sigma-load-short", "0.1"),
                List.of("--seeds", "1", "--forecast-errors", "maybe"),
                List.of("--seeds", "1", "--seeds", "2"),
                List.of("--seeds", "3-1"),
                List.of("--seeds", "1,1"),
                List.of("--seeds", "-2"),
                List.of("--seeds", "x"))) {
            try {
                Main.parseRandomness(invalid);
                throw new AssertionError("Invalid randomness options must be rejected: " + invalid);
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    private static Path runMain(Path data, Path output, String... extra) throws Exception {
        List<String> args = new ArrayList<>(List.of("--data", data.toString(), "--output", output.toString(),
                "--preset", "lean_main", "--seasons", "SPRING"));
        args.addAll(Arrays.asList(extra));
        Main.main(args.toArray(String[]::new));
        return output;
    }

    /** Same relative file names and byte-identical contents, except the excluded names. */
    private static boolean sameFiles(Path a, Path b, Set<String> excluded) throws IOException {
        List<Path> filesA = files(a, excluded);
        List<Path> filesB = files(b, excluded);
        if (!filesA.equals(filesB)) return false;
        for (Path relative : filesA) {
            if (!Arrays.equals(Files.readAllBytes(a.resolve(relative)), Files.readAllBytes(b.resolve(relative)))) return false;
        }
        return !filesA.isEmpty();
    }

    private static List<Path> files(Path dir, Set<String> excluded) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> !excluded.contains(p.getFileName().toString()))
                    .map(dir::relativize).sorted().toList();
        }
    }

    private static List<String> names(Path dir) throws IOException {
        try (Stream<Path> list = Files.list(dir)) {
            return list.map(p -> p.getFileName().toString()).sorted().toList();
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
