package lem.market;

import lem.DailySimulation;
import lem.config.SimulationConfig;
import lem.data.BaseLoadProfile;
import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.data.HeatPumpProfile;
import lem.data.PvProfile;
import lem.model.DailyResult;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.Participant;
import lem.model.Season;
import lem.model.TruePriceModel;
import lem.random.RandomDraws;
import lem.forecast.ForecastSetup;
import lem.strategy.MaBackgroundStrategy;
import lem.strategy.r8.ManipulatorParams;
import lem.strategy.r8.R8ManipulatorStrategy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Z1: tie break by lot and the pure derivation of the lot ranks. */
public final class TieBreakChecks {
    private static final long SEED = 7L;
    private static final String AGENT = "P11";
    private static final Map<String, Integer> NUMBERS = new java.util.HashMap<>();

    static {
        for (Participant p : CommunityFactory.community(Composition.Z0)) NUMBERS.put(p.id(), p.number());
    }

    private TieBreakChecks() { }

    public static void run(Path data) throws Exception {
        checkFixedNumbers();
        checkRandomDraws();
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        BaseLoadProfile baseLoad = BaseLoadProfile.load(data.resolve(SimulationConfig.BASELOAD_FILE));
        HeatPumpProfile heatPump = HeatPumpProfile.load(data.resolve(SimulationConfig.HEAT_PUMP_FILE));
        Map<Season, PvProfile> pv = new EnumMap<>(Season.class);
        for (Season s : List.of(Season.WINTER, Season.SPRING, Season.SUMMER)) {
            pv.put(s, PvProfile.loadWeek(data.resolve(SimulationConfig.PV_FILE), s.weekStart()));
        }
        DailySimulation simulation = new DailySimulation(participants, baseLoad, pv, heatPump,
                TruePriceModel.EEG_GROUPS, ForecastSetup.OFF);
        for (Season season : pv.keySet()) checkMaWeek(simulation, season);
        checkPairedLots(simulation);
    }

    private static void checkFixedNumbers() {
        List<Participant> participants = CommunityFactory.community(Composition.Z0);
        for (int offset = 0; offset < participants.size(); offset++) {
            check(participants.get(offset).number() == offset + 1,
                    "Fixed number of " + participants.get(offset).id() + " must equal its community index.");
        }
    }

    private static void checkRandomDraws() {
        long base = RandomDraws.bits(SEED, RandomDraws.Purpose.TIE, Season.SUMMER, 100, 11);
        check(base == RandomDraws.bits(SEED, RandomDraws.Purpose.TIE, Season.SUMMER, 100, 11),
                "Equal inputs must give equal draws.");
        check(base != RandomDraws.bits(SEED + 1, RandomDraws.Purpose.TIE, Season.SUMMER, 100, 11), "Seed must matter.");
        check(base != RandomDraws.bits(SEED, RandomDraws.Purpose.TIE, Season.SPRING, 100, 11), "Season must matter.");
        check(base != RandomDraws.bits(SEED, RandomDraws.Purpose.TIE, Season.SUMMER, 101, 11), "Slot must matter.");
        check(base != RandomDraws.bits(SEED, RandomDraws.Purpose.TIE, Season.SUMMER, 100, 12), "Number must matter.");
    }

    /** The lot: same seed reproduces the run; another seed changes only who is served, not price and volume. */
    private static void checkMaWeek(DailySimulation simulation, Season season) {
        DailyResult random = ma(simulation, season, new ReferenceMarket(SEED, null, null));
        DailyResult again = ma(simulation, season, new ReferenceMarket(SEED, null, null));
        DailyResult otherSeed = ma(simulation, season, new ReferenceMarket(SEED + 1, null, null));
        check(random.intervals().equals(again.intervals()),
                "The same seed must reproduce the run exactly (" + season + ").");
        int changedBySeed = 0;
        for (int slot = 0; slot < SimulationConfig.SLOTS_PER_WEEK; slot++) {
            IntervalResult a = random.intervals().get(slot);
            IntervalResult b = otherSeed.intervals().get(slot);
            if (!a.settlements().equals(b.settlements())) changedBySeed++;
        }
        check(changedBySeed > 0, "Another seed must change who is served (" + season + ").");
    }

    /**
     * Pair test: P11 bids ALWAYS (at its limit), all others as MA, same seed. The lot ranks used
     * for clearing must be equal to the truthful run for every participant, P11 included, and equal to the pure
     * derivation from (seed, TIE, season, slot, number).
     */
    private static void checkPairedLots(DailySimulation simulation) {
        ManipulatorParams always = ManipulatorParams.defaults(List.of(AGENT), ManipulatorParams.Behavior.ALWAYS);
        for (Season season : List.of(Season.SPRING, Season.SUMMER)) {
            List<Map<String, Long>> truthfulRanks = new ArrayList<>();
            List<Map<String, Long>> manipulatedRanks = new ArrayList<>();
            DailyResult truthful = ma(simulation, season,
                    new ReferenceMarket(SEED, (slot, ranks) -> truthfulRanks.add(ranks), null));
            DailyResult manipulated = simulation.runWithStrategy(season,
                    new ReferenceMarket(SEED, (slot, ranks) -> manipulatedRanks.add(ranks), null),
                    ManipulationScenario.R8_MANIPULATOR, Set.of(AGENT), () -> new R8ManipulatorStrategy(always));
            check(truthfulRanks.size() == SimulationConfig.SLOTS_PER_WEEK
                            && manipulatedRanks.size() == SimulationConfig.SLOTS_PER_WEEK,
                    "The market must report the tie ranks once per slot.");
            int agentSlots = 0;
            int deviatingBids = 0;
            for (int slot = 0; slot < SimulationConfig.SLOTS_PER_WEEK; slot++) {
                Map<String, Long> t = truthfulRanks.get(slot);
                Map<String, Long> m = manipulatedRanks.get(slot);
                check(t.equals(m), "Paired runs must use the same lot ranks in slot " + slot + " (" + season + ").");
                for (Map.Entry<String, Long> e : t.entrySet()) {
                    check(e.getValue() == RandomDraws.bits(SEED, RandomDraws.Purpose.TIE, season, slot,
                                    NUMBERS.get(e.getKey())),
                            "Lot rank of " + e.getKey() + " in slot " + slot + " must follow the pure derivation.");
                }
                if (t.containsKey(AGENT)) agentSlots++;
                var tBid = truthful.intervals().get(slot).bids().stream().filter(b -> b.participantId().equals(AGENT)).findFirst();
                var mBid = manipulated.intervals().get(slot).bids().stream().filter(b -> b.participantId().equals(AGENT)).findFirst();
                if (tBid.isPresent() && mBid.isPresent() && tBid.get().active()
                        && tBid.get().reportedPriceEURPerKWh() != mBid.get().reportedPriceEURPerKWh()) deviatingBids++;
            }
            check(agentSlots > 0 && deviatingBids > 0, "The pair test must contain active, deviating bids of P11.");
        }
    }

    private static DailyResult ma(DailySimulation simulation, Season season, ReferenceMarket market) {
        return simulation.runWithStrategy(season, market, ManipulationScenario.MA_REFERENCE, Set.of(),
                MaBackgroundStrategy::new);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
