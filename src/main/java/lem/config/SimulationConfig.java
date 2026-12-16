package lem.config;

import java.nio.file.Path;
import java.util.Objects;

/** Central assumptions for the reproducible simulation. */
public final class SimulationConfig {
    public static final int SLOTS_PER_DAY = 96;
    public static final int DAYS_PER_WEEK = 7;
    public static final int SLOTS_PER_WEEK = SLOTS_PER_DAY * DAYS_PER_WEEK;
    public static final double SLOT_HOURS = 0.25;
    public static final double PROSUMER_NOMINAL_PV_POWER_KW = 5.0;
    public static final double GRID_BUY_PRICE = 0.36;
    public static final double MIN_ENERGY_KWH = 1.0e-6;
    public static final double PRICE_EPS = 1.0e-6;

    // Heat-pump flexibility is a bounded thermal-buffer proxy, not a battery model.
    public static final double HEAT_PUMP_ANNUAL_CONSUMPTION_KWH = 4000.0;
    public static final double HEAT_PUMP_FLEX_SHARE = 0.35;
    public static final int HEAT_PUMP_FLEX_WINDOW_SLOTS = 8;

    // Behind-the-meter BESS parameters, applied identically before both market mechanisms.
    public static final double BATTERY_CAPACITY_KWH = 10.0;
    public static final double BATTERY_MAX_CHARGE_POWER_KW = 5.0;
    public static final double BATTERY_MAX_DISCHARGE_POWER_KW = 5.0;
    public static final double BATTERY_CHARGE_EFFICIENCY = 0.95;
    public static final double BATTERY_DISCHARGE_EFFICIENCY = 0.95;
    public static final double BATTERY_SOC_MIN = 0.10;
    public static final double BATTERY_SOC_MAX = 0.90;
    public static final double BATTERY_INITIAL_SOC = 0.50;

    public static final String BASELOAD_FILE = "bdew_h25_calendar_profile_correct.csv";
    public static final String PV_FILE = "ninja_pv_53.5700_10.1100_corrected.csv";
    public static final String HEAT_PUMP_FILE = "wp_profile_estw.csv";

    private final Path dataDir;
    private final Path outputDir;

    public SimulationConfig(Path dataDir, Path outputDir) {
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir");
        this.outputDir = Objects.requireNonNull(outputDir, "outputDir");
    }

    public Path dataDir() { return dataDir; }
    public Path outputDir() { return outputDir; }
    public Path baseloadPath() { return dataDir.resolve(BASELOAD_FILE); }
    public Path pvPath() { return dataDir.resolve(PV_FILE); }
    public Path heatPumpPath() { return dataDir.resolve(HEAT_PUMP_FILE); }
}
