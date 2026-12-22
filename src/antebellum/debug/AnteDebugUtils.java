package antebellum.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.RepLevel;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

/**
 * Credits and diplomacy helpers for Antebellum debug tools.
 */
public class AnteDebugUtils {

	public static final int DEFAULT_CREDIT_GRANT = 1_000_000;
	public static final String MEM_DIPLO_MODE = "$ante_dbg_diploMode";
	public static final String MEM_HAS_SNAPSHOT = "$ante_dbg_diploSnapshot";
	public static final String SNAP_PREFIX = "$ante_dbg_rel_";

	public static enum DiploMode {
		NORMAL,
		FRIENDLY,
		HOSTILE,
	}

	public static boolean addCredits(int amount, TextPanelAPI text) {
		if (amount == 0) return false;
		Global.getSector().getPlayerFleet().getCargo().getCredits().add(amount);
		if (text != null) {
			text.addPara("Added " + amount + " credits.", Global.getSector().getPlayerFaction().getBaseUIColor());
		}
		return true;
	}

	public static DiploMode getDiploMode() {
		String s = Global.getSector().getMemoryWithoutUpdate().getString(MEM_DIPLO_MODE);
		if (s == null) return DiploMode.NORMAL;
		try {
			return DiploMode.valueOf(s);
		} catch (IllegalArgumentException e) {
			return DiploMode.NORMAL;
		}
	}

	public static void setDiploMode(DiploMode mode, TextPanelAPI text) {
		SectorAPI sector = Global.getSector();
		DiploMode prev = getDiploMode();
		if (mode == DiploMode.NORMAL) {
			restoreRelationships(sector);
			sector.getMemoryWithoutUpdate().unset(MEM_DIPLO_MODE);
			if (text != null) text.addPara("Faction relationships restored to their pre-debug values.", com.fs.starfarer.api.util.Misc.getGrayColor());
		} else {
			if (prev == DiploMode.NORMAL) {
				saveSnapshot(sector);
			}
			float value = mode == DiploMode.FRIENDLY ? RepLevel.COOPERATIVE.getMin() : RepLevel.VENGEFUL.getMax();
			applyToAllFactions(sector, value);
			sector.getMemoryWithoutUpdate().set(MEM_DIPLO_MODE, mode.name());
			if (text != null) {
				String label = mode == DiploMode.FRIENDLY ? "friendly (cooperative)" : "hostile (vengeful)";
				text.addPara("Set the player's standing with every faction to " + label + ".", com.fs.starfarer.api.util.Misc.getGrayColor());
			}
		}
	}

	protected static void saveSnapshot(SectorAPI sector) {
		if (sector.getMemoryWithoutUpdate().getBoolean(MEM_HAS_SNAPSHOT)) return;
		FactionAPI player = sector.getPlayerFaction();
		for (FactionAPI faction : sector.getAllFactions()) {
			String id = faction.getId();
			if (Factions.PLAYER.equals(id) || Factions.NEUTRAL.equals(id)) continue;
			sector.getMemoryWithoutUpdate().set(SNAP_PREFIX + id, player.getRelationship(id));
		}
		sector.getMemoryWithoutUpdate().set(MEM_HAS_SNAPSHOT, true);
	}

	protected static void restoreRelationships(SectorAPI sector) {
		if (!sector.getMemoryWithoutUpdate().getBoolean(MEM_HAS_SNAPSHOT)) return;
		FactionAPI player = sector.getPlayerFaction();
		for (FactionAPI faction : sector.getAllFactions()) {
			String id = faction.getId();
			if (Factions.PLAYER.equals(id) || Factions.NEUTRAL.equals(id)) continue;
			String key = SNAP_PREFIX + id;
			if (!sector.getMemoryWithoutUpdate().contains(key)) continue;
			float rel = sector.getMemoryWithoutUpdate().getFloat(key);
			player.setRelationship(id, rel);
			faction.setRelationship(Factions.PLAYER, rel);
			sector.getMemoryWithoutUpdate().unset(key);
		}
		sector.getMemoryWithoutUpdate().unset(MEM_HAS_SNAPSHOT);
	}

	protected static void applyToAllFactions(SectorAPI sector, float value) {
		FactionAPI player = sector.getPlayerFaction();
		for (FactionAPI faction : sector.getAllFactions()) {
			String id = faction.getId();
			if (Factions.PLAYER.equals(id) || Factions.NEUTRAL.equals(id)) continue;
			player.setRelationship(id, value);
			faction.setRelationship(Factions.PLAYER, value);
		}
	}

}