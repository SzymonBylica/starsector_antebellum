package antebellum;

import org.apache.log4j.Logger;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;

import antebellum.intel.saw.SAWBalanceIntel;
import antebellum.intel.saw.SAWDevastationIntel;
import antebellum.intel.saw.SAWDevastationThresholds;
import antebellum.intel.saw.SAWAztlanNukeAftermathScript;
import antebellum.intel.saw.SAWYmaWarEffects;
import antebellum.intel.saw.SAWMapEffects;
import antebellum.intel.saw.SAWBattleScheduler;
import antebellum.intel.saw.SAWCapitalFleets;
import antebellum.intel.saw.SAWCeasefire;
import antebellum.intel.saw.SAWAntiRaiderPatrolScheduler;
import antebellum.intel.saw.SAWCommerceRaidScheduler;
import antebellum.intel.saw.SAWAlliedConvoyScheduler;
import antebellum.intel.saw.SAWMercenaryRaidScheduler;
import antebellum.intel.saw.SAWSupplyFleetScheduler;
import antebellum.intel.saw.SAWDisruptRaidScheduler;
import antebellum.intel.saw.SAWWarScoreListener;
import antebellum.intel.saw.SAWTacticalAttackScheduler;
import antebellum.intel.saw.SAWWarAutoStartScript;
import antebellum.intel.saw.SAWWarEventDialogScript;
import antebellum.intel.saw.SAWWarRelations;
import antebellum.intel.saw.SAWInvasionStartIntel;
import antebellum.intel.saw.SAWSlightWinInvasion;
import antebellum.intel.saw.SAWEochuMirrorBombingScript;
import antebellum.intel.saw.SAWStrategicBombing;
import antebellum.intel.saw.SAWStrategicBombingEffects;
import antebellum.intel.saw.SAWWarBarEvents;
import antebellum.intel.saw.SAWWarResources;
import antebellum.intel.saw.SecondAIWar;
import antebellum.rulecmd.AnteNGCCMD;
import antebellum.world.AnteDebugSaveFleet;
import antebellum.world.AnteSector;
import antebellum.world.AnteStart188;

public class AntebellumModPlugin extends BaseModPlugin {

	public static Logger log = Global.getLogger(AntebellumModPlugin.class);

	@Override
	public void onNewGame() {
		SectorAPI sector = Global.getSector();
		AnteSector.apply(sector);
		sector.getMemoryWithoutUpdate().set(AnteIds.MEM_C178_START, true);
		log.info("Antebellum: applied the c" + AnteIds.START_CYCLE + " sector changes");
		if (AnteNGCCMD.isPendingSawStart()) {
			AnteStart188.apply(sector);
		}
	}

	@Override
	public void onNewGameAfterEconomyLoad() {
		if (AnteNGCCMD.isPendingSawStart()) {
			AnteStart188.applyRaesvelg(Global.getSector());
		}
	}

	@Override
	public void onNewGameAfterTimePass() {
		if (AnteNGCCMD.isPendingSawStart()) {
			AnteStart188.setDate(Global.getSector());
		}
		AnteDebugSaveFleet.applyIfPending(Global.getSector());
	}

	@Override
	public void onGameLoad(boolean newGame) {
		if (!newGame && !Global.getSector().getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_C178_START)) {
			log.warn("Antebellum: this save was not started with Antebellum enabled; the Antebellum map changes only apply to new games");
		}
		if (newGame && AnteNGCCMD.consumePendingSawStart()) {
			AnteStart188.setDate(Global.getSector());
		}
		if (newGame) {
			AnteDebugSaveFleet.applyIfPending(Global.getSector());
		}
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_C178_START)) {
			AnteStart188.hideLionsGuard(Global.getSector());
		}
		SAWWarAutoStartScript.ensure();
		if (SecondAIWar.isActive()) {
			SAWBalanceIntel balance = SAWBalanceIntel.get();
			if (balance != null) balance.adoptCurrentScale();
			SAWDevastationIntel devastation = SAWDevastationIntel.get();
			if (devastation != null) {
				devastation.adoptInterestStages();
				devastation.adoptMonthlyFactor();
				AntebellumModPlugin.log.info("Antebellum: devastation bar " + devastation.getProgress()
						+ "/" + devastation.getMaxProgress() + ", stages " + devastation.getStages().size());
			}
			if (devastation != null && devastation.getProgress() >= SAWDevastationIntel.PROGRESS_MAX) {
				SecondAIWar.endFromDevastation();
			}
		}
		if (SecondAIWar.isActive()) {
			SAWDevastationIntel devastation = SAWDevastationIntel.get();
			if (devastation != null) SAWMapEffects.ensureEpiphanyPatherFlip(devastation.getProgress());
			if (devastation != null) SAWMapEffects.ensurePirateFlips(devastation.getProgress());
			if (devastation != null) SAWMapEffects.ensureQarasUnrest(devastation.getProgress());
			if (devastation != null) SAWMapEffects.ensureSunStepsDown(devastation.getProgress());
			if (devastation != null && devastation.getProgress() >= SAWDevastationThresholds.HANAN_PACHA_AND_KILLA) {
				SAWYmaWarEffects.ensureHananSequence();
			}
			SAWWarResources.ensureWarStartTimestamp();
			SAWWarRelations.ensureForActiveWar();
			SAWCeasefire.ensureForActiveWar();
			if (devastation != null) SAWMapEffects.ensureKantaTibicenaInvasion(devastation.getProgress());
			SAWBalanceIntel loadedBalance = SAWBalanceIntel.get();
			if (loadedBalance != null) {
				SAWWarBarEvents.reconcileLoadedMissions();
				SAWWarBarEvents.noteBalance(loadedBalance.getProgress());
				SAWStrategicBombing.ensureFromBalance(loadedBalance.getProgress());
				SAWSlightWinInvasion.ensureFromBalance(loadedBalance.getProgress());
				SAWInvasionStartIntel.ensureForActiveWar();
			}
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
		} else {
			SAWCapitalFleets.restore();
			SAWWarScoreListener.clear();
		}
		SAWWarEventDialogScript.ensurePending();
		SAWAztlanNukeAftermathScript.ensure();
		SAWEochuMirrorBombingScript.ensure();
		SAWStrategicBombingEffects.applyColdIfMirrorsGone();
		SAWStrategicBombingEffects.ensureNachiketaAbandonedStation();
	}
}
