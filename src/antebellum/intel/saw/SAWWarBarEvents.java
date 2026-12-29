package antebellum.intel.saw;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

/**
 * Once-only special events on the Second AI War balance bar.
 * Each event records whether it is over and which faction won it.
 */
public class SAWWarBarEvents {

	public static final String TRITACHYON_VICTORY = "tritachyonVictory";
	public static final String TRITACHYON_CLOSE = "tritachyonClose";
	public static final String EOCHU_BOMBING = "eochuBombing";
	public static final String RAESVELG_INVASION = "raesvelgInvasion";
	public static final String SKATHI_INVASION = "skathiInvasion";
	public static final String NACHIKETA_BOMBING = "nachiketaBombing";
	public static final String HEGEMONY_CLOSE = "hegemonyClose";
	public static final String HEGEMONY_VICTORY = "hegemonyVictory";

	public static final String MEM_OVER_PREFIX = "$ante_saw_barEventOver_";
	public static final String MEM_WINNER_PREFIX = "$ante_saw_barEventWinner_";
	public static final String MEM_REACHED_PREFIX = "$ante_saw_barEventReached_";

	private SAWWarBarEvents() {
	}

	public static void clear() {
		if (Global.getSector() == null) return;
		String[] ids = allIds();
		MemoryAPI mem = memory();
		for (int i = 0; i < ids.length; i++) {
			mem.unset(overKey(ids[i]));
			mem.unset(winnerKey(ids[i]));
			mem.unset(reachedKey(ids[i]));
		}
	}

	/**
	 * Older saves already launched a bar mission, but they have no over/winner flags.
	 * If that mission is no longer running, record the winner from the current map.
	 */
	public static void reconcileLoadedMissions() {
		if (!SecondAIWar.isActive() || Global.getSector() == null) return;
		reconcileMission(RAESVELG_INVASION, SAWSlightWinInvasion.MEM_RAESVELG,
				SAWInvasionMission.RAESVELG_TARGET, false, Factions.TRITACHYON, Factions.HEGEMONY);
		reconcileMission(SKATHI_INVASION, SAWSlightWinInvasion.MEM_SKATHI,
				SAWInvasionMission.SKATHI_TARGET, false, Factions.HEGEMONY, Factions.TRITACHYON);
		reconcileMission(NACHIKETA_BOMBING, SAWStrategicBombing.MEM_NACHIKETA,
				SAWStrategicBombingEffects.MARKET_NACHIKETA, true, Factions.TRITACHYON, Factions.HEGEMONY);
		reconcileMission(EOCHU_BOMBING, SAWStrategicBombing.MEM_EOCHU,
				SAWStrategicBombingEffects.MARKET_EOCHU, true, Factions.HEGEMONY, Factions.TRITACHYON);
	}

	public static void noteBalance(int progress) {
		if (!SecondAIWar.isActive()) return;
		noteClose(TRITACHYON_CLOSE, progress <= SAWBalanceIntel.TRITACHYON_CLOSE, Factions.TRITACHYON);
		noteClose(HEGEMONY_CLOSE, progress >= SAWBalanceIntel.HEGEMONY_CLOSE, Factions.HEGEMONY);
		if (progress <= SAWBalanceIntel.TRITACHYON_VICTORY) {
			markReached(TRITACHYON_VICTORY);
			markOver(TRITACHYON_VICTORY, Factions.TRITACHYON);
		}
		if (progress >= SAWBalanceIntel.HEGEMONY_VICTORY) {
			markReached(HEGEMONY_VICTORY);
			markOver(HEGEMONY_VICTORY, Factions.HEGEMONY);
		}
	}

	public static void noteMissionStarted(String eventId) {
		if (eventId == null) return;
		markReached(eventId);
	}

	public static void noteMissionFinished(String targetId, boolean strategicBombing, boolean succeeded,
			String attackerFactionId, String defenderFactionId) {
		String eventId = eventIdForTarget(targetId, strategicBombing);
		if (eventId == null) return;
		markReached(eventId);
		String winner = succeeded ? attackerFactionId : defenderFactionId;
		markOver(eventId, winner);
	}

