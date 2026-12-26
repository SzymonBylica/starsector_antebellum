package antebellum.econ;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MutableCommodityQuantity;
import com.fs.starfarer.api.impl.campaign.econ.BaseMarketConditionPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

/**
 * Visible Raesvelg hydroponics mark for the February 188 start.
 * Supplies a modest 2 food. Raesvelg is size 5 and demands 5 food, so the colony
 * still depends on imported food. Vanilla Farming and farmland are not used.
 */
public class AnteRaesvelgHydroponics extends BaseMarketConditionPlugin {

	public static final String ID = "ante_raesvelg_hydroponics";
	/** Modest local food. Size 5 demands 5 food; this covers 2 of that demand. */
	public static final int FOOD_SUPPLY = 2;

	@Override
	public void apply(String id) {
		super.apply(id);
		Industry population = market.getIndustry(Industries.POPULATION);
		if (population == null) return;
		population.supply(id, Commodities.FOOD, FOOD_SUPPLY, getName());
	}

	@Override
	public void unapply(String id) {
		super.unapply(id);
		Industry population = market.getIndustry(Industries.POPULATION);
		if (population == null) return;
		MutableCommodityQuantity supply = population.getSupply(Commodities.FOOD);
		if (supply != null) supply.getQuantity().unmodifyFlat(id);
	}

	@Override
	public List<String> getRelatedCommodities() {
		List<String> commodities = new ArrayList<String>();
		commodities.add(Commodities.FOOD);
		return commodities;
	}

	@Override
	protected void createTooltipAfterDescription(TooltipMakerAPI tooltip, boolean expanded) {
		tooltip.addPara("These farms supply %s food.", 10f, Misc.getHighlightColor(),
				String.valueOf(FOOD_SUPPLY));
	}
}
