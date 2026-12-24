package antebellum;

import org.apache.log4j.Logger;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;

import antebellum.intel.saw.SAWCapitalFleets;
import antebellum.intel.saw.SAWCommerceRaidScheduler;
import antebellum.intel.saw.SAWSupplyFleetScheduler;
import antebellum.intel.saw.SAWDisruptRaidScheduler;
import antebellum.intel.saw.SAWWarScoreListener;
import antebellum.intel.saw.SAWTacticalAttackScheduler;
import antebellum.intel.saw.SAWWarRelations;
import antebellum.intel.saw.SecondAIWar;
import antebellum.rulecmd.AnteNGCCMD;
import antebellum.world.AnteFactions;
import antebellum.world.C178Sector;

public class AntebellumModPlugin extends BaseModPlugin {

	public static Logger log = Global.getLogger(AntebellumModPlugin.class);

	@Override
	public void onNewGame() {
		SectorAPI sector = Global.getSector();
		C178Sector.apply(sector);
		AnteFactions.apply(sector);
		sector.getMemoryWithoutUpdate().set(AnteIds.MEM_C178_START, true);
		log.info("Antebellum: applied the c" + AnteIds.START_CYCLE + " sector changes");
	}

	@Override
	public void onGameLoad(boolean newGame) {
		if (!newGame && !Global.getSector().getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_C178_START)) {
			log.warn("Antebellum: this save was not started with Antebellum enabled; the c178 map changes only apply to new games");
		}
		if (newGame && AnteNGCCMD.consumePendingSawStart() && !SecondAIWar.isActive()) {
			SecondAIWar.start(null);
			log.info("Antebellum: started the Second AI War from the 189 new-game choice");
		}
		if (SecondAIWar.isActive()) {
			SAWWarRelations.ensureForActiveWar();
			SAWDisruptRaidScheduler.ensure();
			SAWTacticalAttackScheduler.ensure();
			SAWCommerceRaidScheduler.ensure();
			SAWSupplyFleetScheduler.ensure();
			SAWCapitalFleets.ensure();
			SAWWarScoreListener.ensure();
		} else {
			SAWCapitalFleets.restore();
			SAWWarScoreListener.clear();
		}
	}
}
