package antebellum.intel.saw;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * One-time Second AI War devastation. Amounts stay below one post-Hanan monthly tick
 * for a single raid or merchant loss, and a tactical bombardment is larger than one
 * pre-Hanan monthly tick.
 */
public class SAWDevastationScore {

	public static final int MONTHLY_BEFORE_HANAN = 14;
	public static final int MONTHLY_AFTER_HANAN = 6;
	/** Small. A single raid stays below one monthly tick, including after Hanan Pacha. */
	public static final int RAID_POINTS = 2;
	/** Medium. A single ordinary merchant loss stays below one monthly tick. */
	public static final int MERCHANT_POINTS = 4;
	/** Large. One tactical bombardment is larger than one monthly tick before Hanan Pacha. */
	public static final int TACTICAL_POINTS = 16;

	private SAWDevastationScore() {
	}

	public static int monthlyPoints() {
		if (SAWCeasefire.isActive()) return 0;
		if (hananDestroyed()) return MONTHLY_AFTER_HANAN;
		return MONTHLY_BEFORE_HANAN;
	}

	/**
	 * Hanan Pacha counts as destroyed once the planet has switched to the ruined state.
	 * Devastation 200 only starts that sequence.
	 */
	public static boolean hananDestroyed() {
		if (Global.getSector() == null) return false;
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(SAWYmaWarEffects.MEM_HANAN_PK_DONE)) {
			return true;
		}
		SectorEntityToken token = Global.getSector().getEntityById(SAWYmaWarEffects.ENTITY_HANAN);
		if (!(token instanceof PlanetAPI)) return false;
		return SAWYmaWarEffects.alreadyRuined((PlanetAPI) token);
	}

	public static void addRaid(MarketAPI market) {
		if (market == null) return;
		String place = market.getName() != null ? market.getName() : market.getId();
		add(RAID_POINTS, "Raid at " + place, "A raid at " + place + " added devastation.");
	}

	public static void addTacticalBombardment(MarketAPI market) {
		if (market == null) return;
		String place = market.getName() != null ? market.getName() : market.getId();
		add(TACTICAL_POINTS, "Tactical bombardment of " + place,
				"A tactical bombardment of " + place + " added devastation.");
	}

	/**
	 * Ordinary Hegemony or Tri-Tachyon merchant fleets only. War supply fleets are flagged
	 * as trade fleets for victory points, and they add no devastation.
	 */
	public static void addMerchantLoss(CampaignFleetAPI fleet, String factionId, String fleetName, String state) {
		if (!isBelligerent(factionId)) return;
		if (isWarSupplyFleet(fleet)) return;
		if (!isOrdinaryMerchant(fleet)) return;
		String name = fleetName != null && fleetName.length() > 0 ? fleetName : "merchant fleet";
		String lost = state != null ? state : "destroyed";
		add(MERCHANT_POINTS, "Merchant fleet " + name + " " + lost,
				"A merchant fleet was " + lost + ".");
	}

	public static boolean isWarSupplyFleet(CampaignFleetAPI fleet) {
		if (fleet == null) return false;
		if (fleet.getMemoryWithoutUpdate().getBoolean(SAWSupplyFleetMission.MEM_FLEET)) return true;
		CampaignFleetAPI live = findFleetById(fleet.getId());
		return live != null && live != fleet
				&& live.getMemoryWithoutUpdate().getBoolean(SAWSupplyFleetMission.MEM_FLEET);
	}

	public static boolean isOrdinaryMerchant(CampaignFleetAPI fleet) {
		if (fleet == null || isWarSupplyFleet(fleet)) return false;
		if (Misc.isTrader(fleet)) return true;
		CampaignFleetAPI live = findFleetById(fleet.getId());
		return live != null && live != fleet && Misc.isTrader(live);
	}

	protected static void add(int points, String desc, String tooltip) {
		if (!SecondAIWar.isActive() || points == 0) return;
		SAWDevastationIntel devastation = SAWDevastationIntel.get();
		if (devastation == null) return;
		devastation.addFactor(new SAWMissionFactor(points, desc, tooltip), null);
		AntebellumModPlugin.log.info("Antebellum: devastation +" + points + ", " + desc + ".");
	}

	protected static boolean isBelligerent(String factionId) {
		return Factions.HEGEMONY.equals(factionId) || Factions.TRITACHYON.equals(factionId);
	}

	protected static CampaignFleetAPI findFleetById(String id) {
		if (id == null || Global.getSector() == null) return null;
		CampaignFleetAPI found = findFleetIn(Global.getSector().getHyperspace(), id);
		if (found != null) return found;
		java.util.List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		if (systems == null) return null;
		for (int i = 0; i < systems.size(); i++) {
			found = findFleetIn(systems.get(i), id);
			if (found != null) return found;
		}
		return null;
	}

	protected static CampaignFleetAPI findFleetIn(LocationAPI location, String id) {
		if (location == null || id == null) return null;
		java.util.List<CampaignFleetAPI> fleets = location.getFleets();
		if (fleets == null) return null;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (fleet != null && id.equals(fleet.getId())) return fleet;
		}
		return null;
	}
}
