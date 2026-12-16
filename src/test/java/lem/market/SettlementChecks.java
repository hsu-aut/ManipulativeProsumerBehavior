package lem.market;

import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.model.Allocation;
import lem.model.Bid;
import lem.model.Participant;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.Trade;
import lem.model.TrueType;

import java.util.List;
import java.util.Map;

/** Z4: settlement of quantity differences via the grid (hand-computed examples). */
public final class SettlementChecks {
    private static final double C = 0.082;   // seller cost
    private static final double V = 0.351;   // buyer value
    private static final double P = 0.2165;  // uniform price
    // own prices per household (TrueType): c = feed-in remuneration, w = electricity tariff
    private static final double SELLER_C = 0.077;
    private static final double SELLER_W = 0.345;
    private static final double BUYER_C = 0.082;
    private static final double BUYER_W = 0.36;
    private static final double EPS = 1e-12;

    private SettlementChecks() { }

    public static void run() {
        List<Participant> community = CommunityFactory.community(Composition.Z0);
        Participant seller = community.get(10); // P11
        Participant buyer = community.get(22);  // C01

        // Seller delivers only 1.5 of 2.0 allocated: shortfall 0.5 bought at the grid price.
        ParticipantSettlement[] s = settle(seller, buyer, 2.0, Role.SELL, 1.5, Role.BUY, 2.0, QuantitySettlement.GRID);
        // Hand-computed: 0.269 - (0.345 - 0.077) * 0.5 = 0.135; net amount 0.5 * 0.345 = 0.1725.
        checkClose(0.135, s[0].utilityEUR(), "Seller shortfall utility.");
        checkClose(0.5, s[0].shortfallKWh(), "Seller shortfall.");
        checkClose(0.1725, s[0].gridBalancingEUR(), "Seller grid balancing cost.");
        checkClose(0.269, s[1].utilityEUR(), "A buyer who consumes the allocation has no correction.");
        check(s[1].unusedKWh() == 0.0 && s[1].gridBalancingEUR() == 0.0, "No difference, no balancing.");

        // Buyer consumes only 1.2 of 2.0 bought: unused 0.8 fed in at the feed-in tariff.
        s = settle(seller, buyer, 2.0, Role.SELL, 2.0, Role.BUY, 1.2, QuantitySettlement.GRID);
        // Hand-computed: 0.269 - (0.36 - 0.082) * 0.8 = 0.0466; net amount -0.8 * 0.082 = -0.0656.
        checkClose(0.0466, s[1].utilityEUR(), "Buyer unused utility.");
        checkClose(0.8, s[1].unusedKWh(), "Buyer unused energy.");
        checkClose(-0.0656, s[1].gridBalancingEUR(), "Buyer grid balancing revenue.");

        // Role flip: forecast seller is actually a buyer -> the whole allocation is a shortfall.
        s = settle(seller, buyer, 1.0, Role.BUY, 0.3, Role.BUY, 1.0, QuantitySettlement.GRID);
        // Hand-computed: 0.1345 - (0.345 - 0.077) * 1.0 = -0.1335.
        checkClose(-0.1335, s[0].utilityEUR(), "Role flip seller.");
        checkClose(1.0, s[0].shortfallKWh(), "Role flip seller shortfall.");
        checkClose(0.345, s[0].gridBalancingEUR(), "Role flip seller grid balancing cost (1.0 * 0.345).");

        // Seller with the other prices (c 0.082, w 0.36), shortfall 0.5: 0.269 - (0.36 - 0.082) * 0.5 = 0.13; net 0.18.
        s = settle(seller, buyer, 2.0, Role.SELL, 1.5, Role.BUY, 2.0, QuantitySettlement.GRID, 0.082, 0.36, 0.077, 0.345);
        checkClose(0.13, s[0].utilityEUR(), "Seller shortfall utility with w 0.36.");
        checkClose(0.18, s[0].gridBalancingEUR(), "Seller grid balancing cost with w 0.36 (0.5 * 0.36).");

        // Buyer with c 0.077, w 0.345, unused 0.8: 0.269 - (0.345 - 0.077) * 0.8 = 0.0546; net -0.8 * 0.077 = -0.0616.
        s = settle(seller, buyer, 2.0, Role.SELL, 2.0, Role.BUY, 1.2, QuantitySettlement.GRID, 0.082, 0.36, 0.077, 0.345);
        checkClose(0.0546, s[1].utilityEUR(), "Buyer unused utility with c 0.077.");
        checkClose(-0.0616, s[1].gridBalancingEUR(), "Buyer grid balancing revenue with c 0.077.");

        // More than allocated (seller surplus, buyer extra need): outside option, no correction.
        s = settle(seller, buyer, 1.0, Role.SELL, 1.7, Role.BUY, 1.4, QuantitySettlement.GRID);
        checkClose((P - C) * 1.0, s[0].utilityEUR(), "Seller surplus beyond the allocation is not part of U_i.");
        checkClose((V - P) * 1.0, s[1].utilityEUR(), "Buyer extra need beyond the allocation is not part of U_i.");

        // Without settlement (default) or with differences below MIN_ENERGY: bit-identical to today.
        ParticipantSettlement[] none = settle(seller, buyer, 2.0, Role.SELL, 1.5, Role.BUY, 1.2, null);
        ParticipantSettlement[] tiny = settle(seller, buyer, 2.0, Role.SELL, 2.0 - 1e-8, Role.BUY, 2.0 - 1e-8,
                QuantitySettlement.GRID);
        ParticipantSettlement[] exact = settle(seller, buyer, 2.0, Role.SELL, 2.0, Role.BUY, 2.0, null);
        check(none[0].utilityEUR() == exact[0].utilityEUR() && none[1].utilityEUR() == exact[1].utilityEUR(),
                "Without a settlement switch there is no correction.");
        check(Double.compare(tiny[0].utilityEUR(), exact[0].utilityEUR()) == 0
                        && Double.compare(tiny[1].utilityEUR(), exact[1].utilityEUR()) == 0,
                "Differences below MIN_ENERGY must leave U_i bit-identical.");
    }

