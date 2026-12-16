package lem.market;

import lem.config.SimulationConfig;
import lem.model.Allocation;
import lem.model.Bid;
import lem.model.ParticipantSettlement;
import lem.model.Role;
import lem.model.TrueType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class SettlementFactory {
    private SettlementFactory() { }

    static List<ParticipantSettlement> create(List<TrueType> types, List<Bid> bids, Allocation allocation,
            Map<String, Double> payments, Map<String, Double> penalties, Map<String, Double> rebates) {
        return create(types, bids, allocation, payments, penalties, rebates, null);
    }

    /**
     * @param types      actual types (physics); in forecast mode the bids come from the forecast types
     * @param settlement null = no correction (default, golden master); GRID = quantity differences via the grid:
     *                   seller U = (p - c) q - (w - c) * shortfall, buyer U = (v - p) q - (w - c) * unused, with the
     *                   own tariff w and own feed-in remuneration c of the household (TrueType)
     */
    static List<ParticipantSettlement> create(List<TrueType> types, List<Bid> bids, Allocation allocation,
            Map<String, Double> payments, Map<String, Double> penalties, Map<String, Double> rebates,
            QuantitySettlement settlement) {
        Map<String, Bid> bidById = new HashMap<>();
        for (Bid bid : bids) bidById.put(bid.participantId(), bid);
        Map<String, Double> bought = allocation.boughtByAgent();
        Map<String, Double> sold = allocation.soldByAgent();
        List<ParticipantSettlement> result = new ArrayList<>();
        for (TrueType type : types) {
            String id = type.participant().id();
            double boughtKWh = bought.getOrDefault(id, 0.0);
            double soldKWh = sold.getOrDefault(id, 0.0);
            double payment = payments.getOrDefault(id, 0.0);
            double penalty = penalties.getOrDefault(id, 0.0);
            double rebate = rebates.getOrDefault(id, 0.0);
            double contribution = allocation.trueContribution(id);
            Role role = bidById.containsKey(id) ? bidById.get(id).role() : Role.INACTIVE;
            double utility = contribution - payment - penalty + rebate;
            double shortfall = 0.0;
            double unused = 0.0;
            double gridBalancing = 0.0;
            if (settlement == QuantitySettlement.GRID) {
                double actualSell = type.role() == Role.SELL ? type.quantityKWh() : 0.0;
                double actualBuy = type.role() == Role.BUY ? type.quantityKWh() : 0.0;
                if (role == Role.SELL && soldKWh - actualSell > SimulationConfig.MIN_ENERGY_KWH) {
                    shortfall = soldKWh - actualSell;
                    gridBalancing = shortfall * type.buyerWillingnessToPay();
                    // Correction only when non-zero: keeps U_i bit-identical without differences (golden master).
                    utility -= (type.buyerWillingnessToPay() - type.sellerOpportunityCost()) * shortfall;
                } else if (role == Role.BUY && boughtKWh - actualBuy > SimulationConfig.MIN_ENERGY_KWH) {
                    unused = boughtKWh - actualBuy;
                    gridBalancing = -unused * type.sellerOpportunityCost();
                    utility -= (type.buyerWillingnessToPay() - type.sellerOpportunityCost()) * unused;
                }
            }
            result.add(new ParticipantSettlement(id, role, boughtKWh, soldKWh,
                    payment, penalty, rebate, contribution, utility, shortfall, unused, gridBalancing));
        }
        return result;
    }
}
