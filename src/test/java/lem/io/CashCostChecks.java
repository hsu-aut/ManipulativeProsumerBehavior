package lem.io;

import lem.data.CommunityFactory;
import lem.data.Composition;
import lem.model.Participant;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.TrueType;

/**
 * {@code CsvOutputs.cashCost} with fixed values, hand-computed (w 0.345, c 0.0794, payment 0.10, no
 * penalty). The grid balancing amounts are those {@code SettlementFactory} produces in the four cases.
 */
public final class CashCostChecks {
    private static final double W = 0.345;
    private static final double C = 0.0794;
    private static final double PAYMENT = 0.10;
    private static final double EPS = 1e-9;

    private CashCostChecks() { }

    public static void run() {
        Participant household = CommunityFactory.community(Composition.Z0).get(10);
        // (a) seller sells 1.0, actual 0.4: shortfall 0.6 * 0.345 = 0.207.
        checkClose(0.307, CsvOutputs.cashCost(type(household, Role.SELL, 0.4), settlement(household, Role.SELL, 0.0, 1.0, 0.207)),
                "(a) seller short");
        // (b) buyer buys 1.0, actual 0.3: unused 0.7 * 0.0794 = 0.05558 fed in.
        checkClose(0.04442, CsvOutputs.cashCost(type(household, Role.BUY, 0.3), settlement(household, Role.BUY, 1.0, 0.0, -0.05558)),
                "(b) buyer unused");
        // (c) forecast sell 0.5, actual buy 0.2: import 0.2 * 0.345 + shortfall 0.5 * 0.345.
        checkClose(0.3415, CsvOutputs.cashCost(type(household, Role.BUY, 0.2), settlement(household, Role.SELL, 0.0, 0.5, 0.1725)),
                "(c) forecast sell, actual buy");
        // (d) forecast buy 0.5, actual sell 0.3: export 0.3 * 0.0794, unused 0.5 * 0.0794 fed in.
        checkClose(0.03648, CsvOutputs.cashCost(type(household, Role.SELL, 0.3), settlement(household, Role.BUY, 0.5, 0.0, -0.0397)),
                "(d) forecast buy, actual sell");
        // (e) buyer buys 0.3, actual need 1.0: import 0.7 * 0.345, no balancing.
        checkClose(0.3415, CsvOutputs.cashCost(type(household, Role.BUY, 1.0), settlement(household, Role.BUY, 0.3, 0.0, 0.0)),
                "(e) buyer needs more");
    }

    private static TrueType type(Participant participant, Role role, double quantity) {
        double net = role == Role.SELL ? quantity : -quantity;
        return new TrueType(participant, 0, 0, 0, 0, 0, net, 0, 0, 0, 0, 0, 0, net, role, quantity, C, W);
    }

    private static ParticipantSettlement settlement(Participant participant, Role role, double matchedBuy,
            double matchedSell, double gridBalancing) {
        return new ParticipantSettlement(participant.id(), role, matchedBuy, matchedSell, PAYMENT, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, gridBalancing);
    }

    private static void checkClose(double expected, double actual, String message) {
        if (Math.abs(expected - actual) > EPS) {
            throw new AssertionError(message + ": expected " + expected + ", found " + actual);
        }
    }
}
