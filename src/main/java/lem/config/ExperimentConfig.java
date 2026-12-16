package lem.config;

import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.Season;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/** Reproducible run selection: preset, weeks and runs per week. */
public record ExperimentConfig(
        ExperimentPreset preset,
        List<Season> seasons,
        List<ManipulationScenario> mainScenarios) {

    public ExperimentConfig {
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(seasons, "seasons");
        Objects.requireNonNull(mainScenarios, "mainScenarios");
        seasons = orderedSeasons(seasons);
        mainScenarios = orderedScenarios(mainScenarios);
    }

    public static ExperimentConfig forPreset(ExperimentPreset preset) {
        return switch (preset) {
            case SMOKE -> new ExperimentConfig(preset, List.of(Season.SUMMER),
                    List.of(ManipulationScenario.MA_REFERENCE));
            case LEAN_MAIN -> new ExperimentConfig(preset, List.of(Season.values()),
                    List.of(ManipulationScenario.MA_REFERENCE));
        };
    }

    public ExperimentConfig withSeasons(List<Season> values) {
        return new ExperimentConfig(preset, values, mainScenarios);
    }

    public ExperimentConfig withMainScenarios(List<ManipulationScenario> values) {
        return new ExperimentConfig(preset, seasons, values);
    }

    public String toJson(SimulationConfig simulationConfig, long runtimeMillis) throws IOException {
        String indent = "  ";
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append(indent).append("\"created_at_utc\": \"").append(Instant.now()).append("\",\n");
        json.append(indent).append("\"preset\": \"").append(preset.name().toLowerCase(Locale.ROOT)).append("\",\n");
        json.append(indent).append("\"runtime_seconds\": ").append(String.format(Locale.US, "%.3f", runtimeMillis / 1000.0)).append(",\n");
        json.append(indent).append("\"data_dir\": ").append(quote(portablePath(simulationConfig.dataDir()))).append(",\n");
        json.append(indent).append("\"output_dir\": ").append(quote(portablePath(simulationConfig.outputDir()))).append(",\n");
        json.append(indent).append("\"data_sources\": {\n");
        json.append(indent).append(indent).append("\"baseload\": ").append(quote(SimulationConfig.BASELOAD_FILE)).append(",\n");
        json.append(indent).append(indent).append("\"pv_weather\": ").append(quote(SimulationConfig.PV_FILE)).append(",\n");
        json.append(indent).append(indent).append("\"heat_pump\": ").append(quote(SimulationConfig.HEAT_PUMP_FILE)).append("\n");
        json.append(indent).append("},\n");
        json.append(indent).append("\"data_source_sha256\": {\n");
        json.append(indent).append(indent).append("\"baseload\": ").append(quote(sha256(simulationConfig.baseloadPath()))).append(",\n");
        json.append(indent).append(indent).append("\"pv_weather\": ").append(quote(sha256(simulationConfig.pvPath()))).append(",\n");
        json.append(indent).append(indent).append("\"heat_pump\": ").append(quote(sha256(simulationConfig.heatPumpPath()))).append("\n");
        json.append(indent).append("},\n");
        json.append(indent).append("\"seasons\": ").append(jsonArray(seasons.stream().map(Enum::name).toList())).append(",\n");
        json.append(indent).append("\"markets\": ").append(jsonArray(List.of(MarketType.REFERENCE.name()))).append(",\n");
        json.append(indent).append("\"main_scenarios\": ").append(jsonArray(mainScenarios.stream().map(Enum::name).toList())).append(",\n");
        json.append(indent).append("\"java_runtime\": ").append(quote(System.getProperty("java.version"))).append("\n");
        json.append("}\n");
        return json.toString();
    }

    public String describe() {
        return "preset=" + preset.name().toLowerCase(Locale.ROOT)
                + ", seasons=" + names(seasons)
                + ", scenarios=" + names(mainScenarios);
    }

    private static List<Season> orderedSeasons(List<Season> values) {
        List<Season> result = new ArrayList<>();
        for (Season season : Season.values()) if (values.contains(season)) result.add(season);
        return List.copyOf(result);
    }

    private static List<ManipulationScenario> orderedScenarios(List<ManipulationScenario> values) {
        List<ManipulationScenario> result = new ArrayList<>();
        for (ManipulationScenario value : values) if (!result.contains(value)) result.add(value);
        return List.copyOf(result);
    }

    private static String sha256(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable in this Java runtime", impossible);
        }
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[16_384];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String portablePath(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        Path workingDirectory = Path.of("").toAbsolutePath().normalize();
        if (absolute.startsWith(workingDirectory)) {
            return workingDirectory.relativize(absolute).toString();
        }
        return path.normalize().toString();
    }

    private static String jsonArray(List<String> values) {
        return values.stream().map(ExperimentConfig::quote)
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String names(List<?> values) {
        return values.stream().map(Object::toString).collect(Collectors.joining(",", "[", "]"));
    }
}
