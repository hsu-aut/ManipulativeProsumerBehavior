package lem.market;

/**
 * Settlement of differences between the allocated and the actually delivered or consumed quantity (forecast
 * error mode only). Not decided yet; GRID first, a reBAP variant can be added later as another value.
 */
public enum QuantitySettlement {
    /**
     * Via the grid at the household's own prices, without penalty: a seller's shortfall is bought at the seller's
     * own electricity tariff, a buyer's unused energy is fed in at the buyer's own feed-in remuneration. Surplus quantities beyond the allocation are the
     * normal outside option (not part of U_i).
     */
    GRID("GRID");

    private final String label;

    QuantitySettlement(String label) { this.label = label; }

    public String label() { return label; }
}
