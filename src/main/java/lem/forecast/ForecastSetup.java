package lem.forecast;

import lem.market.QuantitySettlement;

import java.util.Objects;

/**
 * Forecast setting of a simulation run. OFF = perfect foresight (default, golden master). ON needs explicit
 * parameters, the seed from which all forecast errors are derived and the settlement of quantity differences.
 */
public record ForecastSetup(ForecastErrorModel model, ForecastErrorParams params, long seed,
        QuantitySettlement settlement) {
    public static final ForecastSetup OFF = new ForecastSetup(ForecastErrorModel.OFF, null, 0L, null);

    public ForecastSetup {
        Objects.requireNonNull(model, "model");
        if (model == ForecastErrorModel.ON && (params == null || settlement == null)) {
            throw new IllegalArgumentException("Forecast error model ON needs explicit parameters (no defaults) "
                    + "and a settlement of quantity differences.");
        }
        if (model == ForecastErrorModel.OFF && (params != null || settlement != null)) {
            throw new IllegalArgumentException("Forecast error parameters and settlement are only allowed with model ON.");
        }
    }

    public static ForecastSetup on(ForecastErrorParams params, long seed, QuantitySettlement settlement) {
        return new ForecastSetup(ForecastErrorModel.ON, Objects.requireNonNull(params, "params"), seed,
                Objects.requireNonNull(settlement, "settlement"));
    }

    public boolean active() { return model == ForecastErrorModel.ON; }
}
