package lem.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Allocation {
    private final List<Trade> trades;
    public Allocation(List<Trade> trades) { this.trades = List.copyOf(trades); }
    public List<Trade> trades() { return Collections.unmodifiableList(trades); }
    public double totalVolumeKWh() { return trades.stream().mapToDouble(Trade::quantityKWh).sum(); }
    public double reportedWelfare() { return trades.stream().mapToDouble(Trade::reportedSurplus).sum(); }
    public double trueWelfare() { return trades.stream().mapToDouble(Trade::trueSurplus).sum(); }
    public double reportedContribution(String id) {
        double value = 0.0;
        for (Trade trade : trades) {
            if (id.equals(trade.buyerId())) value += trade.buyerReportedValue() * trade.quantityKWh();
            if (id.equals(trade.sellerId())) value -= trade.sellerReportedCost() * trade.quantityKWh();
        }
        return value;
    }
    public double trueContribution(String id) {
        double value = 0.0;
        for (Trade trade : trades) {
            if (id.equals(trade.buyerId())) value += trade.buyerTrueValue() * trade.quantityKWh();
            if (id.equals(trade.sellerId())) value -= trade.sellerTrueCost() * trade.quantityKWh();
        }
        return value;
    }
    public Map<String, Double> boughtByAgent() { return quantities(true); }
    public Map<String, Double> soldByAgent() { return quantities(false); }
    private Map<String, Double> quantities(boolean buyer) {
        Map<String, Double> result = new HashMap<>();
        for (Trade trade : trades) result.merge(buyer ? trade.buyerId() : trade.sellerId(), trade.quantityKWh(), Double::sum);
        return result;
    }
    public Allocation withUniformPrice(double price) {
        List<Trade> repriced = new ArrayList<>();
        for (Trade t : trades) repriced.add(new Trade(t.sellerId(), t.buyerId(), t.quantityKWh(), price,
                t.sellerReportedCost(), t.buyerReportedValue(), t.sellerTrueCost(), t.buyerTrueValue()));
        return new Allocation(repriced);
    }
}