    /** One trade seller -> buyer of quantity q; actual net quantities and roles as given. */
    private static ParticipantSettlement[] settle(Participant seller, Participant buyer, double q, Role sellerActualRole,
            double sellerActual, Role buyerActualRole, double buyerActual, QuantitySettlement settlement) {
        return settle(seller, buyer, q, sellerActualRole, sellerActual, buyerActualRole, buyerActual, settlement,
                SELLER_C, SELLER_W, BUYER_C, BUYER_W);
    }

    /** As above, with the own feed-in remuneration c and electricity tariff w of both households. */
    private static ParticipantSettlement[] settle(Participant seller, Participant buyer, double q, Role sellerActualRole,
            double sellerActual, Role buyerActualRole, double buyerActual, QuantitySettlement settlement,
            double sellerC, double sellerW, double buyerC, double buyerW) {
        List<TrueType> types = List.of(type(seller, sellerActualRole, sellerActual, sellerC, sellerW),
                type(buyer, buyerActualRole, buyerActual, buyerC, buyerW));
        List<Bid> bids = List.of(new Bid(seller.id(), Role.SELL, 0, q, q, C, C, false, false),
                new Bid(buyer.id(), Role.BUY, 0, q, q, V, V, false, false));
        Allocation allocation = new Allocation(List.of(new Trade(seller.id(), buyer.id(), q, P, C, V, C, V)));
        Map<String, Double> payments = Map.of(buyer.id(), q * P, seller.id(), -q * P);
        List<ParticipantSettlement> result = SettlementFactory.create(types, bids, allocation, payments, Map.of(),
                Map.of(), settlement);
        return new ParticipantSettlement[] {result.get(0), result.get(1)};
    }

    private static TrueType type(Participant participant, Role role, double quantity, double c, double w) {
        double net = role == Role.SELL ? quantity : -quantity;
        return new TrueType(participant, 0, 0, 0, 0, 0, net, 0, 0, 0, 0, 0, 0, net, role, quantity, c, w);
    }

    private static void checkClose(double expected, double actual, String message) {
        if (Math.abs(expected - actual) > EPS) throw new AssertionError(message + " Expected " + expected + ", found " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
