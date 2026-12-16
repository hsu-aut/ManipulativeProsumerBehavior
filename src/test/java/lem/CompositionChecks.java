package lem;

import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.forecast.ForecastErrorParams;
import lem.forecast.ForecastErrors;
import lem.market.AllocationSolver;
import lem.model.Bid;
import lem.model.Participant;
import lem.model.Role;
import lem.model.Season;
import lem.model.TruePriceModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** -c: household compositions Z0-Z4, community numbers and the portfolio check. */
public final class CompositionChecks {
    private static final List<String> CLASSES = List.of("PVHPB", "PVHP", "PVonly", "ConsHP", "ConsOnly");
    /** Values from before the compositions per participant in list order P01-P22, C01-C11: EEG group, number mod 6. */
    private static final int[] EEG_GROUPS = {0, 1, 2, 3, 4, 5, 6, 0, 1, 2, 3, 4, 5, 6, 0, 1, 2, 3, 4, 5, 6, 0, 1, 2, 3, 4, 5,
            6, 0, 1, 2, 3, 4};
    private static final int[] DISCOUNT_STEPS = {1, 2, 3, 4, 5, 0, 1, 2, 3, 4, 5, 0, 1, 2, 3, 4, 5, 0, 1, 2, 3, 4, 5, 0, 1, 2,
            3, 4, 5, 0, 1, 2, 3};

    private CompositionChecks() { }

    public static void run() {
        checkCompositions();
        checkZ3DistinctSeries();
        checkZ4Numbers();
        checkZ0Unchanged();
        checkCounterExamples();
        checkArgumentErrors();
        System.out.println("compositions Z0-Z4 checked, Z0 values unchanged for 33 participants, "
                + "Z4 numbers checked, 3 counter-examples rejected; 5 argument error paths of --composition rejected with message.");
    }

    private static final String[] BASE = {"--seeds", "1", "--behavior", "always"};

    /** part 2: error paths of --composition in Main.parseArgs (message text checked). */
    private static void checkArgumentErrors() {
        // positive control: z2 with P11 is accepted (the rejections below are not caused by the base arguments)
        Main.RuntimeConfig ok = Main.parseArgs(args("--composition", "z2", "--manipulator", "P11"));
        check(ok.composition() == Composition.Z2, "z2 with P11 must be accepted as Z2.");
        // z2 with P12 (Z2 has only 11 prosumers)
        rejectsArgs(args("--composition", "z2", "--manipulator", "P12"),
                "Unknown household for --manipulator: P12 (not in the community z2)");
        // invalid value
        rejectsArgs(args("--composition", "z9"), "--composition must be z0, z1, z2, z3 or z4; found z9");
        // z4 with P06 (Z4 has only 5 prosumers); z4 with P05 is accepted
        check(Main.parseArgs(args("--composition", "z4", "--manipulator", "P05")).composition() == Composition.Z4,
                "z4 with P05 must be accepted as Z4.");
        rejectsArgs(args("--composition", "z4", "--manipulator", "P06"),
                "Unknown household for --manipulator: P06 (not in the community z4)");
        // given twice (Main rejects this already)
        rejectsArgs(args("--composition", "z1", "--composition", "z2"), "Give --composition only once.");
    }

    private static String[] args(String... extra) {
        List<String> all = new ArrayList<>(List.of(BASE));
        all.addAll(List.of(extra));
        if (!all.contains("--manipulator")) {
            all.remove("--behavior");
            all.remove("always");
        }
        return all.toArray(new String[0]);
    }

