package lem.model;

public record ParticipantSettlement(
        String participantId,
        Role role,
        double matchedBuyKWh,
        double matchedSellKWh,
        double paymentEUR,
        double penaltyEUR,
        double penaltyRebateEUR,
        double trueContributionEUR,
        double utilityEUR,
        double shortfallKWh,
        double unusedKWh,
        double gridBalancingEUR) {

    /**
     * Without quantity differences (no forecast errors): shortfall, unused energy and grid balancing are zero.
     */
    public ParticipantSettlement(String participantId, Role role, double matchedBuyKWh, double matchedSellKWh,
            double paymentEUR, double penaltyEUR, double penaltyRebateEUR, double trueContributionEUR,
            double utilityEUR) {
        this(participantId, role, matchedBuyKWh, matchedSellKWh, paymentEUR, penaltyEUR, penaltyRebateEUR,
                trueContributionEUR, utilityEUR, 0.0, 0.0, 0.0);
    }
}
