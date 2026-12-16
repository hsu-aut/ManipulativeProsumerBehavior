package lem.forecast;

/** Whether households bid on a forecast (with errors) or on the actual values (perfect foresight). */
public enum ForecastErrorModel {
    /** Perfect foresight (default, golden master). */
    OFF,
    /** Bid from the forecast, physics and settlement with the actual values (short horizon). */
    ON
}
