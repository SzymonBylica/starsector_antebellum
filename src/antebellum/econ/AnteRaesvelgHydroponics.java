package antebellum.econ;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketImmigrationModifier;
import com.fs.starfarer.api.impl.campaign.econ.impl.BaseIndustry;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.population.PopulationComposition;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.RaidDangerLevel;
import com.fs.starfarer.api.util.Pair;

/**
 * Raesvelg hydroponics for the February 188 start.
 * Produces food equal to colony size, with no farmland modifier.
 * Demands volatiles at colony size minus 1, and heavy machinery at colony size minus 2.
 * On size-5 Raesvelg that is 5 food, 4 volatiles, and 3 heavy machinery.
 * A shortage of either input reduces food. It cannot be built. Vanilla Farming and farmland are not used.
 */
public class AnteRaesvelgHydroponics extends BaseIndustry implements MarketImmigrationModifier {

	public static final String ID = "ante_raesvelg_hydroponics";

	@Override
	public void apply() {
		super.apply(true);

		int size = market.getSize();
		demand(0, Commodities.VOLATILES, size - 1, BASE_VALUE_TEXT);
		demand(1, Commodities.HEAVY_MACHINERY, size - 2, BASE_VALUE_TEXT);
		supply(0, Commodities.FOOD, size, BASE_VALUE_TEXT);

		Pair<String, Integer> deficit = getMaxDeficit(Commodities.VOLATILES, Commodities.HEAVY_MACHINERY);
		// Deficit uses a different supply index than the base food amount. A zero deficit
		// calls supply(..., 0), which unmodifies that index. Heavy Industry does the same.
		applyDeficitToProduction(2, deficit, Commodities.FOOD);

		if (!isFunctional()) {
			supply.clear();
		}
	}

	@Override
	public boolean isAvailableToBuild() {
		return false;
	}

	@Override
	public boolean showWhenUnavailable() {
		return false;
	}

	@Override
	public String getUnavailableReason() {
		return "Cannot be built";
	}

	@Override
	protected boolean canImproveToIncreaseProduction() {
		return true;
	}

	@Override
	public void modifyIncoming(MarketAPI market, PopulationComposition incoming) {
		incoming.add(Factions.LUDDIC_CHURCH, 10f);
	}

	@Override
	public RaidDangerLevel adjustCommodityDangerLevel(String commodityId, RaidDangerLevel level) {
		return level.prev();
	}

	@Override
	public RaidDangerLevel adjustItemDangerLevel(String itemId, String data, RaidDangerLevel level) {
		return level.prev();
	}
}
