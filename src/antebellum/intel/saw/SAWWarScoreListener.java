package antebellum.intel.saw;

import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.ColonyPlayerHostileActListener;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.listeners.ListenerManagerAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.TempData;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * War-balance scoring while the Second AI War is active.
 * Battle losses follow vanilla SDDevastation: destroyed fleet points and 20 FP per point.
 * Trade fleets use a multiplier of 4. Station fleets are doubled. The award is then limited to 1-10. Raids and bombardments use a small Askonia-sized award.
 * Disrupt and tactical mission successes keep their existing points. A tactical bombardment of a
 * Hegemony or Tri-Tachyon market also awards the small bombardment score, whoever carried it out.
 */
public class SAWWarScoreListener implements FleetEventListener, ColonyPlayerHostileActListener {

	/** Vanilla SDDevastation: one devastation point per 20 fleet points destroyed. */
	public static final float FP_PER_POINT = 20f;
	/** Trade-fleet multiplier. Vanilla SDDevastation uses 2. */
	public static final float TRADE_FLEET_MULT = 4f;
	/** Station fleets are doubled. */
	public static final float STATION_FLEET_MULT = 2f;
	/** Vanilla PersonalFleetScript and the mod missions: heavily damaged at or below this fraction of starting FP. */
	public static final float HEAVILY_DAMAGED_FRACTION = 0.33f;
	public static final int MIN_POINTS = 1;
	public static final int MAX_POINTS = 10;
	/** Set on a live fleet after a battle loss for that fleet has already been scored. */
	public static final String MEM_SCORED = "$ante_saw_warScored";
	public static final String MEM_SCORED_IDS = "$ante_saw_scoredFleetIds";

	/**
	 * Askonia instability awards 2 devastation points per stability point below 5.
	 * A raid costs 1-3 stability, tactical bombardment 1, saturation 10. These awards stay in a small range.
	 */
	public static final int RAID_POINTS = 3;
	public static final int TACTICAL_BOMBARD_POINTS = 2;
	public static final int SATURATION_BOMBARD_POINTS = 6;
	/** Losing a market is three times a successful disrupt raid on that market. */
	public static final int LOCATION_LOSS_MULT = 3;

