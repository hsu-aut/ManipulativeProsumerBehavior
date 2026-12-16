package lem.strategy.ma;

import lem.config.SimulationConfig;
import lem.model.Role;
import lem.model.TruePriceModel;

/**
 * Pricing part of the upstream MA strategy for one household: {@code MaStrategy.calculateBidPrice} and
 * {@code MaStrategy.onMarketResult} together with the call sites in {@code ProsumerAgent} (Market_Strategy_Evaluation,
 * commit d72db6c). The order of operations is the same as in the original:
 * <ol>
 *   <li>after a slot, the market situation is updated from the bid counts of that slot, but only if there was at
 *       least one bid (MaStrategy, line 39);</li>
 *   <li>if the household bid in that slot, only the side of its role is updated, with "matched" meaning a matched
 *       quantity above 0.001 kWh (MaStrategy, lines 54-60);</li>
 *   <li>if it did not bid, both sides are updated as "not matched" (MaStrategy, lines 46-49; ProsumerAgent NO_TRADE).</li>
 * </ol>
 * The memory (prices, patience, counters, market situation) lives in {@link MarketFeedbackPricing} and
 * {@link MarketRegime}, exactly as in the upstream code. One instance per household and run.
 *
 * <p>DEVIATION from upstream: the limits come from the household itself (sell floor = own cost, buy cap = own
 * willingness to pay) instead of 0.08/0.09 and 0.36, the lowest buy price is a parameter (0.077 in our world, 0.08 upstream), and the device part of MaStrategy (battery control) is not
 * used; see docs/kap5-notizen.md.
 */
public final class MaHousehold {
    /** upstream: {@code result.getMatchedQuantity() > 0.001} counts as matched (MaStrategy, line 54). */
    public static final double MATCHED_THRESHOLD_KWH = 0.001;
    /** the upstream start price for both sides (MarketFeedbackPricing.DEFAULT_START). */
    public static final double START_PRICE = 0.22;

    /** Lowest buy price in our world: lowest EEG tariff of the community (0.077), equal to the lower corridor bound. */
    public static final double BUY_FLOOR = TruePriceModel.minEegGroupTariff();
    /** the upstream lowest buy price (feed-in tariff 0.08); used by the difference test against his original. */
    public static final double UPSTREAM_BUY_FLOOR = 0.08;

    private final double sellFloor;
    private final double buyCap;
    private final double buyFloor;
    private final MarketFeedbackPricing pricing;
    private final MarketRegime regime = new MarketRegime();

    /**
     * @param sellFloor lowest sell price (own cost); must lie in [0, 0.22]
     * @param buyCap    highest buy price (own willingness to pay); must lie in [0.22, 0.36]
     * @param buyFloor  lowest buy price; must lie in [0, 0.22]; {@link #BUY_FLOOR} in our world,
     *                  {@link #UPSTREAM_BUY_FLOOR} for the comparison with the upstream original
     */
    public MaHousehold(double sellFloor, double buyCap, double buyFloor) {
        if (!(sellFloor >= 0.0 && sellFloor <= START_PRICE)) {
            throw new IllegalArgumentException("Sell floor must lie in [0, 0.22]; found " + sellFloor);
        }
        if (!(buyCap >= START_PRICE && buyCap <= SimulationConfig.GRID_BUY_PRICE)) {
            throw new IllegalArgumentException("Buy cap must lie in [0.22, 0.36]; found " + buyCap);
        }
        if (!(buyFloor >= 0.0 && buyFloor <= START_PRICE)) {
            throw new IllegalArgumentException("Buy floor must lie in [0, 0.22]; found " + buyFloor);
        }
        this.sellFloor = sellFloor;
        this.buyCap = buyCap;
        this.buyFloor = buyFloor;
        this.pricing = new MarketFeedbackPricing(sellFloor, buyCap, buyFloor);
    }

    public double sellFloor() { return sellFloor; }

    public double buyCap() { return buyCap; }

    public double buyFloor() { return buyFloor; }

    /** Price MA bids in the given role (MaStrategy.calculateBidPrice). */
    public double price(Role role) {
        return switch (role) {
            case SELL -> pricing.getSellPrice();
            case BUY -> pricing.getBuyPrice();
            case INACTIVE -> throw new IllegalArgumentException("No MA price for an inactive role.");
        };
    }

    /** Result of a slot in which the household bid in {@code role} and got {@code matchedKWh}. */
    public void afterOwnBid(Role role, double matchedKWh, int buyBids, int sellBids) {
        updateRegime(buyBids, sellBids);
        boolean matched = matchedKWh > MATCHED_THRESHOLD_KWH;
        switch (role) {
            case SELL -> pricing.updateSell(matched, regime);
            case BUY -> pricing.updateBuy(matched, regime);
            case INACTIVE -> throw new IllegalArgumentException("An own bid cannot be inactive.");
        }
    }

    /** Result of a slot in which the household did not bid: both sides count as not matched. */
    public void afterNoBid(int buyBids, int sellBids) {
        updateRegime(buyBids, sellBids);
        pricing.updateSell(false, regime);
        pricing.updateBuy(false, regime);
    }

    /** Current market situation as MA sees it (for diagnosis). */
    public MarketRegime.Regime regime() {
        return regime.getCurrentRegime();
    }

    private void updateRegime(int buyBids, int sellBids) {
        if (buyBids > 0 || sellBids > 0) regime.update(buyBids, sellBids);
    }
}
