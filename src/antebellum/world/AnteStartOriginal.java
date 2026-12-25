package antebellum.world;

import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;

/**
 * Startup script for the original start date. That option is still grayed out and coming soon,
 * so this script is not run. The February 188 start does not call it.
 *
 * Holds the Chartery of Opis setup and the Askonia changes that exist only for that earlier scenario:
 * Chartery relations, hiding the Sindrian Diktat and Lion's Guard, and handing Askonia objectives
 * from the Diktat to the Chartery. The unused Chartery Askonia econ is kept at
 * {@code data/antebellum/c178/askonia.json}.
 */
public class AnteStartOriginal {

	private AnteStartOriginal() {
	}

	public static void apply(SectorAPI sector) {
		if (sector == null) return;
		AnteFactions.apply(sector);
		C178Sector.reassignObjectives(sector.getStarSystem("Askonia"), Factions.DIKTAT, AnteIds.CHARTERY);
		AntebellumModPlugin.log.info("Antebellum: AnteStartOriginal applied the Chartery of Opis Askonia setup");
	}
}
