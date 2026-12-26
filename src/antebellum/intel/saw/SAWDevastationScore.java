package antebellum.intel.saw;

import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * One-time Second AI War devastation. A single raid stays below one post-Hanan
 * monthly tick, a typical merchant loss is a little above that tick, and a tactical
 * bombardment is larger than one pre-Hanan monthly tick. Merchant losses scale
 * by lost fleet points. A spaceport raid adds 2 more than another raid.
 * Strategic bombing adds 100. Tactical bombardments scale by market size:
 * size 3 stays at 15, and size 8 is 30. Size 5 is 21.
 */
public class SAWDevastationScore {

	public static final int MONTHLY_BEFORE_HANAN = 12;
	public static final int MONTHLY_AFTER_HANAN = 4;
	/** Small. A single raid stays below one monthly tick, including after Hanan Pacha. */
	public static final int RAID_POINTS = 2;
	/** Extra devastation when the raided industry is a spaceport or megaport. */
	public static final int SPACEPORT_RAID_EXTRA = 2;
	/** Strategic, saturation bombardment. */
	public static final int SATURATION_POINTS = 100;
	/** Baseline ordinary merchant loss. A typical destroyed convoy stays at this amount. */
	public static final int MERCHANT_POINTS = 5;
	public static final int MERCHANT_POINTS_SMALL = 4;
	public static final int MERCHANT_POINTS_LARGE = 6;
	/** Lost fleet points for a small ordinary merchant. At or below this awards {@link #MERCHANT_POINTS_SMALL}. */
	public static final float MERCHANT_FP_SMALL = 20f;
	/** Lost fleet points for a typical ordinary merchant. This awards {@link #MERCHANT_POINTS}. */
	public static final float MERCHANT_FP_TYPICAL = 50f;
	/** Lost fleet points for a large ordinary merchant. At or above this awards {@link #MERCHANT_POINTS_LARGE}. */
	public static final float MERCHANT_FP_LARGE = 80f;
	/** Tactical bombardment of a size-5 market. */
	public static final int TACTICAL_POINTS = 21;
	public static final int TACTICAL_POINTS_SMALL = 15;
	public static final int TACTICAL_POINTS_LARGE = 30;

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
		addRaid(market, null);
	}

	public static void addRaid(MarketAPI market, Industry industry) {
		if (market == null) return;
		String place = market.getName() != null ? market.getName() : market.getId();
		int points = RAID_POINTS;
		String desc = "Raid at " + place;
		String tooltip = "A raid at " + place + " added devastation.";
		if (isPort(industry)) {
			points += SPACEPORT_RAID_EXTRA;
			desc = "Spaceport raid at " + place;
			tooltip = "A spaceport raid at " + place + " added devastation.";
		}
		add(points, desc, tooltip);
	}

	public static void addSaturationBombardment(MarketAPI market) {
		if (market == null) return;
		String place = market.getName() != null ? market.getName() : market.getId();
		add(SATURATION_POINTS, "Strategic bombing of " + place,
				"Strategic bombing of " + place + " added devastation.");
	}

	protected static boolean isPort(Industry industry) {
		if (industry == null) return false;
		if (Industries.SPACEPORT.equals(industry.getId()) || Industries.MEGAPORT.equals(industry.getId())) {
			return true;
		}
		return industry.getSpec() != null && industry.getSpec().hasTag(Industries.TAG_SPACEPORT);
	}

	public static void addTacticalBombardment(MarketAPI market) {
		if (market == null) return;
		String place = market.getName() != null ? market.getName() : market.getId();
		int points = tacticalPointsFor(market);
		add(points, "Tactical bombardment of " + place,
				"A tactical bombardment of " + place + " added devastation.");
	}

	/**
	 * Size 3 awards 15 and size 8 awards 30. Sizes in between are interpolated and rounded.
	 * Size 5, the usual tactical-attack target, awards {@link #TACTICAL_POINTS}.
	 * Sizes outside that range clamp to the nearest end. Same size input as
	 * {@link SAWDisruptPlanetMission#victoryPointsFor(MarketAPI)}.
	 */
	public static int tacticalPointsFor(MarketAPI market) {
		if (market == null) return TACTICAL_POINTS;
		int size = market.getSize();
		int smallSize = SAWDisruptPlanetMission.MARKET_SIZE_SMALL;
		int largeSize = SAWDisruptPlanetMission.MARKET_SIZE_LARGE;
		if (size <= smallSize) return TACTICAL_POINTS_SMALL;
		if (size >= largeSize) return TACTICAL_POINTS_LARGE;
		float span = largeSize - smallSize;
		float points = TACTICAL_POINTS_SMALL
				+ (size - smallSize) * (TACTICAL_POINTS_LARGE - TACTICAL_POINTS_SMALL) / span;
		return Math.round(points);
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
		int points = merchantPointsFor(fleetPointsLost(fleet));
		String place = SAWLog.fleetPlace(fleet);
		String desc = "Merchant fleet " + name + " " + lost + SAWLog.in(place);
		add(points, desc, "A merchant fleet was " + lost + ".");
	}

	/**
	 * Lost fleet points at or below 20 award 4. Lost fleet points at or above 80 award 6.
	 * A typical destroyed convoy of about 50 fleet points stays at {@link #MERCHANT_POINTS}.
	 * Same lost-fleet-point input as {@link SAWWarScoreListener#pointsForLoss(float)}.
	 */
	public static int merchantPointsFor(float fleetPointsLost) {
		if (fleetPointsLost <= 0f) return MERCHANT_POINTS;
		if (fleetPointsLost <= MERCHANT_FP_SMALL) return MERCHANT_POINTS_SMALL;
		if (fleetPointsLost >= MERCHANT_FP_LARGE) return MERCHANT_POINTS_LARGE;
		float span = MERCHANT_FP_LARGE - MERCHANT_FP_SMALL;
		float points = MERCHANT_POINTS_SMALL
				+ (fleetPointsLost - MERCHANT_FP_SMALL) * (MERCHANT_POINTS_LARGE - MERCHANT_POINTS_SMALL) / span;
		return Math.round(points);
	}

	protected static float fleetPointsLost(CampaignFleetAPI fleet) {
		if (fleet == null || fleet.getFleetData() == null) return 0f;
		float lost = 0f;
		List<FleetMemberAPI> members = Misc.getSnapshotMembersLost(fleet);
		if (members == null) return 0f;
		for (int i = 0; i < members.size(); i++) {
			FleetMemberAPI member = members.get(i);
			if (member != null) lost += member.getFleetPointCost();
		}
		return lost;
	}

	public static boolean isWarSupplyFleet(CampaignFleetAPI fleet) {
		if (fleet == null) return false;
		if (fleet.getMemoryWithoutUpdate().getBoolean(SAWSupplyFleetMission.MEM_FLEET)) return true;
		if (fleet.getMemoryWithoutUpdate().getBoolean(SAWAlliedConvoyMission.MEM_FLEET)) return true;
		CampaignFleetAPI live = findFleetById(fleet.getId());
		if (live == null || live == fleet) return false;
		return live.getMemoryWithoutUpdate().getBoolean(SAWSupplyFleetMission.MEM_FLEET)
				|| live.getMemoryWithoutUpdate().getBoolean(SAWAlliedConvoyMission.MEM_FLEET);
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
		AntebellumModPlugin.log.info("Antebellum: devastation +" + points + ", " + desc
				+ SAWLog.devastationTotal() + ".");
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
