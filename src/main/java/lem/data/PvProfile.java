package lem.data;

import lem.config.SimulationConfig;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;

public final class PvProfile {
    /** The Renewables.ninja input file is configured for a 1 kW reference PV system. */
    private static final double REFERENCE_SYSTEM_POWER_KW = 1.0;
    private static final DateTimeFormatter LOCAL_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String EXPECTED_HEADER =
            "time,local_time,electricity,irradiance_direct,irradiance_diffuse,temperature";
    private final double[] normalizedPvGenerationFactor;
    private final double[] outdoorTemperatureC;

    private PvProfile(double[] normalizedPvGenerationFactor, double[] outdoorTemperatureC) {
        this.normalizedPvGenerationFactor = normalizedPvGenerationFactor;
        this.outdoorTemperatureC = outdoorTemperatureC;
    }

    /** Loads one Monday-Sunday Hamburg weather week and expands hourly source data to 15-minute intervals. */
    public static PvProfile loadWeek(Path path, LocalDate weekStart) throws IOException {
        int hoursPerWeek = SimulationConfig.DAYS_PER_WEEK * 24;
        double[] hourlyFactor = new double[hoursPerWeek];
        double[] hourlyTemperature = new double[hoursPerWeek];
        boolean[] seen = new boolean[hoursPerWeek];
        Arrays.fill(hourlyFactor, Double.NaN);
        Arrays.fill(hourlyTemperature, Double.NaN);
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            int lineNumber = 0;
            boolean headerSeen = false;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                if (!headerSeen) {
                    if (!EXPECTED_HEADER.equals(line.trim())) {
                        throw new IOException("Unexpected PV/weather header at line " + lineNumber + " in " + path
                                + "; expected " + EXPECTED_HEADER);
                    }
                    headerSeen = true;
                    continue;
                }
                String[] parts = line.split(",", -1);
                if (parts.length != 6) {
                    throw new IOException("Expected exactly 6 PV/weather columns at line " + lineNumber + " in "
                            + path + ", found " + parts.length);
                }
                LocalDateTime timestamp = parseTimestamp(parts[1], lineNumber, path);
                if (timestamp.getMinute() != 0 || timestamp.getSecond() != 0 || timestamp.getNano() != 0) {
                    throw new IOException("PV/weather local timestamps must be aligned to full hours; found "
                            + timestamp + " at line " + lineNumber + " in " + path);
                }
                double factor = parseDouble(parts[2], "electricity", lineNumber, path)
                        / REFERENCE_SYSTEM_POWER_KW;
                double temperature = parseDouble(parts[5], "temperature", lineNumber, path);
                if (factor < -SimulationConfig.MIN_ENERGY_KWH
                        || factor > 1.0 + SimulationConfig.MIN_ENERGY_KWH) {
                    throw new IOException("PV generation factor must be within [0, 1], found " + factor
                            + " at line " + lineNumber + " in " + path);
                }
                long dayOffset = ChronoUnit.DAYS.between(weekStart, timestamp.toLocalDate());
                if (dayOffset >= 0 && dayOffset < SimulationConfig.DAYS_PER_WEEK) {
                    int hour = (int) dayOffset * 24 + timestamp.getHour();
                    if (seen[hour]) {
                        throw new IOException("Duplicate Hamburg PV/weather value for " + weekStart + " hour " + hour);
                    }
                    hourlyFactor[hour] = factor;
                    hourlyTemperature[hour] = temperature;
                    seen[hour] = true;
                }
            }
            if (!headerSeen) throw new IOException("Missing PV/weather header in " + path);
        }
        double[] normalizedFactor = new double[SimulationConfig.SLOTS_PER_WEEK];
        double[] temperature = new double[SimulationConfig.SLOTS_PER_WEEK];
        for (int hour = 0; hour < hoursPerWeek; hour++) {
            double factor = hourlyFactor[hour];
            if (!seen[hour] || !Double.isFinite(factor) || !Double.isFinite(hourlyTemperature[hour])) {
                throw new IOException("Missing Hamburg PV or temperature value for " + weekStart + " hour " + hour);
            }
            for (int quarter = 0; quarter < 4; quarter++) {
                int slot = hour * 4 + quarter;
                normalizedFactor[slot] = Math.max(0.0, factor);
                temperature[slot] = hourlyTemperature[hour];
            }
        }
        return new PvProfile(normalizedFactor, temperature);
    }

    private static LocalDateTime parseTimestamp(String raw, int lineNumber, Path path) throws IOException {
        try {
            return LocalDateTime.parse(raw.trim(), LOCAL_TIME_FORMAT);
        } catch (DateTimeParseException invalid) {
            throw new IOException("Invalid PV/weather local timestamp '" + raw + "' at line " + lineNumber
                    + " in " + path, invalid);
        }
    }

    private static double parseDouble(String raw, String field, int lineNumber, Path path) throws IOException {
        try {
            double value = Double.parseDouble(raw.trim());
            if (!Double.isFinite(value)) {
                throw new IOException("PV/weather " + field + " must be finite; found " + value + " at line "
                        + lineNumber + " in " + path);
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw new IOException("Invalid PV/weather " + field + " value '" + raw + "' at line " + lineNumber
                    + " in " + path, invalid);
        }
    }

    /**
     * Dimensionless Hamburg PV generation factor G(t), derived from the
     * 1 kW Renewables.ninja PV output. It includes irradiance, panel geometry
     * and configured system losses rather than representing raw irradiance.
     */
    public double normalizedGenerationFactor(int slot) {
        validateSlot(slot);
        return normalizedPvGenerationFactor[slot];
    }

    /** PV generation power P_i(t) = P_i^max * G(t), expressed in kW. */
    public double generationPowerKW(int slot, double nominalPowerKW) {
        if (!Double.isFinite(nominalPowerKW) || nominalPowerKW < 0.0) {
            throw new IllegalArgumentException("Nominal PV power must be finite and non-negative.");
        }
        return nominalPowerKW * normalizedGenerationFactor(slot);
    }

    /** Interval energy E_i(t) = P_i(t) * Delta t, expressed in kWh. */
    public double generationEnergyKWh(int slot, double nominalPowerKW) {
        return generationPowerKW(slot, nominalPowerKW) * SimulationConfig.SLOT_HOURS;
    }

    /** Hamburg outdoor temperature in degrees Celsius for the active 15-minute interval. */
    public double outdoorTemperatureC(int slot) {
        validateSlot(slot);
        return outdoorTemperatureC[slot];
    }

    private static void validateSlot(int slot) {
        if (slot < 0 || slot >= SimulationConfig.SLOTS_PER_WEEK) {
            throw new IllegalArgumentException("Slot must be between 0 and " + (SimulationConfig.SLOTS_PER_WEEK - 1) + ".");
        }
    }
}
