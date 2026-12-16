package lem.data;

import lem.config.SimulationConfig;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.MonthDay;

public final class BaseLoadProfile {
    private static final int MONTHS = 12;
    private static final double NORMALIZED_YEAR_KWH = 1_000_000.0;
    private static final String EXPECTED_HEADER = "slot;day_type;month_01;month_02;month_03;month_04;month_05;month_06;"
            + "month_07;month_08;month_09;month_10;month_11;month_12";

    private final double[][][] values = new double[DayType.values().length][MONTHS][SimulationConfig.SLOTS_PER_DAY];

    public static BaseLoadProfile load(Path path) throws IOException {
        BaseLoadProfile profile = new BaseLoadProfile();
        boolean[][] seen = new boolean[DayType.values().length][SimulationConfig.SLOTS_PER_DAY];
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String header = reader.readLine();
            if (header == null || !EXPECTED_HEADER.equals(header.replace("\r", "").trim())) {
                throw new IOException("Unexpected baseload-profile header in " + path + "; expected "
                        + EXPECTED_HEADER);
            }
            String line;
            int rows = 0;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                line = line.replace("\r", "").trim();
                if (line.isEmpty()) {
                    continue;
                }
                String[] parts = line.split(";");
                if (parts.length != 14) {
                    throw new IOException("Expected exactly 14 semicolon-separated columns in " + path
                            + " at line " + lineNumber + ", found " + parts.length);
                }
                int slot = parseInteger(parts[0], "slot", lineNumber, path);
                DayType dayType = parseDayType(parts[1], lineNumber, path);
                if (slot < 0 || slot >= SimulationConfig.SLOTS_PER_DAY) {
                    throw new IOException("Invalid H25 slot " + slot + " in " + path);
                }
                if (seen[dayType.ordinal()][slot]) {
                    throw new IOException("Duplicate H25 row for day type " + dayType.code + " and slot " + slot
                            + " in " + path);
                }
                for (int month = 0; month < MONTHS; month++) {
                    double value = parseDouble(parts[month + 2], dayType, slot, month + 1, path);
                    if (!Double.isFinite(value) || value < 0.0) {
                        throw new IOException("H25 values must be finite and non-negative; found " + value
                                + " for day type " + dayType.code + ", slot " + slot + ", month " + (month + 1));
                    }
                    profile.values[dayType.ordinal()][month][slot] = value;
                }
                seen[dayType.ordinal()][slot] = true;
                rows++;
            }
            if (rows != SimulationConfig.SLOTS_PER_DAY * DayType.values().length) {
                throw new IOException("Expected 288 H25 calendar rows, found " + rows + " in " + path);
            }
            for (DayType dayType : DayType.values()) for (int slot = 0; slot < SimulationConfig.SLOTS_PER_DAY; slot++) {
                if (!seen[dayType.ordinal()][slot]) {
                    throw new IOException("Missing H25 row for day type " + dayType.code + " and slot " + slot
                            + " in " + path);
                }
            }
        }
        return profile;
    }

    private static int parseInteger(String raw, String field, int lineNumber, Path path) throws IOException {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException invalid) {
            throw new IOException("Invalid H25 " + field + " '" + raw + "' at line " + lineNumber + " in " + path,
                    invalid);
        }
    }

    private static DayType parseDayType(String raw, int lineNumber, Path path) throws IOException {
        try {
            return DayType.fromCode(raw.trim());
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid H25 day type '" + raw + "' at line " + lineNumber + " in " + path,
                    invalid);
        }
    }

    private static double parseDouble(String raw, DayType dayType, int slot, int month, Path path)
            throws IOException {
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException invalid) {
            throw new IOException("Invalid H25 value '" + raw + "' for day type " + dayType.code + ", slot " + slot
                    + ", month " + month + " in " + path, invalid);
        }
    }

    /** BDEW H25 energy for a calendar date and 15-minute interval, in kWh. */
    public double consumptionKWh(LocalDate date, int slot, double annualConsumptionKWh) {
        if (date == null) throw new IllegalArgumentException("Date must not be null.");
        if (slot < 0 || slot >= SimulationConfig.SLOTS_PER_DAY) {
            throw new IllegalArgumentException("Slot must be between 0 and 95.");
        }
        if (!Double.isFinite(annualConsumptionKWh) || annualConsumptionKWh < 0.0) {
            throw new IllegalArgumentException("Annual base-load consumption must be finite and non-negative.");
        }
        double normalizedEnergyKWh = values[dayType(date).ordinal()][date.getMonthValue() - 1][slot];
        return normalizedEnergyKWh * annualConsumptionKWh / NORMALIZED_YEAR_KWH;
    }

    private static DayType dayType(LocalDate date) {
        if (isHamburgPublicHoliday(date)) return DayType.SUNDAY_OR_HOLIDAY;
        return switch (date.getDayOfWeek()) {
            case SATURDAY -> DayType.SATURDAY;
            case SUNDAY -> DayType.SUNDAY_OR_HOLIDAY;
            default -> DayType.WORKDAY;
        };
    }

    /** Statutory Hamburg holidays relevant to calendar-based H25 selection. */
    static boolean isHamburgPublicHoliday(LocalDate date) {
        MonthDay fixed = MonthDay.from(date);
        if (fixed.equals(MonthDay.of(1, 1))
                || fixed.equals(MonthDay.of(5, 1))
                || fixed.equals(MonthDay.of(10, 3))
                || fixed.equals(MonthDay.of(10, 31))
                || fixed.equals(MonthDay.of(12, 25))
                || fixed.equals(MonthDay.of(12, 26))) {
            return true;
        }
        LocalDate easterSunday = easterSunday(date.getYear());
        return date.equals(easterSunday.minusDays(2))
                || date.equals(easterSunday.plusDays(1))
                || date.equals(easterSunday.plusDays(39))
                || date.equals(easterSunday.plusDays(50));
    }

    /** Computes Gregorian Easter Sunday for movable-holiday classification. */
    private static LocalDate easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }

    private enum DayType {
        SATURDAY("SA"), SUNDAY_OR_HOLIDAY("FT"), WORKDAY("WT");

        private final String code;
        DayType(String code) { this.code = code; }
        static DayType fromCode(String code) {
            for (DayType value : values()) if (value.code.equals(code)) return value;
            throw new IllegalArgumentException("Unknown BDEW H25 day type: " + code);
        }
    }
}