	protected transient BattleAPI lastScoredBattle;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		ListenerManagerAPI listeners = Global.getSector().getListenerManager();
		if (listeners.hasListenerOfClass(SAWWarScoreListener.class)) return;
		listeners.addListener(new SAWWarScoreListener(), true);
	}

	public static void clear() {
		Global.getSector().getListenerManager().removeListenerOfClass(SAWWarScoreListener.class);
	}

	@Override
	public void reportFleetDespawnedToListener(CampaignFleetAPI fleet,
			com.fs.starfarer.api.campaign.CampaignEventListener.FleetDespawnReason reason, Object param) {
	}

	@Override
	public void reportBattleOccurred(CampaignFleetAPI fleet, CampaignFleetAPI primaryWinner, BattleAPI battle) {
		if (!SecondAIWar.isActive() || battle == null) return;
		// ListenerManager calls this with a null fleet, once per battle.
		if (fleet != null) return;
		if (battle == lastScoredBattle) return;
		lastScoredBattle = battle;

		List<CampaignFleetAPI> snapshots = battle.getSnapshotBothSides();
		if (snapshots == null) return;
		for (int i = 0; i < snapshots.size(); i++) {
			scoreFleetLoss(snapshots.get(i), battle);
		}
	}

	protected void scoreFleetLoss(CampaignFleetAPI snapshot, BattleAPI battle) {
		if (snapshot == null || snapshot.getFaction() == null) return;
		String factionId = snapshot.getFaction().getId();
		if (SAWAlliedConvoyMission.isAlliedConvoy(snapshot)) {
			String beneficiary = SAWAlliedConvoyMission.beneficiaryOf(snapshot);
			if (beneficiary != null) factionId = beneficiary;
		}
		if (!isBelligerent(factionId)) return;

		float before = snapshotPoints(snapshot);
		float lost = snapshotPointsLost(snapshot);
		if (before <= 0f || lost <= 0f) return;

		float remaining = before - lost;
		if (remaining < 0f) remaining = 0f;
		boolean destroyed = remaining <= 0f || snapshot.getFleetData().getMembersListCopy().isEmpty();
		boolean heavilyDamaged = remaining <= before * HEAVILY_DAMAGED_FRACTION;
		if (!destroyed && !heavilyDamaged) return;

		if (Misc.isTrader(snapshot) || SAWAlliedConvoyMission.isAlliedConvoy(snapshot)) lost *= TRADE_FLEET_MULT;
		else if (snapshot.isStationMode()) lost *= STATION_FLEET_MULT;

		int magnitude = pointsForLoss(lost);
		String fleetName = snapshot.getName();
		if (fleetName == null || fleetName.length() == 0) fleetName = "fleet";
		String state = destroyed ? "destroyed" : "heavily damaged";
		award(factionId, magnitude, fleetName,
				factionName(factionId) + " fleet " + fleetName + " was " + state + ".",
				SAWLog.fleetPlace(snapshot));
		if (Misc.isTrader(snapshot) || SAWDevastationScore.isOrdinaryMerchant(snapshot)) {
			SAWDevastationScore.addMerchantLoss(snapshot, factionId, fleetName, state);
		}
		markScored(snapshot, battle);
	}

	/**
	 * A supply fleet the mission removes as destroyed or heavily damaged still scores
	 * when the battle listener did not already award that fleet. The killer faction is not checked.
	 */
	public static void scoreSupplyFleetLoss(CampaignFleetAPI fleet, String factionId, float spawnFP,
			float lastFP, boolean destroyed) {
		if (!SecondAIWar.isActive() || factionId == null) return;
		if (!Factions.HEGEMONY.equals(factionId) && !Factions.TRITACHYON.equals(factionId)) return;
		if (alreadyScored(fleet)) return;
		if (fleet != null && scoredId(fleet.getId())) return;

		float remaining = destroyed ? 0f : lastFP;
		if (remaining < 0f) remaining = 0f;
		float lost = spawnFP - remaining;
		if (lost <= 0f) return;
		lost *= TRADE_FLEET_MULT;

		int magnitude = pointsForLoss(lost);
		String fleetName = fleet != null && fleet.getName() != null && fleet.getName().length() > 0
				? fleet.getName() : "supply fleet";
		String state = destroyed ? "destroyed" : "heavily damaged";
		SAWWarScoreListener listener = new SAWWarScoreListener();
		String factionName = Factions.HEGEMONY.equals(factionId) ? "Hegemony" : "Tri-Tachyon";
		if (Global.getSector().getFaction(factionId) != null) {
			factionName = Global.getSector().getFaction(factionId).getDisplayName();
		}
		listener.award(factionId, magnitude, fleetName,
				factionName + " fleet " + fleetName + " was " + state + ".",
				SAWLog.fleetPlace(fleet));
		if (fleet != null) {
			fleet.getMemoryWithoutUpdate().set(MEM_SCORED, true);
			rememberScoredId(fleet.getId());
		}
	}

	/**
	 * An allied convoy belongs to the Luddic Church or the Persean League. A destroyed or
	 * heavily damaged convoy still scores as a trade-fleet loss of the receiving belligerent
	 * when the battle listener did not already award that fleet.
	 */
	public static void scoreAlliedConvoyLoss(CampaignFleetAPI fleet, String beneficiaryId, float spawnFP,
			float lastFP, boolean destroyed) {
		if (!SecondAIWar.isActive() || beneficiaryId == null) return;
		if (!Factions.HEGEMONY.equals(beneficiaryId) && !Factions.TRITACHYON.equals(beneficiaryId)) return;
		if (alreadyScored(fleet)) return;
		if (fleet != null && scoredId(fleet.getId())) return;

		float remaining = destroyed ? 0f : lastFP;
		if (remaining < 0f) remaining = 0f;
		float lost = spawnFP - remaining;
		if (lost <= 0f) return;
		lost *= TRADE_FLEET_MULT;

		int magnitude = pointsForLoss(lost);
		String fleetName = fleet != null && fleet.getName() != null && fleet.getName().length() > 0
				? fleet.getName() : "allied convoy";
		String state = destroyed ? "destroyed" : "heavily damaged";
		SAWWarScoreListener listener = new SAWWarScoreListener();
		String factionName = Factions.HEGEMONY.equals(beneficiaryId) ? "Hegemony" : "Tri-Tachyon";
		if (Global.getSector().getFaction(beneficiaryId) != null) {
			factionName = Global.getSector().getFaction(beneficiaryId).getDisplayName();
		}
		listener.award(beneficiaryId, magnitude, fleetName,
				factionName + " fleet " + fleetName + " was " + state + ".",
				SAWLog.fleetPlace(fleet));
		if (fleet != null) {
			fleet.getMemoryWithoutUpdate().set(MEM_SCORED, true);
			rememberScoredId(fleet.getId());
		}
	}

	protected static boolean alreadyScored(CampaignFleetAPI fleet) {
		return fleet != null && fleet.getMemoryWithoutUpdate().getBoolean(MEM_SCORED);
	}

	protected void markScored(CampaignFleetAPI snapshot, BattleAPI battle) {
		if (snapshot == null) return;
		String id = snapshot.getId();
		rememberScoredId(id);
		if (battle != null) markMatching(battle.getBothSides(), id);
		markMatchingInSector(id);
	}

	protected static boolean scoredId(String id) {
		if (id == null) return false;
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(MEM_SCORED_IDS);
		if (!(raw instanceof List)) return false;
		List<?> ids = (List<?>) raw;
		for (int i = 0; i < ids.size(); i++) {
			if (id.equals(ids.get(i))) return true;
		}
		return false;
	}

	protected static void rememberScoredId(String id) {
		if (id == null) return;
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(MEM_SCORED_IDS);
		List<String> ids;
		if (raw instanceof List) {
			ids = new java.util.ArrayList<String>();
			List<?> existing = (List<?>) raw;
			for (int i = 0; i < existing.size(); i++) {
				if (existing.get(i) != null) ids.add(String.valueOf(existing.get(i)));
			}
		} else {
			ids = new java.util.ArrayList<String>();
		}
		if (!ids.contains(id)) ids.add(id);
		Global.getSector().getMemoryWithoutUpdate().set(MEM_SCORED_IDS, ids);
	}

	protected void markMatching(List<CampaignFleetAPI> fleets, String id) {
		if (fleets == null || id == null) return;
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI fleet = fleets.get(i);
			if (fleet != null && id.equals(fleet.getId())) {
				fleet.getMemoryWithoutUpdate().set(MEM_SCORED, true);
			}
		}
	}

	protected void markMatchingInSector(String id) {
		if (id == null) return;
		java.util.List<com.fs.starfarer.api.campaign.LocationAPI> locations = Global.getSector().getAllLocations();
		for (int i = 0; i < locations.size(); i++) {
			com.fs.starfarer.api.campaign.LocationAPI location = locations.get(i);
			if (location == null) continue;
			markMatching(location.getFleets(), id);
		}
	}

	protected float snapshotPoints(CampaignFleetAPI snapshot) {
		float fp = 0f;
		List<FleetMemberAPI> members = snapshot.getFleetData().getSnapshot();
		if (members == null || members.isEmpty()) {
			return snapshotPointsLost(snapshot) + currentPoints(snapshot);
		}
		for (int i = 0; i < members.size(); i++) {
			FleetMemberAPI member = members.get(i);
			if (member != null) fp += member.getFleetPointCost();
		}
		return fp;
	}

	protected float currentPoints(CampaignFleetAPI snapshot) {
		float fp = 0f;
		List<FleetMemberAPI> members = snapshot.getFleetData().getMembersListCopy();
		if (members == null) return 0f;
		for (int i = 0; i < members.size(); i++) {
			FleetMemberAPI member = members.get(i);
			if (member != null) fp += member.getFleetPointCost();
		}
		return fp;
	}

	protected float snapshotPointsLost(CampaignFleetAPI snapshot) {
		float lost = 0f;
		List<FleetMemberAPI> members = Misc.getSnapshotMembersLost(snapshot);
		if (members == null) return 0f;
		for (int i = 0; i < members.size(); i++) {
			FleetMemberAPI member = members.get(i);
			if (member != null) lost += member.getFleetPointCost();
		}
		return lost;
	}

	public static int pointsForLoss(float fleetPointsLost) {
		int points = Math.round(fleetPointsLost / FP_PER_POINT);
		if (points < MIN_POINTS) points = MIN_POINTS;
		if (points > MAX_POINTS) points = MAX_POINTS;
		return points;
	}

	@Override
	public void reportRaidForValuablesFinishedBeforeCargoShown(InteractionDialogAPI dialog, MarketAPI market,
			TempData actionData, com.fs.starfarer.api.campaign.CargoAPI loot) {
		scoreRaid(market, null);
	}

	@Override
	public void reportRaidToDisruptFinished(InteractionDialogAPI dialog, MarketAPI market, TempData actionData,
			Industry industry) {
		scoreRaid(market, industry);
	}

	@Override
	public void reportTacticalBombardmentFinished(InteractionDialogAPI dialog, MarketAPI market, TempData actionData) {
		scoreTacticalBombardment(market);
	}

	/**
	 * Player bombardments arrive through the hostile-act listener. Scripted bombardments, such as an
	 * invasion fleet or a tactical attack, call this directly. The score follows the market's current owner.
	 */
	public static boolean scoreTacticalBombardment(MarketAPI market) {
		return new SAWWarScoreListener().scoreBombardment(market);
	}

	/**
	 * A successful scripted disrupt raid awards victory points in the mission.
	 * That same success adds the small raid devastation. Player raids arrive through
	 * the hostile-act listener instead. Returns false when this industry already
	 * awarded raid points this war.
	 */
	public static boolean scoreDisruptRaid(MarketAPI market, Industry industry) {
		if (!SecondAIWar.isActive() || market == null || industry == null) return false;
		SAWWarScoreListener listener = new SAWWarScoreListener();
		if (!listener.isBelligerent(market.getFactionId())) return false;
		if (SAWHostileActRecord.alreadyRaided(market, industry)) {
			AntebellumModPlugin.log.info("Antebellum: no raid points at " + market.getName()
					+ "; " + industry.getCurrentName() + " was already raided this war.");
			return false;
		}
		SAWHostileActRecord.markRaided(market, industry);
		SAWDevastationScore.addRaid(market, industry);
		return true;
	}

	/**
	 * A successful special mission awards the attacking side. Hegemony gains move the bar up.
	 * Tri-Tachyon gains move the bar down.
	 */
	public static void scoreSpecialMission(String factionId, int magnitude, String place, String desc, String tooltip) {
		scoreSpecial(factionId, magnitude, true, place, desc, tooltip);
	}

	/** A failed special mission costs the attacking side. */
	public static void scoreSpecialMissionFailure(String factionId, int magnitude, String place, String desc, String tooltip) {
		scoreSpecial(factionId, magnitude, false, place, desc, tooltip);
	}

	protected static void scoreSpecial(String factionId, int magnitude, boolean success, String place, String desc, String tooltip) {
		if (!SecondAIWar.isActive() || magnitude <= 0 || factionId == null) return;
		SAWWarScoreListener listener = new SAWWarScoreListener();
		if (!listener.isBelligerent(factionId)) return;
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null) return;
		boolean hegemony = Factions.HEGEMONY.equals(factionId);
		int points = hegemony == success ? magnitude : -magnitude;
		balance.addFactor(new SAWMissionFactor(points, desc, tooltip), null);
		balance.checkThresholds(null);
		AntebellumModPlugin.log.info("Antebellum: war score " + place + ", " + desc + " " + points
				+ SAWLog.balanceTotal() + ".");
	}

	/**
	 * A captured war market is scored against the faction that lost it.
	 * Call this with the owner from before the capture.
	 */
	public static void scoreLocationLoss(MarketAPI market, String losingFactionId) {
		if (!SecondAIWar.isActive() || market == null || losingFactionId == null) return;
		SAWWarScoreListener listener = new SAWWarScoreListener();
		if (!listener.isBelligerent(losingFactionId)) return;
		int magnitude = SAWDisruptPlanetMission.victoryPointsFor(market) * LOCATION_LOSS_MULT;
		String place = market.getName() != null ? market.getName() : market.getId();
		listener.award(losingFactionId, magnitude, place,
				listener.factionName(losingFactionId) + " lost " + place + ".", null);
	}

	@Override
	public void reportSaturationBombardmentFinished(InteractionDialogAPI dialog, MarketAPI market, TempData actionData) {
		scoreHostileAct(market, SATURATION_BOMBARD_POINTS, "saturation bombardment");
	}

	protected void scoreHostileAct(MarketAPI market, int magnitude, String act) {
		if (!SecondAIWar.isActive() || market == null) return;
		String factionId = market.getFactionId();
		if (!isBelligerent(factionId)) return;
		String place = market.getName() != null ? market.getName() : market.getId();
		award(factionId, magnitude, place,
				factionName(factionId) + " suffered a " + act + " at " + place + ".", null);
		if ("saturation bombardment".equals(act)) {
			SAWDevastationScore.addSaturationBombardment(market);
		}
	}

	/**
	 * A tactical bombardment awards points only the first time that market is
	 * bombarded this war. Later bombardments of the same market add nothing.
	 */
	protected boolean scoreBombardment(MarketAPI market) {
		if (!SecondAIWar.isActive() || market == null) return false;
		String factionId = market.getFactionId();
		if (!isBelligerent(factionId)) return false;
		if (SAWHostileActRecord.alreadyBombarded(market)) {
			AntebellumModPlugin.log.info("Antebellum: no tactical bombardment points at "
					+ market.getName() + "; that place was already bombarded this war.");
			return false;
		}
		SAWHostileActRecord.markBombarded(market);
		scoreHostileAct(market, TACTICAL_BOMBARD_POINTS, "tactical bombardment");
		SAWDevastationScore.addTacticalBombardment(market);
		return true;
	}

	/**
	 * A disrupt raid awards points only for an industry that has not already been
	 * raided this war. A valuables raid awards points only once per market.
	 */
	protected void scoreRaid(MarketAPI market, Industry industry) {
		if (!SecondAIWar.isActive() || market == null) return;
		String factionId = market.getFactionId();
		if (!isBelligerent(factionId)) return;
		if (industry == null) {
			if (SAWHostileActRecord.alreadyValuables(market)) {
				AntebellumModPlugin.log.info("Antebellum: no valuables-raid points at "
						+ market.getName() + "; that place was already raided for valuables this war.");
				return;
			}
			SAWHostileActRecord.markValuables(market);
			scoreHostileAct(market, RAID_POINTS, "raid");
			SAWDevastationScore.addRaid(market);
			return;
		}
		if (SAWHostileActRecord.alreadyRaided(market, industry)) {
			AntebellumModPlugin.log.info("Antebellum: no raid points at " + market.getName()
					+ "; " + industry.getCurrentName() + " was already raided this war.");
			return;
		}
		SAWHostileActRecord.markRaided(market, industry);
		scoreHostileAct(market, RAID_POINTS, "raid");
		SAWDevastationScore.addRaid(market, industry);
	}

	/**
	 * A loss by one belligerent moves the bar toward the other side.
	 * Hegemony losses are negative, toward 0. Tri-Tachyon losses are positive, toward 700.
	 */
	protected void award(String losingFactionId, int magnitude, String place, String tooltip) {
		award(losingFactionId, magnitude, place, tooltip, null);
	}

	protected void award(String losingFactionId, int magnitude, String place, String tooltip, String location) {
		if (magnitude <= 0) return;
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null) return;
		int points = Factions.HEGEMONY.equals(losingFactionId) ? -magnitude : magnitude;
		String desc = factionName(losingFactionId) + " lost " + place;
		balance.addFactor(new SAWMissionFactor(points, desc, tooltip), null);
		balance.checkThresholds(null);
		AntebellumModPlugin.log.info("Antebellum: war score " + place + SAWLog.in(location)
				+ ", lost by " + factionName(losingFactionId)
				+ ", " + magnitude + " points" + SAWLog.balanceTotal() + ".");
	}

	protected boolean isBelligerent(String factionId) {
		return Factions.HEGEMONY.equals(factionId) || Factions.TRITACHYON.equals(factionId);
	}

	protected String factionName(String factionId) {
		if (factionId == null) return "unknown faction";
		if (Global.getSector().getFaction(factionId) == null) return factionId;
		return Global.getSector().getFaction(factionId).getDisplayName();
	}
}
