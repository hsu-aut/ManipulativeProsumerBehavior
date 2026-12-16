package lem.util;

import lem.config.SimulationConfig;
import lem.model.Season;

public final class TimeUtil {
    private TimeUtil() { }
    public static String slotToTime(int slot) {
        int minutes = (slot % SimulationConfig.SLOTS_PER_DAY) * 15;
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }
    public static String slotToDateTime(Season season, int slot) { return season.dateAtSlot(slot) + " " + slotToTime(slot); }
}