	public static void noteSkipped(String eventId, String winnerFactionId) {
		if (eventId == null) return;
		markReached(eventId);
		markOver(eventId, winnerFactionId);
	}

	public static String tooltipStatus(Object stageId) {
		String eventId = eventIdForStage(stageId);
		if (eventId == null) return null;
		if (isHappening(eventId)) return "This event is currently happening.";
		if (isOver(eventId)) {
			String winner = winnerName(eventId);
			if (winner == null || winner.length() == 0) return "This event is over.";
			return "This event is over. " + winner + " won.";
		}
		return null;
	}

	public static boolean isOver(String eventId) {
		if (eventId == null || Global.getSector() == null) return false;
		return memory().getBoolean(overKey(eventId));
	}

	public static boolean isHappening(String eventId) {
		if (eventId == null || isOver(eventId)) return false;
		if (isMissionEvent(eventId)) return missionActive(eventId);
		if (TRITACHYON_CLOSE.equals(eventId) || HEGEMONY_CLOSE.equals(eventId)
				|| TRITACHYON_VICTORY.equals(eventId) || HEGEMONY_VICTORY.equals(eventId)) {
			return memory().getBoolean(reachedKey(eventId));
		}
		return false;
	}

	public static String eventIdForStage(Object stageId) {
		if (stageId == SAWBalanceIntel.Stage.TRITACHYON_VICTORY) return TRITACHYON_VICTORY;
		if (stageId == SAWBalanceIntel.Stage.TRITACHYON_CLOSE) return TRITACHYON_CLOSE;
		if (stageId == SAWBalanceIntel.Stage.EOCHU_STRATEGIC_BOMBING) return EOCHU_BOMBING;
		if (stageId == SAWBalanceIntel.Stage.TRITACHYON_ADVANTAGE) return RAESVELG_INVASION;
		if (stageId == SAWBalanceIntel.Stage.HEGEMONY_ADVANTAGE) return SKATHI_INVASION;
		if (stageId == SAWBalanceIntel.Stage.NACHIKETA_STRATEGIC_BOMBING) return NACHIKETA_BOMBING;
		if (stageId == SAWBalanceIntel.Stage.HEGEMONY_CLOSE) return HEGEMONY_CLOSE;
		if (stageId == SAWBalanceIntel.Stage.HEGEMONY_VICTORY) return HEGEMONY_VICTORY;
		return null;
	}

	public static String eventIdForTarget(String targetId, boolean strategicBombing) {
		if (targetId == null) return null;
		if (strategicBombing && SAWStrategicBombingEffects.MARKET_EOCHU.equals(targetId)) return EOCHU_BOMBING;
		if (strategicBombing && SAWStrategicBombingEffects.MARKET_NACHIKETA.equals(targetId)) return NACHIKETA_BOMBING;
		if (!strategicBombing && SAWInvasionMission.RAESVELG_TARGET.equals(targetId)) return RAESVELG_INVASION;
		if (!strategicBombing && SAWInvasionMission.SKATHI_TARGET.equals(targetId)) return SKATHI_INVASION;
		return null;
	}

	protected static void reconcileMission(String eventId, String launchFlag, String targetId,
			boolean strategicBombing, String attackerId, String defenderId) {
		if (isOver(eventId)) return;
		if (!memory().getBoolean(launchFlag)) return;
		markReached(eventId);
		if (SAWInvasionMission.isTargetActive(targetId)) return;
		boolean attackerWon;
		if (strategicBombing && SAWStrategicBombingEffects.MARKET_NACHIKETA.equals(targetId)) {
			attackerWon = SAWStrategicBombingEffects.nachiketaAlreadyLost();
		} else if (strategicBombing) {
			attackerWon = eochuLooksBombed();
		} else {
			attackerWon = marketOwnedBy(targetId, attackerId);
		}
		markOver(eventId, attackerWon ? attackerId : defenderId);
	}

