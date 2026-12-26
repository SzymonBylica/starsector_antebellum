package antebellum.world;

import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;

/**
 * Startup script for Cycle 179 - Antebellum. That option is still grayed out and coming soon,
 * so this script is not run. The February 188 start does not call it.
 * The shared Antebellum map is applied by AnteSector. This script holds the Chartery of Opis
 * setup and the Askonia changes that exist only for that earlier scenario: Chartery relations,
 * hiding the Sindrian Diktat and Lion's Guard, and handing Askonia objectives from the Diktat
 * to the Chartery. The unused Chartery Askonia econ is kept at
 * {@code data/antebellum/c179/askonia.json}.
 * The date method is here to match AnteStart188. It is not called while this start is coming soon.
 */
public class AnteStart179 {

	private AnteStart179() {
	}

	public static void apply(SectorAPI sector) {
		if (sector == null) return;
		AnteFactions.apply(sector);
		AnteSector.reassignObjectives(sector.getStarSystem("Askonia"), "Askonia", Factions.DIKTAT, AnteIds.CHARTERY);
		AntebellumModPlugin.log.info("Antebellum: AnteStart179 applied the Chartery of Opis Askonia setup");
	}

	public static void setDate(SectorAPI sector) {
		if (sector == null) return;
		sector.getClock().set(AnteIds.ANTEBELLUM_START_CYCLE, AnteIds.ANTEBELLUM_START_CALENDAR_MONTH,
				AnteIds.ANTEBELLUM_START_DAY);
		AntebellumModPlugin.log.info("Antebellum: AnteStart179 set the campaign date to "
				+ sector.getClock().getDateString());
	}
}
