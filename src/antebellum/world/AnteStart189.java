package antebellum.world;

import com.fs.starfarer.api.campaign.SectorAPI;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;
import antebellum.intel.saw.SecondAIWar;

/**
 * Startup script for the live new-game choice "189 - second AI war".
 * Sets the visible campaign date to cycle 189 and starts the Second AI War.
 * The coming-soon start-date options do not call this script.
 */
public class AnteStart189 {

	private AnteStart189() {
	}

	public static void setDate(SectorAPI sector) {
		if (sector == null) return;
		sector.getClock().set(AnteIds.WAR_START_CYCLE, 1, 1);
		AntebellumModPlugin.log.info("Antebellum: AnteStart189 set the campaign date to "
				+ sector.getClock().getDateString());
	}

	public static void startWar() {
		if (SecondAIWar.isActive()) return;
		SecondAIWar.start(null);
		AntebellumModPlugin.log.info("Antebellum: AnteStart189 started the Second AI War");
	}
}
