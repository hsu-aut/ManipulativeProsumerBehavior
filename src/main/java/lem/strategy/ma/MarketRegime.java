/*
 * Origin: R. Bisson / L. P. Wagner, Repository lukas-wagner/Market_Strategy_Evaluation, Commit d72db6c
 * (09.06.2026), file src/main/java/strategy/MarketRegime.java. Paper: L. P. Wagner, R. Bisson, F. Gehlhoff,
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

public class MarketRegime {

    private static final double IMBALANCE_THRESHOLD = 0.5;

    public enum Regime {
        BUYER_SCARCE,
        SELLER_SCARCE,
        BALANCED
    }

    private Regime currentRegime = Regime.BALANCED;
    private int lastNBuyers = 0;
    private int lastNSellers = 0;

    public void update(int nBuyers, int nSellers) {
        this.lastNBuyers = nBuyers;
        this.lastNSellers = nSellers;

        if (nBuyers == 0 && nSellers == 0) {
            currentRegime = Regime.BALANCED;
            return;
        }

        if (nSellers < nBuyers * (1.0 - IMBALANCE_THRESHOLD)) {
            currentRegime = Regime.SELLER_SCARCE;
        }
        else if (nBuyers < nSellers * (1.0 - IMBALANCE_THRESHOLD)) {
            currentRegime = Regime.BUYER_SCARCE;
        }
        else {
            currentRegime = Regime.BALANCED;
        }
    }

    public boolean isSellerScarce() {
        return currentRegime == Regime.SELLER_SCARCE;
    }

    public boolean isBuyerScarce() {
        return currentRegime == Regime.BUYER_SCARCE;
    }

    public Regime getCurrentRegime() { return currentRegime; }
    public int getLastNBuyers()      { return lastNBuyers; }
    public int getLastNSellers()     { return lastNSellers; }
}
