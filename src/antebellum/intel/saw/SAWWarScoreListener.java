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
 * Battle losses follow vanilla SDDevastation: destroyed fleet points, 20 FP per point, trade fleets doubled.
 * Station fleets are doubled the same way. The award is then limited to 1-10. Raids and bombardments use a small Askonia-sized award.
 * Disrupt and tactical mission successes keep their existing points and do not also take this raid score.
 */
public class SAWWarScoreListener implements FleetEventListener, ColonyPlayerHostileActListener {

	/** Vanilla SDDevastation: one devastation point per 20 fleet points destroyed. */
	public static final float FP_PER_POINT = 20f;
	/** Vanilla SDDevastation trade-fleet multiplier. */
	public static final float TRADE_FLEET_MULT = 2f;
	/** Station fleets use the same doubling as trade fleets. */
	public static final float STATION_FLEET_MULT = 2f;
	/** Vanilla PersonalFleetScript and the mod missions: heavily damaged at or below this fraction of starting FP. */
	public static final float HEAVILY_DAMAGED_FRACTION = 0.33f;
	public static final int MIN_POINTS = 1;
	public static final int MAX_POINTS = 10;

	/**
	 * Askonia instability awards 2 devastation points per stability point below 5.
	 * A raid costs 1-3 stability, tactical bombardment 1, saturation 10. These awards stay in a small range.
	 */
	public static final int RAID_POINTS = 3;
	public static final int TACTICAL_BOMBARD_POINTS = 4;
	public static final int SATURATION_BOMBARD_POINTS = 6;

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
			scoreFleetLoss(snapshots.get(i));
		}
	}

	protected void scoreFleetLoss(CampaignFleetAPI snapshot) {
		if (snapshot == null || snapshot.getFaction() == null) return;
		String factionId = snapshot.getFaction().getId();
		if (!isBelligerent(factionId)) return;

		float before = snapshotPoints(snapshot);
		float lost = snapshotPointsLost(snapshot);
		if (before <= 0f || lost <= 0f) return;

		float remaining = before - lost;
		if (remaining < 0f) remaining = 0f;
		boolean destroyed = remaining <= 0f || snapshot.getFleetData().getMembersListCopy().isEmpty();
		boolean heavilyDamaged = remaining <= before * HEAVILY_DAMAGED_FRACTION;
		if (!destroyed && !heavilyDamaged) return;

		if (Misc.isTrader(snapshot)) lost *= TRADE_FLEET_MULT;
		else if (snapshot.isStationMode()) lost *= STATION_FLEET_MULT;

		int magnitude = pointsForLoss(lost);
		String fleetName = snapshot.getName();
		if (fleetName == null || fleetName.length() == 0) fleetName = "fleet";
		String state = destroyed ? "destroyed" : "heavily damaged";
		award(factionId, magnitude, fleetName,
				factionName(factionId) + " fleet " + fleetName + " was " + state + ".");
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
		scoreHostileAct(market, RAID_POINTS, "raid");
	}

	@Override
	public void reportRaidToDisruptFinished(InteractionDialogAPI dialog, MarketAPI market, TempData actionData,
			Industry industry) {
		scoreHostileAct(market, RAID_POINTS, "raid");
	}

	@Override
	public void reportTacticalBombardmentFinished(InteractionDialogAPI dialog, MarketAPI market, TempData actionData) {
		scoreHostileAct(market, TACTICAL_BOMBARD_POINTS, "tactical bombardment");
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
				factionName(factionId) + " suffered a " + act + " at " + place + ".");
	}

	/**
	 * A loss by one belligerent moves the bar toward the other side.
	 * Hegemony losses are negative, toward 0. Tri-Tachyon losses are positive, toward 200.
	 */
	protected void award(String losingFactionId, int magnitude, String place, String tooltip) {
		if (magnitude <= 0) return;
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null) return;
		int points = Factions.HEGEMONY.equals(losingFactionId) ? -magnitude : magnitude;
		String desc = factionName(losingFactionId) + " lost " + place;
		balance.addFactor(new SAWMissionFactor(points, desc, tooltip), null);
		balance.checkThresholds(null);
		AntebellumModPlugin.log.info("Antebellum: war score " + place + ", lost by " + factionName(losingFactionId)
				+ ", " + magnitude + " points.");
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
