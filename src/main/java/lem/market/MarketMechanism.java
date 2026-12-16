package lem.market;

import lem.model.Bid;
import lem.model.IntervalResult;
import lem.model.ManipulationScenario;
import lem.model.MarketType;
import lem.model.Season;
import lem.model.TrueType;

import java.util.List;

public interface MarketMechanism {
    MarketType type();
    IntervalResult clearInterval(Season season, ManipulationScenario scenario, int slot, List<TrueType> types, List<Bid> bids);
}
