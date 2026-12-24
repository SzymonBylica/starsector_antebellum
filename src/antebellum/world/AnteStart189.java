package antebellum.world;

import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;
import antebellum.intel.saw.SecondAIWar;

/**
 * Startup script for the live new-game choice "189 - second AI war".
 * Sets the visible campaign date to cycle 189 and starts the Second AI War.
 * Askonia stays vanilla: Sindrian Diktat, Lion's Guard, and vanilla markets.
 * Does not run AnteStartOriginal or the Chartery of Opis setup.
 * The coming-soon start-date options do not call this script.
 */
public class AnteStart189 {

	private AnteStart189() {
	}

	/** Leaves Askonia as vanilla and keeps the unused Chartery faction off the intel tab. */
	public static void prepareVanillaAskonia(SectorAPI sector) {
		if (sector == null) return;
		show(sector, Factions.DIKTAT);
		show(sector, Factions.LIONS_GUARD);
		hide(sector, AnteIds.CHARTERY);
		AntebellumModPlugin.log.info("Antebellum: AnteStart189 left Askonia as vanilla");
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

	protected static void show(SectorAPI sector, String factionId) {
		FactionAPI faction = sector.getFaction(factionId);
		if (faction != null) faction.setShowInIntelTab(true);
	}

	protected static void hide(SectorAPI sector, String factionId) {
		FactionAPI faction = sector.getFaction(factionId);
		if (faction != null) faction.setShowInIntelTab(false);
	}
}
