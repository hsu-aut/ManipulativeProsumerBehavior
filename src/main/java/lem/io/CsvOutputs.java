package lem.io;

import lem.config.ManipulationProfiles;
import lem.config.SimulationConfig;
import lem.metrics.DailyAggregator;
import lem.metrics.PriceSetters;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;
import lem.strategy.r8.ManipulatorLimits;
import lem.strategy.r8.ManipulatorParams;
import lem.strategy.r8.Withholding;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CsvOutputs {
    private CsvOutputs() { }

    public static void writeAll(Path output, List<DailyResult> daily, ManipulatorParams manipulator,
            Withholding withholding, RawDataMode rawData, boolean publicData, boolean forecastErrors)
            throws IOException {
        Files.createDirectories(output);
        removeManagedCsvFiles(output);
        // the sham offer columns only with forecast errors.
        writeDaily(output.resolve("weekly_metrics.csv"), daily, forecastErrors);
        writeSeasonalEnergyFlowSummary(output.resolve("seasonal_energy_flow_summary.csv"), daily);
        writeIntervals(output.resolve("interval_metrics.csv"), daily);
        writeAgents(output.resolve("agent_metrics.csv"), daily);
        writeIndividualUtilities(output.resolve("individual_utilities.csv"), daily);
        // R8: only with --manipulator.
        if (manipulator != null) {
            writeManipulatorGain(output.resolve("manipulator_gain.csv"), daily, manipulator, withholding,
                    forecastErrors);
        }
        // single bids, only with --raw-data.
        if (rawData != RawDataMode.OFF) {
            writeSingleBids(output.resolve("single_bids.csv"), daily, rawData, manipulator);
        }
        // public slot data, only with --public on.
        if (publicData) {
            writePublicSlots(output.resolve("public.csv"), daily);
        }
    }

    private static void removeManagedCsvFiles(Path output) throws IOException {
        for (String filename : List.of(
                "weekly_metrics.csv",
                "seasonal_energy_flow_summary.csv",
                "interval_metrics.csv",
                "agent_metrics.csv",
                "individual_utilities.csv",
                "manipulator_gain.csv",
                "single_bids.csv",
                "public.csv")) {
            removeStaleCsv(output.resolve(filename));
        }
        try (var stream = Files.list(output)) {
            stream.filter(path -> path.getFileName().toString().matches(".+_run_\\d+\\.csv"))
                    .forEach(CsvOutputs::removeStaleCsv);
        }
    }

    /**
     * R8: one row per season and manipulator (per member of the group, in the order of the group),
     * the manipulator run against MA_REFERENCE of the same season. Utility as in individual_utilities.csv; mean
     * clearing prices over the slots with trade (the same in every row of a season); price effect in ct/kWh. With two
     * or more members the column {@code group} (members joined by "+") ends the row; with one it is absent. Only
     * with {@code --withhold} four columns end the row: share, role, withheld slots, withheld kWh.
     */
    private static void writeManipulatorGain(Path path, List<DailyResult> results, ManipulatorParams params,
            Withholding withholding, boolean forecastErrors) throws IOException {
        boolean group = params.households().size() > 1;
        String groupColumn = group ? ";" + String.join("+", params.households()) : "";
        try (PrintWriter out = writer(path)) {
            out.println("season;household;eeg_group;behavior;fixed_limit;limit_sell;limit_buy;x;step;L;U;utility_manipulator_eur;utility_ma_eur;gain_eur;own_active_slots;manipulated_slots_sell;manipulated_slots_buy;share_manipulated;mean_clearing_price_ma;mean_clearing_price_manipulator;price_effect_ct;utility_own_limit_eur;gain_strategic_eur;gain_manipulation_eur;gain_price_effect_eur;gain_allocation_effect_eur;slots_price_setter_manipulator;slots_served_manipulator;share_price_setter;share_served;mean_clearing_price_own_limit"
                    + (forecastErrors ? ";gain_quantity_deviation_eur" : "")
                    + (params.behavior() == ManipulatorParams.Behavior.TRIGGER ? ";trigger;depth" : "") // only with TRIGGER
                    + (params.buyTrigger() != null ? ";trigger_buy" : "") // only with --trigger-buy
                    + (group ? ";group" : "") // only with two or more members
                    // only with --withhold (with a group after the column group)
                    + (withholding.active()
                            ? ";withhold_share;withhold_role;withheld_slots;withheld_quantity_kwh"
                            : ""));
            for (DailyResult run : results) for (String id : params.households()) {
                if (run.scenario() != ManipulationScenario.R8_MANIPULATOR) continue;
                DailyResult reference = findResult(results, run.season(), ManipulationScenario.MA_REFERENCE);
                if (reference == null) throw new IllegalStateException("No MA_REFERENCE run for " + run.season() + ".");
                TrueType any = run.intervals().stream().flatMap(i -> i.trueTypes().stream())
                        .filter(t -> t.participant().id().equals(id)).findFirst().orElseThrow();
                ManipulatorLimits limits = ManipulatorLimits.of(params, any.sellerOpportunityCost(), any.buyerWillingnessToPay());
                double utility = DailyAggregator.participantUtilities(run).getOrDefault(id, 0.0);
                double maUtility = DailyAggregator.participantUtilities(reference).getOrDefault(id, 0.0);
                int active = 0, flaggedSell = 0, flaggedBuy = 0, withheldSlots = 0;
                double withheldKWh = 0.0;
                for (IntervalResult interval : run.intervals()) for (Bid bid : interval.bids()) {
                    if (!bid.participantId().equals(id)) continue;
                    active++;
                    if (bid.capacityWithholding()) {
                        withheldSlots++;
                        withheldKWh += bid.trueQuantityKWh() - bid.reportedQuantityKWh();
                    }
                    if (bid.strategicPriceDeviation()) {
                        if (bid.role() == Role.SELL) flaggedSell++; else flaggedBuy++;
                    }
                }
                double maPrice = meanClearingPrice(reference), manipulatorPrice = meanClearingPrice(run);
                // reference bid "own limit" and the split of the gain
                DailyResult own = findResult(results, run.season(), ManipulationScenario.R8_OWN_LIMIT);
                if (own == null) throw new IllegalStateException("No R8_OWN_LIMIT run for " + run.season() + ".");
                double ownUtility = DailyAggregator.participantUtilities(own).getOrDefault(id, 0.0);
                PriceSetters.Split split = PriceSetters.split(run, own, id);
                int setterSlots = 0, servedSlots = 0;
                for (IntervalResult interval : run.intervals()) {
                    if (PriceSetters.of(interval).isSetter(id)) setterSlots++;
                    for (Bid bid : interval.bids()) {
                        if (bid.participantId().equals(id)
                                && PriceSetters.allocated(bid, PriceSetters.settlementsById(interval)) > 0.0) servedSlots++;
                    }
                }
                // a pure consumer has no EEG group and no sell limit L: both columns stay empty
                boolean consumer = !any.participant().isProsumer();
                out.printf(Locale.US, "%s;%s;%s;%s;%s;%.6f;%.6f;%.6f;%.6f;%s;%.6f;%.6f;%.6f;%.6f;%d;%d;%d;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%d;%d;%.6f;%.6f;%.6f%s%s%s%s%s%n",
                        run.season().label(), id,
                        consumer ? "" : Integer.toString(TruePriceModel.eegGroup(any.participant())),
                        params.behavior().name().toLowerCase(Locale.ROOT), params.fixedLimit() ? "on" : "off",
                        params.sellLimit(), params.buyLimit(), params.x(), params.step(),
                        consumer ? "" : String.format(Locale.US, "%.6f", limits.sell()), limits.buy(),
                        utility, maUtility, utility - maUtility, active, flaggedSell, flaggedBuy,
                        active == 0 ? 0.0 : (double) (flaggedSell + flaggedBuy) / active, maPrice, manipulatorPrice,
                        (manipulatorPrice - maPrice) * 100.0,
                        ownUtility, ownUtility - maUtility, utility - ownUtility, split.priceEffect(),
                        split.allocationEffect(), setterSlots, servedSlots,
                        active == 0 ? 0.0 : (double) setterSlots / active, active == 0 ? 0.0 : (double) servedSlots / active,
                        meanClearingPrice(own),
                        forecastErrors ? String.format(Locale.US, ";%.6f",
                                PriceSetters.netTermSum(run, id) - PriceSetters.netTermSum(own, id)) : "",
                        params.behavior() == ManipulatorParams.Behavior.TRIGGER
                                ? ";" + (params.trigger() != null ? params.trigger().text() : params.priceCondition().text())
                                        + ";" + params.triggerDepth().text() : "", // price_condition:<dV>,<dK>
                        params.buyTrigger() != null ? ";" + params.buyTrigger().text() : "",
                        groupColumn,
                        withholding.active() ? String.format(Locale.US, ";%.6f;%s;%d;%.6f", withholding.share(),
                                withholding.roleToken(), withheldSlots, withheldKWh) : "");
            }
        }
    }

    /**
     * one row per active bid ({@code Bid.active()}) or withheld bid ({@code capacityWithholding},
     * also with reported quantity 0) in every run of the list; with {@code MANIPULATOR} only
     * the bids of the manipulators (all members of the group). {@code manipulated} = price deviation or
     * quantity deviation. Clearing price and "bounded" are empty in slots without trade, the EEG group is
     * empty for consumers.
     */
    private static void writeSingleBids(Path path, List<DailyResult> results, RawDataMode mode,
            ManipulatorParams manipulator) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;scenario;slot;time;household;eeg_group;role;true_price;reported_price;forecast_quantity_kwh;actual_quantity_kwh;reported_quantity_kwh;allocated_quantity_kwh;payment_eur;utility_slot_eur;grid_eur;manipulated;price_setter;clearing_price;clearing_price_bounded");
            for (DailyResult run : results) for (IntervalResult interval : run.intervals()) {
                Map<String, ParticipantSettlement> settlements = PriceSetters.settlementsById(interval);
                Map<String, String> eegGroups = new HashMap<>();
                for (TrueType type : interval.trueTypes()) {
                    eegGroups.put(type.participant().id(),
                            type.participant().isProsumer() ? Integer.toString(TruePriceModel.eegGroup(type.participant())) : "");
                }
                PriceSetters.Slot setters = PriceSetters.of(interval);
                String clearing = interval.localTradeOccurred()
                        ? String.format(Locale.US, "%.6f", interval.clearingPriceEURPerKWh()) : "";
                String bounded = interval.localTradeOccurred() ? (interval.clearingPriceBounded() ? "yes" : "no") : "";
                for (Bid bid : interval.bids()) {
                    // a withheld bid is written even with quantity 0 (inactive)
                    if (!bid.active() && !bid.capacityWithholding()) continue;
                    if (mode == RawDataMode.MANIPULATOR && !manipulator.households().contains(bid.participantId())) continue;
                    ParticipantSettlement settlement = settlements.get(bid.participantId());
                    boolean setter = bid.equals(setters.sellSetter()) || bid.equals(setters.buySetter());
                    // forecast quantity = quantity the bid is based on; actual quantity in the role of the bid
                    double actualQuantity = 0.0;
                    for (TrueType type : interval.trueTypes()) {
                        if (type.participant().id().equals(bid.participantId()) && type.role() == bid.role()) {
                            actualQuantity = type.quantityKWh();
                        }
                    }
                    // manipulated = price deviation or withheld quantity (the flag alone, share 0, does not count)
                    boolean manipulated = bid.strategicPriceDeviation()
                            || (bid.capacityWithholding() && bid.trueQuantityKWh() - bid.reportedQuantityKWh() > 1e-9);
                    double gridTerm = PriceSetters.netTerm(interval, bid.participantId());
                    if (Math.abs(gridTerm) < 5e-7) gridTerm = 0.0; // no "-0.000000" from rounding noise
                    out.printf(Locale.US, "%s;%s;%d;%s;%s;%s;%s;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%s;%s;%s;%s%n",
                            run.season().label(), run.scenario().label(), interval.slot(), interval.time(),
                            bid.participantId(), eegGroups.getOrDefault(bid.participantId(), ""),
                            bid.role() == Role.SELL ? "Sell" : "Buy",
                            bid.truePriceEURPerKWh(), bid.reportedPriceEURPerKWh(), bid.trueQuantityKWh(),
                            actualQuantity,
                            bid.reportedQuantityKWh(), PriceSetters.allocated(bid, settlements),
                            settlement == null ? 0.0 : settlement.paymentEUR(),
                            settlement == null ? 0.0 : settlement.utilityEUR(), gridTerm,
                            manipulated ? "yes" : "no", setter ? "yes" : "no", clearing, bounded);
                }
            }
        }
    }

    /**
     * one row per run (scenario, season) and slot with the public values of the slot (I5, I7): trade flag,
     * clearing price (empty without trade) and the numbers of active sell and buy bids.
     */
    private static void writePublicSlots(Path path, List<DailyResult> results) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;scenario;slot;time;trade;clearing_price;active_buy_bids;active_sell_bids");
            for (DailyResult run : results) for (IntervalResult interval : run.intervals()) {
                String clearing = interval.localTradeOccurred()
                        ? String.format(Locale.US, "%.6f", interval.clearingPriceEURPerKWh()) : "";
                out.printf(Locale.US, "%s;%s;%d;%s;%s;%s;%d;%d%n",
                        run.season().label(), run.scenario().label(), interval.slot(), interval.time(),
                        interval.localTradeOccurred() ? "yes" : "no", clearing,
                        interval.activeBuyBidCount(), interval.activeSellBidCount());
            }
        }
    }

    /** Mean clearing price over the slots with local trade (0 without trade). */
    private static double meanClearingPrice(DailyResult run) {
        double sum = 0.0;
        int n = 0;
        for (IntervalResult interval : run.intervals()) if (interval.localTradeOccurred()) {
            sum += interval.clearingPriceEURPerKWh();
            n++;
        }
        return n == 0 ? 0.0 : sum / n;
    }

    private static void removeStaleCsv(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException lockedFile) {
            System.err.printf("CSV file is locked and was not removed: %s%n", path.getFileName());
        }
    }

    /** with {@code fake} four sham offer columns follow; otherwise the header is unchanged. */
    private static void writeDaily(Path path, List<DailyResult> results, boolean fake) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;week_start;week_end;market;scenario;social_welfare_eur;participant_fgp_eur;honest_fgp_eur;manipulator_fgp_eur;match_rate;seller_side_match_rate;buyer_side_match_rate;lem_quota;lem_volume_kwh;heat_pump_load_kwh;pv_generation_kwh;total_consumption_kwh;self_consumption_kwh;self_supply_kwh;self_consumption_rate;autarky_degree;local_pv_utilization_rate;local_consumption_coverage_rate;battery_charge_kwh;battery_discharge_kwh;battery_losses_kwh;battery_cycles;mean_battery_soc;end_mean_battery_soc;main_market_import_kwh;main_market_export_kwh;local_trade_share;effective_buyer_settlement_price_eur_per_kwh;operator_balance_eur;penalties_eur;penalty_rebates_eur;core_payment_adjustment_distance_eur;core_max_violation_before_eur;core_tested_constraints;core_binding_constraints;minimum_participant_utility_eur;median_participant_utility_eur"
                    + (fake ? ";sham_offers_count;sham_offers_reported_kwh;sham_offers_traded_kwh;sham_offers_trade_share" : ""));
            for (DailyResult r : results) out.printf(Locale.US,
                    "%s;%s;%s;%s;%s;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%d;%d;%.6f;%.6f%s%n",
                    r.season().label(), r.season().weekStart(), r.season().weekEnd(), r.marketType().label(), r.scenario().label(), r.socialWelfareEUR(), r.participantUtilityEUR(),
                    r.honestUtilityEUR(), r.manipulatorUtilityEUR(), r.matchRate(), r.sellerSideMatchRate(),
                    r.buyerSideMatchRate(), r.lemQuota(), r.lemVolumeKWh(), r.heatPumpLoadKWh(),
                    r.pvGenerationKWh(), r.totalConsumptionKWh(), r.selfConsumptionKWh(), r.selfSupplyKWh(), r.selfConsumptionRate(),
                    r.autarkyDegree(), r.localPvUtilizationRate(), r.localConsumptionCoverageRate(),
                    r.batteryChargeKWh(), r.batteryDischargeKWh(), r.batteryLossKWh(), r.batteryCycles(),
                    r.meanBatterySoc(), r.endMeanBatterySoc(),
                    r.mainMarketImportKWh(), r.mainMarketExportKWh(), r.localTradeShare(), r.effectiveBuyerSettlementPriceEURPerKWh(),
                    r.operatorBalanceEUR(), r.penaltiesEUR(), r.penaltyRebatesEUR(),
                    r.corePaymentAdjustmentDistanceEUR(), r.coreMaxViolationBeforeEUR(),
                    r.coreTestedConstraints(), r.coreBindingConstraints(),
                    r.minimumParticipantUtilityEUR(), r.medianParticipantUtilityEUR(), fake ? fakeColumns(r) : "");
        }
    }

    private static String fakeColumns(DailyResult run) {
        ShamOffers f = ShamOffers.of(run);
        return String.format(Locale.US, ";%d;%.6f;%.6f;%.6f", f.count(), f.reportedKWh(), f.tradedKWh(), f.tradeShare());
    }

    private static void writeSeasonalEnergyFlowSummary(Path path, List<DailyResult> results) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;week_start;week_end;total_consumption_kwh;pv_generation_kwh;self_consumption_kwh;self_consumption_rate_percent;lem_volume_kwh;local_trade_share_percent;local_pv_utilization_kwh;local_pv_utilization_rate_percent;autarky_degree_percent;main_market_export_kwh;main_market_import_kwh;withhold_lem_volume_kwh;withholding_lem_volume_change_percent");
            for (Season season : Season.values()) {
                DailyResult reference = findResult(results, season, ManipulationScenario.MA_REFERENCE);
                if (reference == null) continue;
                double localPvUtilizationKWh = Math.min(reference.selfConsumptionKWh() + reference.lemVolumeKWh(),
                        reference.pvGenerationKWh());
                // The last two columns compare with a withholding scenario; no such run exists, so both are 0.
                out.printf(Locale.US,
                        "%s;%s;%s;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f%n",
                        season.label(), season.weekStart(), season.weekEnd(),
                        reference.totalConsumptionKWh(), reference.pvGenerationKWh(), reference.selfConsumptionKWh(),
                        reference.selfConsumptionRate() * 100.0, reference.lemVolumeKWh(),
                        reference.localTradeShare() * 100.0, localPvUtilizationKWh,
                        reference.localPvUtilizationRate() * 100.0, reference.autarkyDegree() * 100.0,
                        reference.mainMarketExportKWh(), reference.mainMarketImportKWh(), 0.0, 0.0);
            }
        }
    }

    private static DailyResult findResult(List<DailyResult> results, Season season, ManipulationScenario scenario) {
        return results.stream()
                .filter(result -> result.season() == season && result.scenario() == scenario)
                .findFirst().orElse(null);
    }

    private static void writeIntervals(Path path, List<DailyResult> results) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;week_start;week_end;market;scenario;slot;time;local_volume_kwh;submitted_supply_kwh;submitted_demand_kwh;true_supply_kwh;true_demand_kwh;heat_pump_load_kwh;pv_generation_kwh;total_consumption_kwh;self_consumption_kwh;self_supply_kwh;battery_charge_kwh;battery_discharge_kwh;battery_losses_kwh;mean_battery_soc;main_market_import_kwh;main_market_export_kwh;social_welfare_eur;participant_fgp_eur;match_rate;seller_side_match_rate;buyer_side_match_rate;lem_quota;effective_buyer_settlement_price_eur_per_kwh;operator_balance_eur;penalties_eur;penalty_rebates_eur;core_payment_adjustment_distance_eur;core_max_violation_before_eur;core_tested_constraints;core_binding_constraints;local_trade_occurred;clearing_price_eur_per_kwh;active_buy_bid_count;active_sell_bid_count");
            for (DailyResult daily : results) for (IntervalResult r : daily.intervals()) out.printf(Locale.US,
                    "%s;%s;%s;%s;%s;%d;%s;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%d;%d;%s;%s;%d;%d%n",
                    r.season().label(), r.season().weekStart(), r.season().weekEnd(), r.marketType().label(), r.scenario().label(), r.slot(), r.time(), r.localVolumeKWh(),
                    r.submittedSupplyKWh(), r.submittedDemandKWh(), r.trueSupplyKWh(), r.trueDemandKWh(), r.heatPumpLoadKWh(),
                    r.pvGenerationKWh(), r.totalConsumptionKWh(), r.selfConsumptionKWh(), r.selfSupplyKWh(),
                    r.batteryChargeKWh(), r.batteryDischargeKWh(), r.batteryLossKWh(), r.meanBatterySoc(), r.mainMarketImportKWh(),
                    r.mainMarketExportKWh(), r.socialWelfareEUR(), r.participantUtilityEUR(),
                    r.matchRate(), r.sellerSideMatchRate(), r.buyerSideMatchRate(), r.lemQuota(),
                    r.effectiveBuyerSettlementPriceEURPerKWh(),
                    r.operatorBalanceEUR(), r.penaltiesEUR(), r.penaltyRebatesEUR(),
                    r.corePaymentAdjustmentDistanceEUR(), r.coreMaxViolationBeforeEUR(),
                    r.coreTestedConstraints(), r.coreBindingConstraints(), r.localTradeOccurred(),
                    optionalPrice(r.clearingPriceEURPerKWh()), r.activeBuyBidCount(), r.activeSellBidCount());
        }
    }

    /**
     * Cash cost of one household in one slot (column net_cash_cost_eur of agent_metrics.csv, summed over the slots).
     * Import and export are actual minus allocated quantity in the actual role; the household's own tariff w and
     * feed-in remuneration c come from the {@link TrueType}, plus the grid balancing of the settlement.
     */
    static double cashCost(TrueType type, ParticipantSettlement s) {
        double imported = type.role() == Role.BUY ? Math.max(0.0, type.quantityKWh() - s.matchedBuyKWh()) : 0.0;
        double exported = type.role() == Role.SELL ? Math.max(0.0, type.quantityKWh() - s.matchedSellKWh()) : 0.0;
        return s.paymentEUR() + imported * type.buyerWillingnessToPay() - exported * type.sellerOpportunityCost()
                + s.gridBalancingEUR() + s.penaltyEUR() - s.penaltyRebateEUR();
    }

    private static void writeAgents(Path path, List<DailyResult> results) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;week_start;week_end;market;scenario;agent;participant_type;resource_class;has_heat_pump;has_battery;generation_kwh;base_load_kwh;heat_pump_load_kwh;total_consumption_kwh;self_consumed_kwh;self_supplied_kwh;self_consumption_rate;autarky_degree;battery_charge_kwh;battery_discharge_kwh;battery_losses_kwh;mean_battery_soc;true_buy_demand_kwh;true_sell_supply_kwh;matched_buy_kwh;matched_sell_kwh;main_market_import_kwh;main_market_export_kwh;payment_eur;penalty_eur;penalty_rebate_eur;true_contribution_eur;utility_eur;net_cash_cost_eur");
            for (DailyResult daily : results) {
                Map<String, double[]> total = new HashMap<>();
                Map<String, TrueType> profile = new HashMap<>();
                for (IntervalResult interval : daily.intervals()) {
                    Map<String, ParticipantSettlement> settlementById = settlementsById(interval);
                    for (TrueType type : interval.trueTypes()) {
                        ParticipantSettlement s = settlementById.get(type.participant().id());
                        profile.putIfAbsent(type.participant().id(), type);
                        double[] row = total.computeIfAbsent(type.participant().id(), id -> new double[23]);
                        row[0] += type.generationKWh();
                        row[1] += type.baseLoadKWh();
                        row[2] += type.heatPumpLoadKWh();
                        row[3] += type.totalLoadKWh();
                        row[4] += type.directSelfConsumptionKWh() + type.batteryChargeKWh();
                        row[5] += type.directSelfConsumptionKWh() + type.batteryDischargeKWh();
                        if (type.role() == Role.BUY) row[6] += type.quantityKWh();
                        if (type.role() == Role.SELL) row[7] += type.quantityKWh();
                        if (s != null) {
                            row[8] += s.matchedBuyKWh();
                            row[9] += s.matchedSellKWh();
                            row[10] += type.role() == Role.BUY ? Math.max(0.0, type.quantityKWh() - s.matchedBuyKWh()) : 0.0;
                            row[11] += type.role() == Role.SELL ? Math.max(0.0, type.quantityKWh() - s.matchedSellKWh()) : 0.0;
                            row[12] += s.paymentEUR();
                            row[13] += s.penaltyEUR();
                            row[14] += s.penaltyRebateEUR();
                            row[15] += s.trueContributionEUR();
                            row[16] += s.utilityEUR();
                            row[22] += cashCost(type, s);
                        }
                        row[17] += type.batteryChargeKWh();
                        row[18] += type.batteryDischargeKWh();
                        row[19] += type.batteryLossKWh();
                        if (type.participant().hasBattery()) {
                            row[20] += type.batterySocAfter();
                            row[21] += 1.0;
                        }
                    }
                }
                for (var entry : total.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                    double[] v = entry.getValue();
                    TrueType type = profile.get(entry.getKey());
                    out.printf(Locale.US, "%s;%s;%s;%s;%s;%s;%s;%s;%s;%s;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f;%.6f%n", daily.season().label(),
                            daily.season().weekStart(), daily.season().weekEnd(), daily.marketType().label(), daily.scenario().label(), entry.getKey(),
                            type.participant().isProsumer() ? "prosumer" : "consumer", type.participant().resourceClass(),
                            type.participant().hasHeatPump(), type.participant().hasBattery(), v[0], v[1], v[2], v[3], v[4], v[5],
                            v[0] > SimulationConfig.MIN_ENERGY_KWH ? v[4] / v[0] : 0.0,
                            v[3] > SimulationConfig.MIN_ENERGY_KWH ? v[5] / v[3] : 0.0,
                            v[17], v[18], v[19], v[21] > 0.0 ? v[20] / v[21] : 0.0,
                            v[6], v[7], v[8], v[9], v[10], v[11], v[12], v[13], v[14], v[15], v[16], v[22]);
                }
            }
        }
    }

    private static void writeIndividualUtilities(Path path, List<DailyResult> results) throws IOException {
        try (PrintWriter out = writer(path)) {
            out.println("season;week_start;week_end;market;scenario;agent;participant_type;resource_class;has_heat_pump;has_battery;manipulation_status;is_manipulator;utility_eur");
            for (DailyResult daily : results) {
                Map<String, Double> utilities = DailyAggregator.participantUtilities(daily);
                Map<String, TrueType> profile = new HashMap<>();
                for (IntervalResult interval : daily.intervals()) for (TrueType type : interval.trueTypes()) {
                    profile.putIfAbsent(type.participant().id(), type);
                }
                for (String id : utilities.keySet().stream().sorted().toList()) {
                    String status = ManipulationProfiles.statusFor(daily.scenario(), daily.manipulators(), id);
                    TrueType type = profile.get(id);
                    out.printf(Locale.US, "%s;%s;%s;%s;%s;%s;%s;%s;%s;%s;%s;%s;%.6f%n", daily.season().label(), daily.season().weekStart(), daily.season().weekEnd(), daily.marketType().label(),
                            daily.scenario().label(), id, type.participant().isProsumer() ? "prosumer" : "consumer",
                            type.participant().resourceClass(), type.participant().hasHeatPump(), type.participant().hasBattery(),
                            status, !"truthful".equals(status), utilities.get(id));
                }
            }
        }
    }

    private static Map<String, ParticipantSettlement> settlementsById(IntervalResult interval) {
        Map<String, ParticipantSettlement> result = new HashMap<>();
        for (ParticipantSettlement settlement : interval.settlements()) {
            result.put(settlement.participantId(), settlement);
        }
        return result;
    }

    /** NaN marks "no price" (no local trade or no uniform price) and is written as an empty field. */
    private static String optionalPrice(double price) {
        return Double.isNaN(price) ? "" : String.format(Locale.US, "%.6f", price);
    }

    private static PrintWriter writer(Path path) throws IOException {
        try {
            return new PrintWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8));
        } catch (FileSystemException lockedFile) {
            Path fallback = timestampedFallback(path);
            System.err.printf("Output file is locked; wrote this export to %s instead.%n", fallback.getFileName());
            return new PrintWriter(Files.newBufferedWriter(fallback, StandardCharsets.UTF_8));
        }
    }

    private static Path timestampedFallback(Path path) {
        String filename = path.getFileName().toString();
        int extension = filename.lastIndexOf('.');
        String stem = extension >= 0 ? filename.substring(0, extension) : filename;
        String suffix = extension >= 0 ? filename.substring(extension) : "";
        return path.resolveSibling(stem + "_run_" + System.currentTimeMillis() + suffix);
    }
}