	protected static boolean eochuLooksBombed() {
		if (Global.getSector() == null || Global.getSector().getEconomy() == null) return false;
		MarketAPI market = Global.getSector().getEconomy().getMarket(SAWStrategicBombingEffects.MARKET_EOCHU);
		if (market == null) return false;
		if (market.isPlanetConditionMarketOnly()) return true;
		return market.hasCondition(Conditions.RUINS_SCATTERED)
				|| market.hasCondition(Conditions.RUINS_WIDESPREAD)
				|| market.hasCondition(Conditions.RUINS_EXTENSIVE)
				|| market.hasCondition(Conditions.RUINS_VAST)
				|| !market.hasCondition(SAWStrategicBombingEffects.EOCHU_MIRROR_CONDITION);
	}

	protected static boolean marketOwnedBy(String marketId, String factionId) {
		if (Global.getSector() == null || Global.getSector().getEconomy() == null) return false;
		MarketAPI market = Global.getSector().getEconomy().getMarket(marketId);
		return market != null && factionId.equals(market.getFactionId());
	}

	protected static void noteClose(String eventId, boolean inZone, String side) {
		if (inZone) {
			if (isOver(eventId)) return;
			boolean first = Global.getSector() != null && !memory().getBoolean(reachedKey(eventId));
			markReached(eventId);
			if (first) SAWWarEventSound.play();
			return;
		}
		if (memory().getBoolean(reachedKey(eventId)) && !isOver(eventId)) {
			markOver(eventId, side);
		}
	}

	protected static boolean isMissionEvent(String eventId) {
		return EOCHU_BOMBING.equals(eventId) || NACHIKETA_BOMBING.equals(eventId)
				|| RAESVELG_INVASION.equals(eventId) || SKATHI_INVASION.equals(eventId);
	}

	protected static boolean missionActive(String eventId) {
		if (Global.getSector() == null) return false;
		String targetId = targetForEvent(eventId);
		if (targetId == null) return false;
		return SAWInvasionMission.isTargetActive(targetId);
	}

	protected static String targetForEvent(String eventId) {
		if (EOCHU_BOMBING.equals(eventId)) return SAWStrategicBombingEffects.MARKET_EOCHU;
		if (NACHIKETA_BOMBING.equals(eventId)) return SAWStrategicBombingEffects.MARKET_NACHIKETA;
		if (RAESVELG_INVASION.equals(eventId)) return SAWInvasionMission.RAESVELG_TARGET;
		if (SKATHI_INVASION.equals(eventId)) return SAWInvasionMission.SKATHI_TARGET;
		return null;
	}

	protected static void markReached(String eventId) {
		if (eventId == null || Global.getSector() == null) return;
		memory().set(reachedKey(eventId), true);
	}

	protected static void markOver(String eventId, String winnerFactionId) {
		if (eventId == null || Global.getSector() == null) return;
		MemoryAPI mem = memory();
		mem.set(overKey(eventId), true);
		if (winnerFactionId != null && winnerFactionId.length() > 0) {
			mem.set(winnerKey(eventId), winnerFactionId);
		}
	}

	protected static String winnerName(String eventId) {
		if (Global.getSector() == null) return null;
		String factionId = memory().getString(winnerKey(eventId));
		if (factionId == null || factionId.length() == 0) return null;
		FactionAPI faction = Global.getSector().getFaction(factionId);
		if (faction != null && faction.getDisplayName() != null) return faction.getDisplayName();
		return factionId;
	}

	protected static String[] allIds() {
		return new String[] {
				TRITACHYON_VICTORY, TRITACHYON_CLOSE, EOCHU_BOMBING, RAESVELG_INVASION,
				SKATHI_INVASION, NACHIKETA_BOMBING, HEGEMONY_CLOSE, HEGEMONY_VICTORY
		};
	}

	protected static String overKey(String eventId) {
		return MEM_OVER_PREFIX + eventId;
	}

	protected static String winnerKey(String eventId) {
		return MEM_WINNER_PREFIX + eventId;
	}

	protected static String reachedKey(String eventId) {
		return MEM_REACHED_PREFIX + eventId;
	}

	protected static MemoryAPI memory() {
		return Global.getSector().getMemoryWithoutUpdate();
	}
}
