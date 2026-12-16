package lem.data;

import lem.DailySimulation;
import lem.SeedRunChecks;
import lem.config.ExperimentConfig;
import lem.config.ExperimentPreset;
import lem.config.SimulationConfig;
import lem.forecast.ForecastChecks;
import lem.forecast.ForecastSetup;
import lem.market.AllocationSolver;
import lem.market.ClearingRulesChecks;
import lem.market.ReferenceMarket;
import lem.market.SettlementChecks;
import lem.market.TieBreakChecks;
import lem.model.Allocation;
import lem.model.Bid;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Participant;
import lem.model.ParticipantKind;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.model.TrueType;
import lem.observation.AgentObservation;
import lem.observation.FillStatus;
import lem.observation.MarketHistory;
import lem.observation.OwnSlotOutcome;
import lem.observation.PublicSlotOutcome;
import lem.strategy.BidStrategy;
import lem.strategy.MaBackgroundStrategy;
import lem.strategy.r8.ManipulatorParams;
import lem.strategy.r8.R8ManipulatorStrategy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Lightweight regression checks that require only the JDK and the repository data files. */
public final class RegressionChecks {
    private static final double EPS = 1.0e-9;
    private static final double TEST_FEED_IN_TARIFF = 0.08;

    private RegressionChecks() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected the data directory as the only argument.");
        Path data = Path.of(args[0]);
        checkHamburgCalendar();
        checkInputProfiles(data);
        checkAutumnWeekProfile(data);
        checkAllocationSolver();
        checkObservationFillStatus();
        checkObservationNoTrade();
        checkObservationBarrierAndSnapshot();
        checkPortableRunMetadata(data);
        checkCommunityPricingParameters();
        checkBatteriesOnlyAtPvHouseholds();
        checkTruePriceModels();
        checkModelParameterRanges();
        checkWeeklySimulationInvariants(data);
        TieBreakChecks.run(data);
        lem.CompositionChecks.run();
        SeedRunChecks.run(data);
        lem.WorldRunChecks.run(data);
        ForecastChecks.run(data);
        SettlementChecks.run();
        ClearingRulesChecks.run(data);
        lem.strategy.MaChecks.run(data);
        lem.strategy.r8.R8ManipulatorChecks.run(data);
        lem.io.SingleResultChecks.run(data);
        lem.io.ConsumerBuyChecks.run(data);
        lem.io.CashCostChecks.run();
        ModelEdgeChecks.run();
        lem.strategy.r8.ForecastOutputChecks.run(data, System.out);
        System.out.println("All regression checks passed.");
    }

    private static void checkHamburgCalendar() {
        check(BaseLoadProfile.isHamburgPublicHoliday(LocalDate.of(2019, 4, 19)),
                "Good Friday 2019 must use the H25 holiday profile.");
        check(BaseLoadProfile.isHamburgPublicHoliday(LocalDate.of(2019, 4, 22)),
                "Easter Monday 2019 must use the H25 holiday profile.");
        check(BaseLoadProfile.isHamburgPublicHoliday(LocalDate.of(2019, 10, 31)),
                "Reformation Day must be treated as a Hamburg public holiday.");
        check(!BaseLoadProfile.isHamburgPublicHoliday(LocalDate.of(2019, 4, 18)),
                "An ordinary Thursday must not be treated as a public holiday.");
    }

    /** TC3: the autumn week 14-20.10.2019 lies before the clock change and loads with 672 slots. */
    private static void checkAutumnWeekProfile(Path data) throws Exception {
        PvProfile pv = PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), Season.AUTUMN.weekStart());
        check(pv.normalizedGenerationFactor(671) >= 0.0, "The last slot (671) of the autumn week must exist.");
        expectFailure(() -> pv.normalizedGenerationFactor(672), "The autumn week has exactly 672 slots, not more.");
    }

    private static void checkInputProfiles(Path data) throws Exception {
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        PvProfile pv = PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), Season.SUMMER.weekStart());
        check(baseLoad.consumptionKWh(LocalDate.of(2019, 4, 19), 0, 3_000.0) > 0.0,
                "The Good Friday base load must be positive.");
        check(heatPump.loadKWh(0, 0, 4_000.0) >= 0.0, "The heat-pump profile must be non-negative.");
        check(pv.normalizedGenerationFactor(0) >= 0.0, "The PV factor must be non-negative.");
        expectFailure(() -> baseLoad.consumptionKWh(LocalDate.of(2019, 4, 19), 0, Double.NaN),
                "Non-finite annual base load must be rejected.");
        expectFailure(() -> pv.generationEnergyKWh(0, Double.POSITIVE_INFINITY),
                "Non-finite nominal PV power must be rejected.");
    }

    private static void checkAllocationSolver() {
        List<Bid> bids = List.of(
                bid("S1", Role.SELL, 2.0, 0.10),
                bid("S2", Role.SELL, 1.0, 0.20),
                bid("B1", Role.BUY, 1.5, 0.35),
                bid("B2", Role.BUY, 2.0, 0.15));
        AllocationSolver solver = new AllocationSolver(0L);
        Allocation reference = solver.solveReference(bids, solver.tieRanks(Season.SUMMER, bids,
                Map.of("S1", 1, "S2", 2, "B1", 3, "B2", 4)));
        checkClose(2.0, reference.totalVolumeKWh(), "Unexpected merit-order volume.");
        checkClose(0.40, reference.reportedWelfare(), "Unexpected merit-order welfare.");
        checkClose(0.125, solver.uniformMarginalPrice(reference), "Unexpected marginal reference price.");
    }

    private static Bid bid(String id, Role role, double quantity, double price) {
        return new Bid(id, role, 0, quantity, quantity, price, price, false, false);
    }

    /** Hand-built slot: the solver example above plus a fully withheld seller S3 and a non-bidder X. */
    private static IntervalResult observationExampleSlot(int slot) {
        List<TrueType> types = List.of(trueType("S1", Role.SELL, 2.0, slot), trueType("S2", Role.SELL, 1.0, slot),
                trueType("S3", Role.SELL, 1.0, slot), trueType("B1", Role.BUY, 1.5, slot),
                trueType("B2", Role.BUY, 2.0, slot), trueType("X", Role.INACTIVE, 0.0, slot));
        List<Bid> bids = List.of(
                bid("S1", Role.SELL, 2.0, 0.10),
                bid("S2", Role.SELL, 1.0, 0.20),
                new Bid("S3", Role.SELL, 0, 1.0, 0.0, 0.12, 0.12, false, true),
                bid("B1", Role.BUY, 1.5, 0.35),
                bid("B2", Role.BUY, 2.0, 0.15));
        return new ReferenceMarket(0L, null, null).clearInterval(Season.SUMMER, ManipulationScenario.MA_REFERENCE, slot, types, bids);
    }

    /** Hand-built slot without local trade: the only buyer bids below the only seller's ask. */
    private static IntervalResult observationNoTradeSlot(int slot) {
        List<TrueType> types = List.of(trueType("S1", Role.SELL, 2.0, slot), trueType("B1", Role.BUY, 1.5, slot));
        List<Bid> bids = List.of(bid("S1", Role.SELL, 2.0, 0.30), bid("B1", Role.BUY, 1.5, 0.20));
        return new ReferenceMarket(0L, null, null).clearInterval(Season.SUMMER, ManipulationScenario.MA_REFERENCE, slot, types, bids);
    }

    private static TrueType trueType(String id, Role role, double quantity, int slot) {
        Participant participant = new Participant(id, 0, role == Role.BUY ? ParticipantKind.CONSUMER : ParticipantKind.PROSUMER,
                "test", 3_000.0, 0.0, false, 0.0, false, 0.0, 0.0);
        double net = role == Role.SELL ? quantity : role == Role.BUY ? -quantity : 0.0;
        return new TrueType(participant, slot, 0.0, 0.0, 0.0, 0.0, net, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, net, role,
                quantity, TEST_FEED_IN_TARIFF, SimulationConfig.GRID_BUY_PRICE);
    }

    private static OwnSlotOutcome onlyOwnOutcome(MarketHistory history, String id, int currentSlot) {
        List<OwnSlotOutcome> own = history.observationFor(trueType(id, Role.SELL, 1.0, currentSlot)).ownHistory();
        check(own.size() == 1, "Expected exactly one own outcome for " + id + ", found " + own.size() + ".");
        return own.get(0);
    }

    /**
     * R3 (06.11.2026): the agent does not see the traded volume (I6), because the market does not publish it.
     * The public record has exactly the fields I5 and I7; no type the agent can reach (AgentObservation and its
     * parts) has any accessor named like a volume. The evaluation side still has the volume in IntervalResult.
     */
    private static void checkVolumeHiddenFromAgent(IntervalResult exampleSlot) {
        List<String> components = java.util.Arrays.stream(PublicSlotOutcome.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList();
        check(components.equals(List.of("slot", "localTradeOccurred", "clearingPrice", "activeBuyBidCount", "activeSellBidCount")),
                "The public record the agent sees must hold exactly slot, trade flag, price (I5) and bid counts (I7); found "
                        + components + ".");
        for (Class<?> agentType : List.of(lem.observation.AgentObservation.class, PublicSlotOutcome.class, OwnSlotOutcome.class)) {
            for (java.lang.reflect.Method method : agentType.getMethods()) {
                check(!method.getName().toLowerCase(java.util.Locale.ROOT).contains("volume"),
                        "The agent must not reach a volume (I6): " + agentType.getSimpleName() + "." + method.getName() + ".");
            }
        }
        checkClose(2.0, exampleSlot.localVolumeKWh(), "The evaluation side must keep the traded volume of the example slot.");
    }

    /** Test 1 and 2: fill status of the solver example, including an inactive (fully withheld) bid. */
    private static void checkObservationFillStatus() {
        IntervalResult exampleSlot = observationExampleSlot(0);
        MarketHistory history = MarketHistory.of(List.of(exampleSlot));
        PublicSlotOutcome market = history.publicOutcomes().get(0);
        check(market.localTradeOccurred(), "The example slot must report local trade.");
        checkClose(0.125, market.clearingPrice().orElseThrow(), "The example slot must publish its uniform price.");
        checkVolumeHiddenFromAgent(exampleSlot);
        check(market.activeBuyBidCount() == 2 && market.activeSellBidCount() == 2,
                "Only active bids may be counted; the withheld S3 bid must not count.");

        OwnSlotOutcome s1 = onlyOwnOutcome(history, "S1", 1);
        check(s1.fillStatus() == FillStatus.FULL && s1.role() == Role.SELL, "S1 must be fully filled as seller.");
        checkClose(2.0, s1.matchedKWh(), "S1 matched quantity.");
        checkClose(-0.25, s1.paymentEUR(), "S1 as seller receives 2.0 kWh x 0.125 EUR/kWh.");
        check(s1.truePriceEURPerKWh() == 0.10, "The own outcome must carry the own true price of the bid.");
        check(!s1.manipulated(), "A truthful bid must not be flagged as manipulated.");
        check(onlyOwnOutcome(history, "S2", 1).fillStatus() == FillStatus.NONE, "S2 must not be filled.");
        check(onlyOwnOutcome(history, "B1", 1).fillStatus() == FillStatus.FULL, "B1 must be fully filled.");
        OwnSlotOutcome b2 = onlyOwnOutcome(history, "B2", 1);
        check(b2.fillStatus() == FillStatus.PARTIAL && b2.role() == Role.BUY, "B2 must be partially filled as buyer.");
        checkClose(0.5, b2.matchedKWh(), "B2 matched quantity.");
        checkClose(0.0625, b2.paymentEUR(), "B2 as buyer pays 0.5 kWh x 0.125 EUR/kWh.");
        OwnSlotOutcome s3 = onlyOwnOutcome(history, "S3", 1);
        check(s3.fillStatus() == FillStatus.NO_ACTIVE_BID, "A fully withheld bid must be NO_ACTIVE_BID, not NONE.");
        check(s3.manipulated(), "A withheld bid must be flagged as manipulated.");
        check(history.observationFor(trueType("X", Role.INACTIVE, 0.0, 1)).ownHistory().isEmpty(),
                "A participant without bid must have no own outcome.");
    }

    /** Test 3: a slot without local trade publishes no price. */
    private static void checkObservationNoTrade() {
        MarketHistory history = MarketHistory.of(List.of(observationExampleSlot(0), observationNoTradeSlot(1)));
        PublicSlotOutcome market = history.publicOutcomes().get(1);
        check(!market.localTradeOccurred() && market.clearingPrice().isEmpty(),
                "A slot without local trade must publish an empty clearing price.");
        check(market.slot() == 1, "Public outcomes must keep their slot index.");
        List<OwnSlotOutcome> s1 = history.observationFor(trueType("S1", Role.SELL, 1.0, 2)).ownHistory();
        check(s1.size() == 2 && s1.get(1).fillStatus() == FillStatus.NONE,
                "The own history must contain the unfilled bid of the no-trade slot.");
    }

    /** Test 4: information barrier, fixed snapshot length (no look-ahead) and read-only lists. */
    private static void checkObservationBarrierAndSnapshot() {
        MarketHistory.Recorder recorder = new MarketHistory.Recorder();
        recorder.record(observationExampleSlot(0));
        MarketHistory early = recorder.snapshot();
        recorder.record(observationNoTradeSlot(1));
        MarketHistory late = recorder.snapshot();
        check(early.size() == 1 && late.size() == 2, "A snapshot must keep its length after later records.");
        AgentObservation earlyS1 = early.observationFor(trueType("S1", Role.SELL, 1.0, 1));
        check(earlyS1.publicHistory().size() == 1 && earlyS1.ownHistory().size() == 1,
                "An early snapshot must not show slots recorded later.");
        checkClose(2.0, earlyS1.ownHistory().get(0).matchedKWh(), "The observation must contain only S1's own result.");
        expectFailure(() -> late.observationFor(trueType("S1", Role.SELL, 1.0, 1)),
                "An observation for a slot already in the history would be look-ahead.");
        expectFailure(() -> recorder.record(observationNoTradeSlot(1)), "Slots must be recorded in increasing order.");
        expectUnsupported(() -> late.publicOutcomes().clear(), "Public history must be read-only.");
        expectUnsupported(() -> earlyS1.ownHistory().clear(), "Own history must be read-only.");
        expectUnsupported(() -> earlyS1.recentOwn(Role.SELL, 5).clear(), "Windowed lists must be read-only.");
        check(earlyS1.recentOwn(Role.BUY, 5).isEmpty() && earlyS1.recentOwn(Role.SELL, 5).size() == 1,
                "Own windows must be separated by role.");

        for (Class<?> type : List.of(MarketHistory.class, MarketHistory.Recorder.class, AgentObservation.class)) {
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isPublic(method.getModifiers())) continue;
                String returned = method.getGenericReturnType().getTypeName();
                boolean ownTypeAccessor = type == AgentObservation.class && method.getName().equals("ownType");
                check(ownTypeAccessor || !(returned.contains("Bid") || returned.contains("ParticipantSettlement")
                                || returned.contains("IntervalResult") || returned.contains("TrueType")),
                        "Information barrier: " + type.getSimpleName() + "." + method.getName() + " returns " + returned);
            }
        }
    }

    private static void checkPortableRunMetadata(Path data) throws Exception {
        SimulationConfig simulationConfig = new SimulationConfig(data, Path.of("output"));
        String json = ExperimentConfig.forPreset(ExperimentPreset.LEAN_MAIN)
                .toJson(simulationConfig, 0L);
        check(json.contains("\"data_dir\": \"data\""),
                "Run metadata must store the repository data directory as a portable path.");
        check(json.contains("\"output_dir\": \"output\""),
                "Run metadata must store the repository output directory as a portable path.");
    }

    private static void checkCommunityPricingParameters() {
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        check(participants.size() == 33, "The default community must contain 33 participants.");
        for (int offset = 0; offset < participants.size(); offset++) {
            int communityIndex = offset + 1;
            Participant participant = participants.get(offset);
            checkClose((communityIndex % 6) * 0.003, participant.buyerValueDiscount(),
                    "Buyer discount must follow the common community-index rule for " + participant.id() + ".");
        }
    }

    private static void checkBatteriesOnlyAtPvHouseholds() {
        int batteries = 0;
        for (Participant participant : CommunityFactory.community(Composition.Z0)) {
            if (!participant.hasBattery()) continue;
            batteries++;
            check(participant.pvNominalPowerKW() > 0.0,
                    "Every participant with a battery must have PV: " + participant.id() + ".");
        }
        check(batteries == 10, "The default community must contain exactly 10 batteries (P01-P10), found " + batteries + ".");
    }

    private static void checkTruePriceModels() {
        checkEegGroups();
    }

    /**
     * R1: EEG groups against a hand table. Seller cost = tariff of group (number - 1) mod 7, written out for all 33
     * participants; buyer value = grid price minus discount.
     */
    private static void checkEegGroups() {
        Map<String, Double> expected = new java.util.LinkedHashMap<>();
        String[] ids = {"P01", "P02", "P03", "P04", "P05", "P06", "P07", "P08", "P09", "P10", "P11", "P12", "P13",
                "P14", "P15", "P16", "P17", "P18", "P19", "P20", "P21", "P22", "C01", "C02", "C03", "C04", "C05", "C06",
                "C07", "C08", "C09", "C10", "C11"};
        double[] tariffs = {0.0820, 0.0811, 0.0803, 0.0794, 0.0786, 0.0778, 0.0770, // P01-P07
                0.0820, 0.0811, 0.0803, 0.0794, 0.0786, 0.0778, 0.0770,                // P08-P14 (P11 = 7.94 ct)
                0.0820, 0.0811, 0.0803, 0.0794, 0.0786, 0.0778, 0.0770,                // P15-P21
                0.0820,                                                                // P22
                0.0811, 0.0803, 0.0794, 0.0786, 0.0778, 0.0770,                        // C01-C06
                0.0820, 0.0811, 0.0803, 0.0794, 0.0786};                               // C07-C11
        for (int i = 0; i < ids.length; i++) expected.put(ids[i], tariffs[i]);
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        check(participants.size() == expected.size(), "The EEG hand table must cover all 33 participants.");
        int[] prosumersPerGroup = new int[7];
        for (Participant participant : participants) {
            Double tariff = expected.get(participant.id());
            check(tariff != null, "Hand table misses " + participant.id() + ".");
            check(TruePriceModel.EEG_GROUPS.sellerCost(participant) == tariff,
                    "EEG_GROUPS seller cost of " + participant.id() + " must be " + tariff + ".");
            check(TruePriceModel.eegGroupTariff(TruePriceModel.eegGroup(participant)) == tariff,
                    "Group and tariff of " + participant.id() + " must agree.");
            check(TruePriceModel.EEG_GROUPS.buyerValue(participant)
                            == SimulationConfig.GRID_BUY_PRICE - participant.buyerValueDiscount(),
                    "EEG_GROUPS buyer value of " + participant.id() + " must be the grid price minus the discount.");
            if (participant.id().startsWith("P")) prosumersPerGroup[TruePriceModel.eegGroup(participant)]++;
        }
        check(java.util.Arrays.equals(prosumersPerGroup, new int[] {4, 3, 3, 3, 3, 3, 3}),
                "The 22 prosumers must spread 4/3/3/3/3/3/3 over the EEG groups; found "
                        + java.util.Arrays.toString(prosumersPerGroup) + ".");
        Participant p11 = participants.stream().filter(p -> p.id().equals("P11")).findFirst().orElseThrow();
        check(TruePriceModel.eegGroup(p11) == 3 && TruePriceModel.EEG_GROUPS.sellerCost(p11) == 0.0794,
                "P11 must be in EEG group 3 (7.94 ct).");
    }

    private static void checkModelParameterRanges() {
        check(SimulationConfig.GRID_BUY_PRICE > TruePriceModel.minEegGroupTariff(),
                "Grid buy price must exceed the feed-in tariff.");
        check(SimulationConfig.BATTERY_SOC_MIN <= SimulationConfig.BATTERY_INITIAL_SOC
                        && SimulationConfig.BATTERY_INITIAL_SOC <= SimulationConfig.BATTERY_SOC_MAX,
                "Initial battery SOC must lie within its bounds.");
        check(SimulationConfig.BATTERY_CHARGE_EFFICIENCY > 0.0
                        && SimulationConfig.BATTERY_CHARGE_EFFICIENCY <= 1.0,
                "Battery charge efficiency must lie within (0, 1].");
        check(SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY > 0.0
                        && SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY <= 1.0,
                "Battery discharge efficiency must lie within (0, 1].");
    }

    private static void checkWeeklySimulationInvariants(Path data) throws Exception {
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        PvProfile pv = PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), Season.SUMMER.weekStart());
        DailySimulation simulation = new DailySimulation(participants, baseLoad, Map.of(Season.SUMMER, pv),
                heatPump, TruePriceModel.EEG_GROUPS, ForecastSetup.OFF);
        DailyResult reference = simulation.runWithStrategy(Season.SUMMER, new ReferenceMarket(0L, null, null),
                ManipulationScenario.MA_REFERENCE, Set.of(), MaBackgroundStrategy::new);

        check(reference.intervals().size() == SimulationConfig.SLOTS_PER_WEEK,
                "A representative week must contain exactly 672 intervals.");
        checkApprox(expectedHeatPumpEnergy(participants, pv, heatPump), reference.heatPumpLoadKWh(), 1.0e-7,
                "Heat-pump flexibility must preserve the baseline week energy.");

        checkDailyInvariants(reference, participants);
        checkPublicMarketSignals(reference);
        checkHistoryFeedback(simulation, reference);
        checkFreshStrategyPerRun(simulation);
    }

    /**
     * Deliberately stateful test strategy: every seller ask is raised by 0.001 EUR/kWh times (1 + runs
     * already seen by this instance). It never bids truthfully, and a shared instance bids differently
     * in its second run.
     */
    private static final class RunCountingStrategy implements BidStrategy {
        private int calls;

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            double offset = 0.001 * (1 + calls++ / SimulationConfig.SLOTS_PER_WEEK);
            List<Bid> bids = new ArrayList<>();
            for (TrueType type : types) {
                if (type.role() == Role.INACTIVE || type.quantityKWh() <= SimulationConfig.MIN_ENERGY_KWH) continue;
                double truePrice = type.role() == Role.SELL ? type.sellerOpportunityCost() : type.buyerWillingnessToPay();
                double reported = type.role() == Role.SELL ? truePrice + offset : truePrice;
                bids.add(new Bid(type.participant().id(), type.role(), type.slot(), type.quantityKWh(),
                        type.quantityKWh(), truePrice, reported, false, false));
            }
            return bids;
        }
    }

    /** S5: identical results for repeated runs, supplier = instance, and the supplier removes carried-over state. */
    private static void checkFreshStrategyPerRun(DailySimulation simulation) {
        ReferenceMarket market = new ReferenceMarket(0L, null, null);
        // (a) Idempotence: same instance twice, compared on ALL DailyResult fields (records, deep equals).
        for (BidStrategy strategy : List.of(new MaBackgroundStrategy(), new R8ManipulatorStrategy(
                ManipulatorParams.defaults(List.of("P01"), ManipulatorParams.Behavior.ALWAYS)))) {
            DailyResult first = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                    Set.of("P01"), strategy);
            DailyResult second = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                    Set.of("P01"), strategy);
            check(first.equals(second), "Two runs with the same " + strategy.getClass().getSimpleName()
                    + " instance must yield identical DailyResults.");
        }
        // (b) Supplier and instance variant are identical for MA.
        DailyResult viaInstance = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                Set.of(), new MaBackgroundStrategy());
        DailyResult viaSupplier = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                Set.of(), MaBackgroundStrategy::new);
        check(viaInstance.equals(viaSupplier), "Supplier and instance variant must give identical MA results.");
        // (c) A stateful strategy differs between runs when shared, but not when created per run.
        RunCountingStrategy shared = new RunCountingStrategy();
        DailyResult sharedFirst = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                Set.of(), shared);
        DailyResult sharedSecond = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                Set.of(), shared);
        // Utility does not depend on the price here (reference market is budget-neutral), so compare the buyer price.
        check(!sharedFirst.equals(sharedSecond)
                        && Math.abs(sharedFirst.effectiveBuyerSettlementPriceEURPerKWh()
                                - sharedSecond.effectiveBuyerSettlementPriceEURPerKWh()) > 1.0e-6,
                "The stateful test strategy must change its results when the instance is shared.");
        check(!sharedFirst.equals(viaInstance), "The stateful test strategy must never bid truthfully.");
        int[] created = {0};
        Supplier<BidStrategy> factory = () -> {
            created[0]++;
            return new RunCountingStrategy();
        };
        DailyResult freshFirst = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                Set.of(), factory);
        DailyResult freshSecond = simulation.runWithStrategy(Season.SUMMER, market, ManipulationScenario.MA_REFERENCE,
                Set.of(), factory);
        check(created[0] == 2, "The supplier must be called exactly once per run; calls: " + created[0]);
        check(freshFirst.equals(freshSecond) && freshFirst.equals(sharedFirst),
                "With a supplier every run must start from a fresh strategy state.");
    }

    /** Spy: records what the strategy sees of the market history in every slot. Bids truthfully. */
    private static final class HistorySpyStrategy implements BidStrategy {
        private final BidStrategy truthful = new MaBackgroundStrategy();
        private final List<MarketHistory> snapshots = new ArrayList<>();
        private final List<Integer> slots = new ArrayList<>();
        private final List<Integer> sizesAtCall = new ArrayList<>();

        @Override
        public List<Bid> createBids(List<TrueType> types, ManipulationScenario scenario, Set<String> forced,
                MarketHistory history) {
            int slot = types.get(0).slot();
            // Must not throw: every visible slot lies before the current one (no access to slot t).
            history.observationFor(types.get(0));
            snapshots.add(history);
            slots.add(slot);
            sizesAtCall.add(history.size());
            return truthful.createBids(types, scenario, forced, history);
        }
    }

    /** S4: feedback channel in the simulation loop (exact history length, no look-ahead, fresh per run). */
    private static void checkHistoryFeedback(DailySimulation simulation, DailyResult truthfulReference) {
        HistorySpyStrategy spy = new HistorySpyStrategy();
        DailyResult first = simulation.runWithStrategy(Season.SUMMER, new ReferenceMarket(0L, null, null),
                ManipulationScenario.MA_REFERENCE, Set.of(), spy);
        DailyResult second = simulation.runWithStrategy(Season.SUMMER, new ReferenceMarket(0L, null, null),
                ManipulationScenario.MA_REFERENCE, Set.of(), spy);
        int slots = SimulationConfig.SLOTS_PER_WEEK;
        check(spy.snapshots.size() == 2 * slots, "The four-argument createBids must be called once per slot and run.");
        check(spy.sizesAtCall.get(0) == 0 && spy.sizesAtCall.get(slots) == 0,
                "The history must be empty in the first slot of every new run.");
        for (int call = 0; call < spy.snapshots.size(); call++) {
            int t = call % slots;
            DailyResult run = call < slots ? first : second;
            MarketHistory history = spy.snapshots.get(call);
            check(spy.slots.get(call) == t, "Slots must be passed in weekly order 0-671.");
            check(spy.sizesAtCall.get(call) == t && history.size() == t,
                    "In slot " + t + " the history must contain exactly " + t + " slots, also after the run.");
            if (t == 0) continue;
            PublicSlotOutcome previous = history.publicOutcomes().get(t - 1);
            IntervalResult expected = run.intervals().get(t - 1);
            check(previous.slot() == t - 1, "The last visible slot in slot " + t + " must be " + (t - 1) + ".");
            check(previous.localTradeOccurred() == expected.localTradeOccurred()
                            && previous.activeBuyBidCount() == expected.activeBuyBidCount()
                            && previous.activeSellBidCount() == expected.activeSellBidCount(),
                    "The public outcome of slot " + (t - 1) + " must match its interval result.");
            if (Double.isNaN(expected.clearingPriceEURPerKWh())) {
                check(previous.clearingPrice().isEmpty(), "Slot " + (t - 1) + " has no price and must publish none.");
            } else {
                check(previous.clearingPrice().isPresent()
                                && previous.clearingPrice().getAsDouble() == expected.clearingPriceEURPerKWh(),
                        "The price seen in slot " + t + " must equal the clearing price of slot " + (t - 1) + ".");
            }
        }
        checkApprox(truthfulReference.socialWelfareEUR(), first.socialWelfareEUR(), 0.0,
                "A history-aware truthful spy must reproduce the truthful run exactly.");
        checkApprox(first.socialWelfareEUR(), second.socialWelfareEUR(), 0.0,
                "Two runs with the same strategy instance must be identical.");
    }

    private static void checkPublicMarketSignals(DailyResult result) {
        int tradeSlots = 0, noTradeSlots = 0;
        for (IntervalResult interval : result.intervals()) {
            boolean traded = interval.localVolumeKWh() > SimulationConfig.MIN_ENERGY_KWH;
            check(interval.localTradeOccurred() == traded,
                    "The trade flag must match the local volume in slot " + interval.slot() + ".");
            if (!traded) {
                noTradeSlots++;
                check(Double.isNaN(interval.clearingPriceEURPerKWh()),
                        "A slot without local trade must publish NaN as clearing price (slot " + interval.slot() + ").");
            } else {
                tradeSlots++;
                checkApprox(interval.effectiveBuyerSettlementPriceEURPerKWh(), interval.clearingPriceEURPerKWh(),
                        1.0e-12, "The uniform clearing price must equal the effective buyer price in slot "
                                + interval.slot() + ".");
            }
            int buyBids = 0, sellBids = 0;
            for (Bid bid : interval.bids()) if (bid.active()) {
                if (bid.role() == Role.BUY) buyBids++;
                if (bid.role() == Role.SELL) sellBids++;
            }
            check(interval.activeBuyBidCount() == buyBids && interval.activeSellBidCount() == sellBids,
                    "Published bid counts must equal the active bids per role in slot " + interval.slot() + ".");
        }
        check(tradeSlots > 0 && noTradeSlots > 0,
                "The signal checks need slots with and without local trade to be meaningful.");
    }

    private static double expectedHeatPumpEnergy(List<Participant> participants, PvProfile pv,
            HeatPumpProfile heatPump) {
        double expected = 0.0;
        for (Participant participant : participants) if (participant.hasHeatPump()) {
            for (int slot = 0; slot < SimulationConfig.SLOTS_PER_WEEK; slot++) {
                int temperatureC = (int) Math.round(pv.outdoorTemperatureC(slot));
                expected += heatPump.loadKWh(temperatureC, slot % SimulationConfig.SLOTS_PER_DAY,
                        participant.heatPumpAnnualConsumptionKWh());
            }
        }
        return expected;
    }

    private static void checkDailyInvariants(DailyResult result, List<Participant> participants) {
        checkApprox(result.socialWelfareEUR() - result.operatorBalanceEUR(), result.participantUtilityEUR(),
                1.0e-7, "Participant FGP must equal welfare minus operator balance.");
        checkApprox(result.totalConsumptionKWh(),
                result.selfSupplyKWh() + result.lemVolumeKWh() + result.mainMarketImportKWh(),
                1.0e-7, "Weekly consumption balance is inconsistent.");
        checkApprox(result.pvGenerationKWh(),
                result.selfConsumptionKWh() + result.lemVolumeKWh() + result.mainMarketExportKWh(),
                1.0e-7, "Weekly PV balance is inconsistent.");

        double batteryCapacity = participants.stream().mapToDouble(Participant::batteryCapacityKWh).sum();
        double expectedEndEnergy = batteryCapacity * SimulationConfig.BATTERY_INITIAL_SOC
                + result.batteryChargeKWh() * SimulationConfig.BATTERY_CHARGE_EFFICIENCY
                - result.batteryDischargeKWh() / SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY;
        checkApprox(expectedEndEnergy, result.endMeanBatterySoc() * batteryCapacity, 1.0e-7,
                "Battery state-of-charge inventory is inconsistent.");
        double expectedLosses = result.batteryChargeKWh() * (1.0 - SimulationConfig.BATTERY_CHARGE_EFFICIENCY)
                + result.batteryDischargeKWh()
                * (1.0 / SimulationConfig.BATTERY_DISCHARGE_EFFICIENCY - 1.0);
        checkApprox(expectedLosses, result.batteryLossKWh(), 1.0e-7,
                "Battery conversion losses are inconsistent.");

        for (IntervalResult interval : result.intervals()) {
            check(interval.localVolumeKWh() >= -EPS, "Local volume must not be negative.");
            check(interval.mainMarketImportKWh() >= -EPS, "Main-market import must not be negative.");
            check(interval.mainMarketExportKWh() >= -EPS, "Main-market export must not be negative.");
            for (TrueType type : interval.trueTypes()) if (type.participant().hasBattery()) {
                check(type.batterySocAfter() >= SimulationConfig.BATTERY_SOC_MIN - EPS
                                && type.batterySocAfter() <= SimulationConfig.BATTERY_SOC_MAX + EPS,
                        "Battery SOC must remain within its configured bounds.");
            }
        }
    }

    private static void expectFailure(Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void expectUnsupported(Runnable action, String message) {
        try {
            action.run();
        } catch (UnsupportedOperationException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void checkClose(double expected, double actual, String message) {
        if (!Double.isFinite(expected) || !Double.isFinite(actual) || Math.abs(expected - actual) > EPS) {
            throw new AssertionError(message + " Expected " + expected + ", found " + actual + ".");
        }
    }

    private static void checkApprox(double expected, double actual, double tolerance, String message) {
        if (!Double.isFinite(expected) || !Double.isFinite(actual) || !Double.isFinite(tolerance)
                || tolerance < 0.0 || Math.abs(expected - actual) > tolerance) {
            throw new AssertionError(message + " Expected " + expected + ", found " + actual
                    + " (tolerance " + tolerance + ").");
        }
    }
}
