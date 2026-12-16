package lem;

import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.BatterySchedule;
import lem.data.BatteryScheduler;
import lem.data.HeatPumpProfile;
import lem.data.HeatPumpScheduler;
import lem.data.PvProfile;
import lem.data.TypeFactory;
import lem.forecast.ForecastErrors;
import lem.forecast.ForecastSetup;
import lem.forecast.ForecastTypes;
import lem.market.MarketMechanism;
import lem.metrics.DailyAggregator;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Participant;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;
import lem.observation.MarketHistory;
import lem.strategy.BidStrategy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Runs one fully specified Monday-Sunday week with identical physical inputs for every run. */
public final class DailySimulation {
    private final List<Participant> participants;
    private final BaseLoadProfile baseLoad;
    private final Map<Season, PvProfile> pvBySeason;
    private final Map<Season, Map<String, double[]>> commonHeatPumpSchedules;
    private final Map<Season, Map<String, BatterySchedule>> commonBatterySchedules;
    private final TruePriceModel truePrices;
    private final ForecastSetup forecast;

    /**
     * @param forecast OFF = bids on the actual values (default); ON = bids on the forecast, physics and settlement
     *                 with the actual values (reference market only)
     */
    public DailySimulation(List<Participant> participants, BaseLoadProfile baseLoad, Map<Season, PvProfile> pvBySeason,
            HeatPumpProfile heatPump, TruePriceModel truePrices, ForecastSetup forecast) {
        this.truePrices = java.util.Objects.requireNonNull(truePrices, "truePrices");
        this.forecast = java.util.Objects.requireNonNull(forecast, "forecast");
        this.participants = List.copyOf(participants);
        this.baseLoad = java.util.Objects.requireNonNull(baseLoad, "baseLoad");
        this.pvBySeason = new EnumMap<>(Season.class);
        this.pvBySeason.putAll(pvBySeason);
        this.commonHeatPumpSchedules = new EnumMap<>(Season.class);
        this.commonBatterySchedules = new EnumMap<>(Season.class);
        for (Map.Entry<Season, PvProfile> entry : this.pvBySeason.entrySet()) {
            Season season = entry.getKey();
            PvProfile pv = entry.getValue();
            Map<String, double[]> heatPumpSchedule = HeatPumpScheduler.schedule(this.participants, season, baseLoad, pv, heatPump);
            commonHeatPumpSchedules.put(season, heatPumpSchedule);
            commonBatterySchedules.put(season, BatteryScheduler.schedule(this.participants, season, baseLoad, pv,
                    heatPumpSchedule));
        }
    }

    /**
     * Runs with a NEW strategy instance from {@code strategyFactory}, so no strategy state can carry
     * over from earlier runs. Standard path for stateful strategies (from S6 on).
     */
    public DailyResult runWithStrategy(Season season, MarketMechanism market, ManipulationScenario scenario,
            Set<String> forcedManipulators, Supplier<? extends BidStrategy> strategyFactory) {
        java.util.Objects.requireNonNull(strategyFactory, "strategyFactory");
        BidStrategy strategy = java.util.Objects.requireNonNull(strategyFactory.get(), "strategyFactory result");
        return runWithStrategy(season, market, scenario, forcedManipulators, strategy);
    }

    public DailyResult runWithStrategy(Season season, MarketMechanism market, ManipulationScenario scenario,
            Set<String> forcedManipulators, BidStrategy strategy) {
        Map<String, double[]> schedule = commonHeatPumpSchedules.get(season);
        Map<String, BatterySchedule> batterySchedule = commonBatterySchedules.get(season);
        PvProfile pv = pvBySeason.get(season);
        if (pv == null || schedule == null || batterySchedule == null) {
            throw new IllegalArgumentException("Season " + season + " was not configured for this simulation.");
        }
        TypeFactory types = new TypeFactory(baseLoad, pv, season, schedule, batterySchedule, truePrices);
        ForecastErrors errors = null;
        if (forecast.active()) {
            if (!(market instanceof lem.market.ReferenceMarket reference) || reference.settlement() != forecast.settlement()) {
                throw new IllegalArgumentException("Forecast mode needs a reference market with settlement "
                        + forecast.settlement() + " for quantity differences.");
            }
            errors = new ForecastErrors(forecast.seed(), forecast.params(), season, participants);
        }
        List<IntervalResult> results = new ArrayList<>();
        // One recorder per run: market memory never leaks across seasons, scenarios, markets or strategies.
        MarketHistory.Recorder recorder = new MarketHistory.Recorder();
        for (int slot = 0; slot < SimulationConfig.SLOTS_PER_WEEK; slot++) {
            List<TrueType> trueTypes = types.createTypes(participants, slot);
            // Forecast mode: bids on the forecast types; physics and settlement keep the actual types.
            List<TrueType> bidTypes = errors == null ? trueTypes : ForecastTypes.of(trueTypes, errors);
            List<Bid> bids = strategy.createBids(bidTypes, scenario, forcedManipulators, recorder.snapshot());
            IntervalResult result = market.clearInterval(season, scenario, slot, trueTypes, bids);
            recorder.record(result);
            results.add(result);
        }
        return DailyAggregator.aggregate(season, scenario, market.type(), results, participants, forcedManipulators);
    }
}
