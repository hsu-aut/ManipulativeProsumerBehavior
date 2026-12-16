package lem.data;

import lem.config.SimulationConfig;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Electric heat-pump profile from the supplied ESTW CSV, scaled from 2,970 kWh/year. */
public final class HeatPumpProfile {
    private static final double REFERENCE_ANNUAL_KWH = 2970.0;
    private static final int TEMPERATURE_COLUMNS = 41;
    private final Map<Integer, double[]> kWByTemperature;

    private HeatPumpProfile(Map<Integer, double[]> kWByTemperature) { this.kWByTemperature = kWByTemperature; }

    public static HeatPumpProfile load(Path path) throws IOException {
        Map<Integer, double[]> values = new HashMap<>();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) throw new IOException("Empty heat-pump profile: " + path);
            String[] header = headerLine.split(",", -1);
            if (header.length != 43) {
                throw new IOException("Heat-pump CSV must contain slot, time and 41 temperature columns; found "
                        + header.length + " columns in " + path);
            }
            if (!"slot".equals(header[0].trim()) || !"time".equals(header[1].trim())) {
                throw new IOException("Heat-pump CSV must start with the header columns 'slot,time': " + path);
            }
            int[] temperatures = new int[TEMPERATURE_COLUMNS];
            for (int col = 2; col < header.length; col++) {
                int temperature = parseTemperature(header[col], path);
                temperatures[col - 2] = temperature;
                if (temperature < -22 || temperature > 18) {
                    throw new IOException("Heat-pump temperature must be within [-22, 18], found " + temperature);
                }
                if (values.put(temperature, new double[SimulationConfig.SLOTS_PER_DAY]) != null) {
                    throw new IOException("Duplicate heat-pump temperature column " + temperature + " in " + path);
                }
            }
            for (int temperature = -22; temperature <= 18; temperature++) {
                if (!values.containsKey(temperature)) {
                    throw new IOException("Missing heat-pump temperature column " + temperature + " in " + path);
                }
            }
            String line;
            int slot = 0;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                if (slot >= SimulationConfig.SLOTS_PER_DAY) {
                    throw new IOException("Heat-pump CSV contains more than 96 non-empty intervals: " + path);
                }
                String[] cells = line.split(",", -1);
                if (cells.length != header.length) {
                    throw new IOException("Expected " + header.length + " heat-pump columns at slot " + slot
                            + ", found " + cells.length + " in " + path);
                }
                int declaredSlot = parseInteger(cells[0], "slot", path);
                if (declaredSlot != slot) {
                    throw new IOException("Expected heat-pump slot " + slot + ", found " + declaredSlot + " in " + path);
                }
                String expectedTime = timeRange(slot);
                if (!expectedTime.equals(cells[1].trim())) {
                    throw new IOException("Expected heat-pump time range " + expectedTime + " at slot " + slot
                            + ", found '" + cells[1] + "' in " + path);
                }
                for (int col = 2; col < cells.length; col++) {
                    double value = parseDouble(cells[col], slot, header[col], path);
                    values.get(temperatures[col - 2])[slot] = value;
                }
                slot++;
            }
            if (slot != SimulationConfig.SLOTS_PER_DAY) {
                throw new IOException("Heat-pump CSV must contain 96 intervals; found " + slot + " in " + path);
            }
        }
        return new HeatPumpProfile(values);
    }

    public double loadKWh(int outdoorTemperatureC, int slot, double annualConsumptionKWh) {
        if (slot < 0 || slot >= SimulationConfig.SLOTS_PER_DAY) {
            throw new IllegalArgumentException("Heat-pump slot must be between 0 and 95.");
        }
        if (!Double.isFinite(annualConsumptionKWh) || annualConsumptionKWh < 0.0) {
            throw new IllegalArgumentException("Annual heat-pump consumption must be finite and non-negative.");
        }
        int bounded = Math.max(-22, Math.min(18, outdoorTemperatureC));
        double[] profile = kWByTemperature.get(bounded);
        if (profile == null) throw new IllegalArgumentException("No heat-pump profile for temperature " + bounded);
        return profile[slot] * annualConsumptionKWh / REFERENCE_ANNUAL_KWH * SimulationConfig.SLOT_HOURS;
    }

    private static String timeRange(int slot) {
        int startMinutes = slot * 15;
        int endMinutes = (startMinutes + 15) % (24 * 60);
        return String.format("%02d:%02d-%02d:%02d",
                startMinutes / 60, startMinutes % 60, endMinutes / 60, endMinutes % 60);
    }

    private static int parseTemperature(String heading, Path path) throws IOException {
        try {
            return Integer.parseInt(heading.trim().replace("temp_", ""));
        } catch (NumberFormatException invalid) {
            throw new IOException("Invalid heat-pump temperature heading '" + heading + "' in " + path, invalid);
        }
    }

    private static int parseInteger(String value, String field, Path path) throws IOException {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException invalid) {
            throw new IOException("Invalid heat-pump " + field + " '" + value + "' in " + path, invalid);
        }
    }

    private static double parseDouble(String value, int slot, String heading, Path path) throws IOException {
        try {
            double parsed = Double.parseDouble(value.trim());
            if (!Double.isFinite(parsed) || parsed < 0.0) {
                throw new IOException("Heat-pump values must be finite and non-negative; found " + parsed
                        + " at slot " + slot + " in column " + heading + " of " + path);
            }
            return parsed;
        } catch (NumberFormatException invalid) {
            throw new IOException("Invalid heat-pump value '" + value + "' at slot " + slot
                    + " in column " + heading + " of " + path, invalid);
        }
    }
}
