package lem.model;

public record Bid(
        String participantId,
        Role role,
        int slot,
        double trueQuantityKWh,
        double reportedQuantityKWh,
        double truePriceEURPerKWh,
        double reportedPriceEURPerKWh,
        boolean strategicPriceDeviation,
        boolean capacityWithholding) {
    public boolean active() {
        return role != Role.INACTIVE && reportedQuantityKWh > 1.0e-6;
    }
}
