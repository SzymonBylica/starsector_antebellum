package antebellum.intel.saw;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;

import antebellum.AntebellumModPlugin;

/**
 * Starts, ends and adjusts the Second AI War event (the balance and devastation meters).
 * Entry point for the console commands, the market debug menu, and the automatic March 189 start.
 */
public class SecondAIWar {

	/** "hegemony" or "tritachyon" once a side wins; unset while the war runs or after it is ended manually. */
	public static final String MEM_WINNER = "$ante_saw_winner";
	public static final String MEM_ACTIVE = "$ante_saw_active";
	/** Turns on when the Second AI War ends. The war cannot start again after this is set. */
	public static final String MEM_ENDED = "$ante_saw_ended";

	public static boolean isActive() {
		return SAWBalanceIntel.get() != null || SAWDevastationIntel.get() != null;
	}

	public static boolean hasEnded() {
		return Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_ENDED);
	}

	public static boolean start(TextPanelAPI text) {
		if (hasEnded() || isActive()) return false;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_WINNER);
		mem.unset(SAWBalanceIntel.MEM_HEGEMONY_DESPERATE);
		mem.unset(SAWBalanceIntel.MEM_TRITACHYON_DESPERATE);
		SAWStrategicBombing.clearLaunchFlags();
		SAWSlightWinInvasion.clearLaunchFlags();
		SAWInvasionStartIntel.clear();
		SAWWarBarEvents.clear();
		mem.unset(SAWDevastationIntel.MEM_LEVEL);
		mem.unset(SAWYmaWarEffects.MEM_HANAN_PK_DONE);
		mem.unset(SAWHananPachaOutcomeScript.MEM_START);
		mem.unset(SAWHananPachaOutcomeScript.MEM_WAIT);
		mem.unset(SAWSunStepsDownScript.MEM_DONE);
		mem.unset(SAWWarEventDialogScript.MEM_START_DONE);
		SAWCeasefire.clear();
		SAWWarResources.clearCutState();
		SAWWarResources.markWarStart();
		SAWHostileActRecord.clear();
		mem.set(MEM_ACTIVE, true);
		new SAWDevastationIntel(text, true);
		SAWDevastationIntel devastation = SAWDevastationIntel.get();
		if (devastation != null) devastation.adoptInterestStages();
		new SAWBalanceIntel(text, true);
		SAWWarRelations.apply();
		SAWDisruptRaidScheduler.ensure();
		SAWTacticalAttackScheduler.ensure();
		SAWBattleScheduler.ensure();
		SAWCommerceRaidScheduler.ensure();
		SAWAntiRaiderPatrolScheduler.ensure();
		SAWSupplyFleetScheduler.ensure();
		SAWAlliedConvoyScheduler.ensure();
		SAWMercenaryRaidScheduler.ensure();
		SAWCapitalFleets.ensure();
		SAWWarScoreListener.ensure();
		SAWWarEventDialogScript.showStart();
		return true;
	}

	/** Ends the event without a winner. */
	public static boolean end() {
		if (!isActive()) return false;
		closeWar();
		markEnded();
		return true;
	}

	/** Called by the balance meter when one side reaches its end of the bar. */
	public static void finish(String winnerFactionId) {
		if (!isActive()) return;
		Global.getSector().getMemoryWithoutUpdate().set(MEM_WINNER, winnerFactionId);
		closeWar();
		markEnded();
	}

	/** Devastation has reached its maximum. Ends the war on the same path as a score victory. */
	public static void endFromDevastation() {
		if (!isActive()) return;
		end();
	}

	protected static void closeWar() {
		SAWDisruptPlanetMission.abortAll();
		SAWTacticalAttackMission.abortAll();
		SAWInvasionMission.abortAll();
		SAWInvasionStartIntel.clear();
		SAWBattleMission.abortAll();
		SAWCommerceRaidMission.abortAll();
		SAWAntiRaiderPatrolMission.abortAll();
		SAWMercenaryRaidMission.abortAll();
		SAWSupplyFleetMission.abortAll();
		SAWAlliedConvoyMission.abortAll();
		SAWDisruptRaidScheduler.clear();
		SAWTacticalAttackScheduler.clear();
		SAWBattleScheduler.clear();
		SAWCommerceRaidScheduler.clear();
		SAWAntiRaiderPatrolScheduler.clear();
		SAWSupplyFleetScheduler.clear();
		SAWAlliedConvoyScheduler.clear();
		SAWMercenaryRaidScheduler.clear();
		SAWCapitalFleets.restore();
		SAWWarScoreListener.clear();
		SAWCeasefire.clear();
		endIntels();
	}

	protected static void markEnded() {
		Global.getSector().getMemoryWithoutUpdate().set(MEM_ENDED, true);
		SAWWarEventDialogScript.showEnd();
	}

	protected static void endIntels() {
		Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
		SAWWarRelations.clear();
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance != null) balance.endImmediately();
		SAWDevastationIntel devastation = SAWDevastationIntel.get();
		if (devastation != null) devastation.endImmediately();
	}

	/**
	 * @param points positive moves the balance toward a Hegemony victory, negative toward Tri-Tachyon.
	 * @param dialog may be null; when given, the intel update is printed in its text panel.
	 */
	public static boolean addBalance(int points, InteractionDialogAPI dialog) {
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		if (balance == null || points == 0) return false;
		balance.addFactor(new SAWDebugFactor(points), dialog);
		balance.checkThresholds(dialog == null ? null : dialog.getTextPanel());
		AntebellumModPlugin.log.info("Antebellum: war score debug " + points + SAWLog.balanceTotal() + ".");
		return true;
	}

	public static boolean addDevastation(int points, InteractionDialogAPI dialog) {
		SAWDevastationIntel devastation = SAWDevastationIntel.get();
		if (devastation == null || points == 0) return false;
		devastation.addFactor(new SAWDebugFactor(points), dialog);
		AntebellumModPlugin.log.info("Antebellum: devastation debug " + points + SAWLog.devastationTotal() + ".");
		return true;
	}

	public static String getStatus() {
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		SAWDevastationIntel devastation = SAWDevastationIntel.get();
		if (balance == null && devastation == null) {
			if (hasEnded()) {
				String winner = Global.getSector().getMemoryWithoutUpdate().getString(MEM_WINNER);
				return "The Second AI War has ended." + (winner != null ? " Last winner: " + winner + "." : "");
			}
			String winner = Global.getSector().getMemoryWithoutUpdate().getString(MEM_WINNER);
			return "The Second AI War event is not running." + (winner != null ? " Last winner: " + winner + "." : "");
		}
		StringBuilder sb = new StringBuilder("Second AI War is running.");
		if (balance != null) {
			sb.append(" Balance: ").append(balance.getProgress()).append("/").append(balance.getMaxProgress())
				.append(" (0 = Tri-Tachyon wins, starts at ").append(SAWBalanceIntel.START).append(", ")
				.append(balance.getMaxProgress()).append(" = Hegemony wins), monthly ")
				.append(signed(balance.getMonthlyProgress())).append(".");
		}
		if (devastation != null) {
			sb.append(" Devastation: ").append(devastation.getProgress()).append("/").append(devastation.getMaxProgress())
				.append(", monthly ").append(signed(devastation.getMonthlyProgress())).append(".");
		}
		if (SAWCeasefire.isActive()) {
			sb.append(" Ceasefire flag: on.");
		} else {
			sb.append(" Ceasefire flag: off.");
		}
		return sb.toString();
	}

	protected static String signed(int value) {
		return value > 0 ? "+" + value : "" + value;
	}
}
