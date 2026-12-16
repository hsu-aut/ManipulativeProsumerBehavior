package lem.model;

public enum MarketType {
    REFERENCE("Reference market");

    private final String label;
    MarketType(String label) { this.label = label; }
    public String label() { return label; }
}
