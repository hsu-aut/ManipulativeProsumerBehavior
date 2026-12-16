package lem.model;

import lem.config.SimulationConfig;

import java.time.LocalDate;

public enum Season {
    WINTER("Winter", LocalDate.of(2019, 1, 21)),
    SPRING("Spring", LocalDate.of(2019, 4, 15)),
    SUMMER("Summer", LocalDate.of(2019, 7, 15)),
    // Last entry: RandomDraws.bits mixes in ordinal(); inserting before it changes the lot and the error counts.
    AUTUMN("Autumn", LocalDate.of(2019, 10, 14));

    private final String label;
    private final LocalDate weekStart;

    Season(String label, LocalDate weekStart) {
        this.label = label;
        this.weekStart = weekStart;
    }

    public String label() { return label; }
    public LocalDate weekStart() { return weekStart; }
    public LocalDate weekEnd() { return weekStart.plusDays(SimulationConfig.DAYS_PER_WEEK - 1L); }
    public LocalDate dateAtSlot(int globalSlot) { return weekStart.plusDays(globalSlot / SimulationConfig.SLOTS_PER_DAY); }
}
