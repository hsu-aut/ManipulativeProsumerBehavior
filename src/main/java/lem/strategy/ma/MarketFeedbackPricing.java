/*
 * Origin: R. Bisson / L. P. Wagner, Repository lukas-wagner/Market_Strategy_Evaluation, Commit d72db6c
 * (09.06.2026), file src/main/java/strategy/MarketFeedbackPricing.java. Paper: L. P. Wagner, R. Bisson, F. Gehlhoff,
 * "Market Strategy Evaluation for Prosumers in Local Electricity Markets", ETFA 2026.
 *
 * MIT License
 *
 * Copyright (c) 2026 lukas-wagner
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *
 * Taken over 1:1; every change is marked "DEVIATION from upstream" and explained in docs/kap5-notizen.md of the development repository.
 * The difference test tools/ma_differenztest.ps1 of the development repository compares this copy with the unchanged original.
 */
package lem.strategy.ma; // DEVIATION from upstream: package name (original: strategy)

import lem.config.SimulationConfig; // DEVIATION from upstream: price constant from SimulationConfig instead of market.MarketClearing (same value 0.36)

public class MarketFeedbackPricing {

    private static final double STEP = 0.02;
    private static final double MAX_PRICE = SimulationConfig.GRID_BUY_PRICE; // DEVIATION from upstream: source of the constant (value 0.36 the same)
    private static final double DEFAULT_START = 0.22;
    private static final int PROFIT_TEST_THRESHOLD = 3;

    private static final int PATIENCE_INIT = 3;
    private static final int PATIENCE_MIN = 1;
    private static final int PATIENCE_MAX = 8;

    private double sellPrice;
    private double sellFloor;
    private int sellPatience;
    private int sellWaitCounter;
    private int consecutiveSellMatches;

    private double buyPrice;
    // DEVIATION from upstream: buy cap per household (own willingness to pay); in the original fixed MAX_PRICE = 0.36.
    private double buyCap;
    // DEVIATION from upstream: buy floor as a parameter, 0.077 here; identical to the original with 0.08.
    private double buyFloor;
    private int buyPatience;
    private int buyWaitCounter;
    private int consecutiveBuyMatches;

    public MarketFeedbackPricing(double sellFloor) {
        this(sellFloor, MAX_PRICE, 0.08);
    }

    // DEVIATION from upstream: additional constructor with buy cap and buy floor; identical to the original with buyCap = 0.36 and buyFloor = 0.08.
    public MarketFeedbackPricing(double sellFloor, double buyCap, double buyFloor) {
        this.buyCap = buyCap;
        this.buyFloor = buyFloor;
        this.sellPrice = DEFAULT_START;
        this.sellFloor = sellFloor;
        this.sellPatience = PATIENCE_INIT;
        this.sellWaitCounter = 0;
        this.consecutiveSellMatches = 0;

        this.buyPrice = DEFAULT_START;
        this.buyPatience = PATIENCE_INIT;
        this.buyWaitCounter = 0;
        this.consecutiveBuyMatches = 0;
    }

    public double getSellPrice() { return sellPrice; }
    public double getBuyPrice()  { return buyPrice; }

    public int getSellPatience()    { return sellPatience; }
    public int getBuyPatience()     { return buyPatience; }
    public int getSellWaitCounter() { return sellWaitCounter; }
    public int getBuyWaitCounter()  { return buyWaitCounter; }

    public void updateSell(boolean matched, MarketRegime regime) {
        if (matched) {
            if (sellWaitCounter > 0) {
                sellPatience = Math.min(PATIENCE_MAX, sellPatience + 1);
            }
            sellWaitCounter = 0;
            consecutiveSellMatches++;

            if (regime.isSellerScarce()) {
                sellPrice = Math.min(MAX_PRICE, sellPrice + STEP);
                consecutiveSellMatches = 0;
            } else {
                if (consecutiveSellMatches >= PROFIT_TEST_THRESHOLD) {
                    sellPrice = Math.min(MAX_PRICE, sellPrice + STEP);
                    consecutiveSellMatches = 0;
                }
            }
        } else {
            consecutiveSellMatches = 0;
            sellWaitCounter++;

            if (sellWaitCounter >= sellPatience) {
                sellPrice = Math.max(sellFloor, sellPrice - STEP);
                sellPatience = Math.max(PATIENCE_MIN, sellPatience - 1);
                sellWaitCounter = 0;
            }
        }
    }

    public void updateBuy(boolean matched, MarketRegime regime) {
        if (matched) {
            if (buyWaitCounter > 0) {
                buyPatience = Math.min(PATIENCE_MAX, buyPatience + 1);
            }
            buyWaitCounter = 0;

            buyPrice = Math.max(buyFloor, buyPrice - STEP); // DEVIATION from upstream: buy floor as a parameter, 0.077 here; identical to the original with 0.08
            consecutiveBuyMatches = 0;
        } else {
            consecutiveBuyMatches = 0;
            buyWaitCounter++;

            if (buyWaitCounter >= buyPatience) {
                buyPrice = Math.min(buyCap, buyPrice + STEP); // DEVIATION from upstream: own buy cap instead of MAX_PRICE
                buyPatience = Math.max(PATIENCE_MIN, buyPatience - 1);
                buyWaitCounter = 0;
            }
        }
    }

    public void updateSell(boolean matched) {
        updateSell(matched, new MarketRegime());
    }

    public void updateBuy(boolean matched) {
        updateBuy(matched, new MarketRegime());
    }
}
