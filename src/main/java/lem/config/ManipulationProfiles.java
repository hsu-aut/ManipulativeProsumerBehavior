package lem.config;

import lem.model.ManipulationScenario;

import java.util.Set;

/** Status labels of the households in the runs. */
public final class ManipulationProfiles {
    private ManipulationProfiles() { }

    /** @param manipulators the manipulators of the run ({@code DailyResult.manipulators()}) */
    public static String statusFor(ManipulationScenario scenario, Set<String> manipulators, String id) {
        if (!manipulators.contains(id)) return "truthful";
        return switch (scenario) {
            case MA_REFERENCE -> "MA reference (upstream)";
            case R8_MANIPULATOR -> "R8 manipulator";
            case R8_OWN_LIMIT -> "R8 own limit";
        };
    }
}
