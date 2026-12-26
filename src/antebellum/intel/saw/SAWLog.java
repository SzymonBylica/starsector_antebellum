package antebellum.intel.saw;

import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;

/**
 * Short location and running-total clauses for Antebellum war logs.
 * Keeps existing log prefixes and adds one place name when a line omitted it.
 */
public class SAWLog {

	private SAWLog() {
	}

	public static String place(LocationAPI location) {
		if (location == null) return null;
		if (location.isHyperspace()) return "hyperspace";
		if (location.getName() != null && location.getName().length() > 0) return location.getName();
		return location.getId();
	}

	public static String fleetPlace(CampaignFleetAPI fleet) {
		if (fleet == null) return null;
		String place = place(fleet.getContainingLocation());
		if (place != null) return place;
		CampaignFleetAPI live = findFleetById(fleet.getId());
		if (live != null && live != fleet) return place(live.getContainingLocation());
		return null;
	}

	public static String in(String place) {
		if (place == null || place.length() == 0) return "";
		return " in " + place;
	}

	public static String marketName(String marketId) {
		if (marketId == null || Global.getSector() == null || Global.getSector().getEconomy() == null) {
			return marketId;
		}
		MarketAPI market = Global.getSector().getEconomy().getMarket(marketId);
		if (market != null && market.getName() != null && market.getName().length() > 0) {
			return market.getName();
		}
		return marketId;
	}

	public static String balanceTotal() {
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null) return "";
		return ", total " + balance.getProgress() + "/" + balance.getMaxProgress();
	}

	public static String devastationTotal() {
		SAWDevastationIntel devastation = SAWDevastationIntel.get();
		if (devastation == null) return "";
		return ", total " + devastation.getProgress() + "/" + devastation.getMaxProgress();
	}

	protected static CampaignFleetAPI findFleetById(String id) {
		if (id == null || Global.getSector() == null) return null;
		CampaignFleetAPI found = findFleetIn(Global.getSector().getHyperspace(), id);
		if (found != null) return found;
		List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		if (systems == null) return null;
		for (int i = 0; i < systems.size(); i++) {
			found = findFleetIn(systems.get(i), id);
			if (found != null) return found;
		}
		return null;
	}

	protected static CampaignFleetAPI findFleetIn(LocationAPI location, String id) {
		if (location == null || id == null) return null;
		List<CampaignFleetAPI> fleets = location.getFleets();
		if (fleets == null) return null;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (fleet != null && id.equals(fleet.getId())) return fleet;
		}
		return null;
	}
}
