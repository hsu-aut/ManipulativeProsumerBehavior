package lem.model;

public record Trade(
        String sellerId,
        String buyerId,
        double quantityKWh,
        double priceEURPerKWh,
        double sellerReportedCost,
        double buyerReportedValue,
        double sellerTrueCost,
        double buyerTrueValue) {
    public double reportedSurplus() { return (buyerReportedValue - sellerReportedCost) * quantityKWh; }
    public double trueSurplus() { return (buyerTrueValue - sellerTrueCost) * quantityKWh; }
}
