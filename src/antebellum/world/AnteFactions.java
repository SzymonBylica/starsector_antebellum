package antebellum.world;

import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.RepLevel;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AnteIds;

/**
 * Placeholder Chartery of Opis for the Cycle 179 Antebellum start. The Sindrian Diktat does not exist yet in that
 * scenario, so it and the Lion's Guard are hidden from the intel tab. The live February 188 start does not call this.
 */
public class AnteFactions {

	public static void apply(SectorAPI sector) {
		FactionAPI chartery = sector.getFaction(AnteIds.CHARTERY);
		if (chartery == null) return;

		chartery.setRelationship(Factions.PLAYER, 0f);
		chartery.setRelationship(Factions.PERSEAN, RepLevel.FAVORABLE);
		chartery.setRelationship(Factions.INDEPENDENT, RepLevel.WELCOMING);
		chartery.setRelationship(Factions.HEGEMONY, RepLevel.SUSPICIOUS);
		chartery.setRelationship(Factions.TRITACHYON, RepLevel.NEUTRAL);
		chartery.setRelationship(Factions.LUDDIC_CHURCH, RepLevel.NEUTRAL);
		chartery.setRelationship(Factions.KOL, RepLevel.NEUTRAL);
		chartery.setRelationship(Factions.DIKTAT, RepLevel.NEUTRAL);
		chartery.setRelationship(Factions.PIRATES, RepLevel.HOSTILE);
		chartery.setRelationship(Factions.LUDDIC_PATH, RepLevel.HOSTILE);
		chartery.setRelationship(Factions.REMNANTS, RepLevel.HOSTILE);
		chartery.setRelationship(Factions.THREAT, RepLevel.HOSTILE);
		chartery.setRelationship(Factions.DWELLER, RepLevel.HOSTILE);

		hide(sector, Factions.DIKTAT);
		hide(sector, Factions.LIONS_GUARD);
	}

	protected static void hide(SectorAPI sector, String factionId) {
		FactionAPI faction = sector.getFaction(factionId);
		if (faction != null) faction.setShowInIntelTab(false);
	}
}
