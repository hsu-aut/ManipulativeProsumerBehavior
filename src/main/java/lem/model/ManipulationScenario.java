package lem.model;

public enum ManipulationScenario {
    /** Reference run, all households bid with MA, no manipulator. */
    MA_REFERENCE("MA_Reference"),
    /** R8: MA households plus one manipulating prosumer (given by the call). */
    R8_MANIPULATOR("Manipulator"),
    /** the same household bids exactly its own limit (reference bid of the R8 runs). */
    R8_OWN_LIMIT("Own limit");

    private final String label;
    ManipulationScenario(String label) { this.label = label; }
    public String label() { return label; }
}