    private static void rejectsArgs(String[] args, String messagePart) {
        try {
            Main.parseArgs(args);
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains(messagePart), "Rejected for the wrong reason: " + expected.getMessage()
                    + " (expected part: " + messagePart + ")");
            return;
        }
        throw new AssertionError("parseArgs must reject: " + messagePart);
    }

    /** TC2: counts per class, equipment per class, numbers 1...33 unique. */
    private static void checkCompositions() {
        int[][] expected = {{10, 6, 6, 8, 3}, {7, 5, 4, 12, 5}, {5, 3, 3, 16, 6}, {13, 8, 7, 4, 1},
                {2, 2, 1, 20, 8}};
        for (Composition z : Composition.values()) {
            List<Participant> community = CommunityFactory.community(z);
            check(community.size() == 33, z + ": 33 participants, found " + community.size());
            for (int c = 0; c < CLASSES.size(); c++) {
                String cls = CLASSES.get(c);
                long found = community.stream().filter(p -> p.resourceClass().equals(cls)).count();
                check(found == expected[z.ordinal()][c], z + " " + cls + ": expected " + expected[z.ordinal()][c]
                        + ", found " + found);
            }
            check(community.stream().filter(Participant::hasHeatPump).count() == (z == Composition.Z3 ? 25 : 24),
                    z + ": heat pumps");
            for (Participant p : community) {
                boolean pv = p.pvNominalPowerKW() > 0.0;
                switch (p.resourceClass()) {
                    case "PVHPB" -> check(pv && p.hasHeatPump() && p.hasBattery(), p.id() + " PVHPB equipment");
                    case "PVHP" -> check(pv && p.hasHeatPump() && !p.hasBattery(), p.id() + " PVHP equipment");
                    case "PVonly" -> check(pv && !p.hasHeatPump() && !p.hasBattery(), p.id() + " PVonly equipment");
                    case "ConsHP" -> check(!pv && p.hasHeatPump() && !p.hasBattery(), p.id() + " ConsHP equipment");
                    case "ConsOnly" -> check(!pv && !p.hasHeatPump() && !p.hasBattery(), p.id() + " ConsOnly equipment");
                    default -> throw new AssertionError("Unknown class " + p.resourceClass());
                }
            }
            java.util.Set<Integer> numbers = new java.util.TreeSet<>();
            for (Participant p : community) numbers.add(p.number());
            check(numbers.size() == 33 && numbers.iterator().next() == 1 && numbers.stream().max(Integer::compare).get() == 33,
                    z + ": numbers must be 1...33 and unique");
            Main.validatePortfolio(community, z); // must not throw
        }
    }

    /** TC2b: in Z3 P23 and C01 differ in load error and in lot rank (they had the same number before the change). */
    private static void checkZ3DistinctSeries() {
        List<Participant> z3 = CommunityFactory.community(Composition.Z3);
        Participant p23 = byId(z3, "P23");
        Participant c01 = byId(z3, "C01");
        check(p23.number() == 23 && c01.number() == 29, "Z3: P23 has number 23, C01 has 28 prosumers + 1 = 29; found "
                + p23.number() + " and " + c01.number());
        ForecastErrors errors = new ForecastErrors(7L, new ForecastErrorParams(0.1, 0.1, 0.1, 0.8, 0.8), Season.SUMMER, z3);
        check(errors.loadError(p23.number(), 10) != errors.loadError(c01.number(), 10),
                "Z3: load errors of P23 and C01 must differ.");
        AllocationSolver solver = new AllocationSolver(7L);
        Map<String, Integer> numbers = Map.of("P23", p23.number(), "C01", c01.number());
        Map<String, Long> ranks = solver.tieRanks(Season.SUMMER, List.of(
                new Bid("P23", Role.SELL, 10, 1.0, 1.0, 0.1, 0.1, false, false),
                new Bid("C01", Role.BUY, 10, 1.0, 1.0, 0.2, 0.2, false, false)), numbers);
        check(!ranks.get("P23").equals(ranks.get("C01")), "Z3: tie ranks of P23 and C01 must differ.");
    }

    /** TC2 for Z4: C01 has number 5 + 1 = 6, P05 has number 5. */
    private static void checkZ4Numbers() {
        List<Participant> z4 = CommunityFactory.community(Composition.Z4);
        check(byId(z4, "C01").number() == 6, "Z4: C01 has number 6; found " + byId(z4, "C01").number());
        check(byId(z4, "P05").number() == 5, "Z4: P05 has number 5; found " + byId(z4, "P05").number());
    }

    /** TC3: Z0 number, EEG group, buyerDiscount equal the values from before the change. */
    private static void checkZ0Unchanged() {
        List<Participant> z0 = CommunityFactory.community(Composition.Z0);
        check(z0.size() == DISCOUNT_STEPS.length, "Z0 list size");
        for (int i = 0; i < z0.size(); i++) {
            Participant p = z0.get(i);
            String where = p.id() + " (index " + i + ")";
            check(p.number() == i + 1, where + ": number " + p.number());
            check(TruePriceModel.eegGroup(p) == EEG_GROUPS[i], where + ": EEG group " + TruePriceModel.eegGroup(p));
            check(p.buyerValueDiscount() == DISCOUNT_STEPS[i] * 0.003, where + ": buyerDiscount " + p.buyerValueDiscount());
        }
        check(z0.get(0).id().equals("P01") && z0.get(21).id().equals("P22") && z0.get(22).id().equals("C01")
                && z0.get(32).id().equals("C11"), "Z0 order P01...P22, C01...C11");
    }

    /** TC4: the portfolio check must reject (a) duplicate number, (b) wrong composition, (c) PVHP without heat pump. */
    private static void checkCounterExamples() {
        // (a) consumer numbers in Z3 with the old offset 22: C01 = 23 = P23
        List<Participant> z3 = CommunityFactory.community(Composition.Z3);
        List<Participant> shifted = new ArrayList<>();
        for (Participant p : z3) shifted.add(p.isProsumer() ? p : withNumber(p, 22 + Integer.parseInt(p.id().substring(1))));
        rejects(() -> Main.validatePortfolio(shifted, Composition.Z3), "Duplicate community number");
        // (b) list of Z1 against Z0
        List<Participant> z1 = CommunityFactory.community(Composition.Z1);
        rejects(() -> Main.validatePortfolio(z1, Composition.Z0), "households of class");
        // (c) a PVHP household without heat pump
        List<Participant> noPump = new ArrayList<>(CommunityFactory.community(Composition.Z0));
        int index = 10; // P11 is PVHP in Z0
        check(noPump.get(index).resourceClass().equals("PVHP"), "P11 is PVHP in Z0");
        noPump.set(index, withoutHeatPump(noPump.get(index)));
        rejects(() -> Main.validatePortfolio(noPump, Composition.Z0), "does not match class PVHP");
    }

    private static void rejects(Runnable action, String messagePart) {
        try {
            action.run();
        } catch (IllegalStateException expected) {
            check(expected.getMessage().contains(messagePart), "Rejected for the wrong reason: " + expected.getMessage());
            return;
        }
        throw new AssertionError("validatePortfolio must reject: " + messagePart);
    }

    private static Participant byId(List<Participant> list, String id) {
        return list.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private static Participant withNumber(Participant p, int number) {
        return new Participant(p.id(), number, p.kind(), p.resourceClass(), p.annualBaseConsumptionKWh(),
                p.pvNominalPowerKW(), p.hasHeatPump(), p.heatPumpAnnualConsumptionKWh(), p.hasBattery(),
                p.batteryCapacityKWh(), p.buyerValueDiscount());
    }

    private static Participant withoutHeatPump(Participant p) {
        return new Participant(p.id(), p.number(), p.kind(), p.resourceClass(), p.annualBaseConsumptionKWh(),
                p.pvNominalPowerKW(), false, 0.0, p.hasBattery(), p.batteryCapacityKWh(), p.buyerValueDiscount());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
