package antebellum.world;

import java.util.Iterator;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoAPI.CargoItemType;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.loading.WeaponGroupSpec;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.plugins.LevelupPlugin;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;
import antebellum.rulecmd.AnteNGCCMD;

/**
 * Debug new-game start that replaces the occupation fleet with the ships, crew, and cargo
 * from the vanilla save {@code save_Szymon_8570178236385954707}, then grants character
 * level 10 through the normal XP level-up path. Skills stay unspent. Officers, credits,
 * and other campaign state stay at the normal new-game values.
 */
public class AnteDebugSaveFleet {

	public static final String DATA_PATH = "data/antebellum/debug_save_fleet.json";

	/** Character level granted by this debug start. Vanilla and other Antebellum starts stay at 1. */
	public static final int STARTING_LEVEL = 10;

	private AnteDebugSaveFleet() {
	}

	/** Apply once when a new campaign chose the debug save-fleet start. */
	public static void applyIfPending(SectorAPI sector) {
		if (sector == null) return;
		if (!AnteNGCCMD.isPendingDebugSaveFleet()
				&& !sector.getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_DEBUG_SAVE_FLEET)) {
			return;
		}
		if (sector.getMemoryWithoutUpdate().getBoolean(AnteIds.MEM_DEBUG_SAVE_FLEET_APPLIED)) {
			return;
		}
		sector.getMemoryWithoutUpdate().set(AnteIds.MEM_DEBUG_SAVE_FLEET, true);
		if (!apply(sector)) return;
		sector.getMemoryWithoutUpdate().set(AnteIds.MEM_DEBUG_SAVE_FLEET_APPLIED, true);
		AnteNGCCMD.consumePendingDebugSaveFleet();
	}

	public static boolean apply(SectorAPI sector) {
		if (sector == null) return false;
		CampaignFleetAPI fleet = sector.getPlayerFleet();
		if (fleet == null) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet could not find the player fleet");
			return false;
		}
		JSONObject data;
		try {
			data = Global.getSettings().loadJSON(DATA_PATH, AnteIds.MOD_ID);
		} catch (Exception e) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet could not load " + DATA_PATH, e);
			return false;
		}
		JSONArray ships = data.optJSONArray("ships");
		if (ships == null || ships.length() == 0) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet JSON has no ships");
			return false;
		}
		replaceFleet(fleet, ships);
		replaceCargo(fleet, data);
		fleet.getFleetData().updateCargoCapacities();
		fleet.getFleetData().setSyncNeeded();
		fleet.forceSync();
		grantStartingLevel(sector);
		AntebellumModPlugin.log.info("Antebellum: debug save fleet applied "
				+ fleet.getFleetData().getNumMembers() + " ships from " + DATA_PATH);
		return fleet.getFleetData().getNumMembers() > 0;
	}

	/**
	 * Vanilla new-game rules have no command that sets character level. They start at
	 * level 1 and only add skill points with {@code NGCAddCharacterPoints}. This start
	 * adds the XP required for {@link #STARTING_LEVEL}, so the game awards the default
	 * skill-point and story-point pool for those levels. Skills are not spent.
	 */
	protected static void grantStartingLevel(SectorAPI sector) {
		PersonAPI player = sector.getPlayerPerson();
		if (player == null || player.getStats() == null) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet could not find the player character");
			return;
		}
		MutableCharacterStatsAPI stats = player.getStats();
		if (stats.getLevel() >= STARTING_LEVEL) {
			AntebellumModPlugin.log.info("Antebellum: debug save fleet left character level at "
					+ stats.getLevel() + " with " + stats.getPoints() + " unspent skill points");
			return;
		}
		LevelupPlugin levelup = Global.getSettings().getLevelupPlugin();
		if (levelup == null) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet could not find the level-up plugin");
			return;
		}
		int target = STARTING_LEVEL;
		if (levelup.getMaxLevel() > 0 && target > levelup.getMaxLevel()) {
			target = levelup.getMaxLevel();
		}
		long needed = levelup.getXPForLevel(target) - stats.getXP();
		if (needed > 0) {
			stats.addXP(needed);
		}
		AntebellumModPlugin.log.info("Antebellum: debug save fleet set character level to "
				+ stats.getLevel() + " with " + stats.getPoints() + " unspent skill points");
	}

	protected static void replaceFleet(CampaignFleetAPI fleet, JSONArray ships) {
		if (ships == null || ships.length() == 0) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet JSON has no ships");
			return;
		}
		List<FleetMemberAPI> members = fleet.getFleetData().getMembersListCopy();
		for (int i = 0; i < members.size(); i++) {
			fleet.getFleetData().removeFleetMember(members.get(i));
		}
		FleetMemberAPI flagship = null;
		for (int i = 0; i < ships.length(); i++) {
			JSONObject ship = ships.optJSONObject(i);
			if (ship == null) continue;
			FleetMemberAPI member = createMember(ship, i);
			if (member == null) continue;
			fleet.getFleetData().addFleetMember(member);
			if (ship.optBoolean("flagship", false)) flagship = member;
		}
		if (flagship != null) {
			fleet.getFleetData().setFlagship(flagship);
		} else {
			fleet.getFleetData().ensureHasFlagship();
		}
	}

	protected static FleetMemberAPI createMember(JSONObject ship, int index) {
		String hullId = ship.optString("hullId", "");
		if (hullId.length() == 0) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet ship " + index + " has no hullId");
			return null;
		}
		ShipHullSpecAPI hull = Global.getSettings().getHullSpec(hullId);
		if (hull == null) {
			AntebellumModPlugin.log.error("Antebellum: debug save fleet unknown hull " + hullId);
			return null;
		}
		String variantId = "ante_dbg_save_" + index + "_" + hullId;
		ShipVariantAPI variant = Global.getSettings().createEmptyVariant(variantId, hull);
		variant.setSource(VariantSource.REFIT);
		variant.setHullVariantId(variantId);
		String display = ship.optString("variantName", "");
		if (display.length() > 0) variant.setVariantDisplayName(display);
		variant.setNumFluxVents(ship.optInt("vents", 0));
		variant.setNumFluxCapacitors(ship.optInt("capacitors", 0));
		addHullmods(variant, ship);
		addSuppressedMods(variant, ship.optJSONArray("suppressedMods"));
		addWeapons(variant, ship.optJSONObject("weapons"));
		addWings(variant, ship.optJSONArray("wings"));
		addWeaponGroups(variant, ship.optJSONArray("weaponGroups"));
		if (variant.hasUnassignedWeapons()) variant.assignUnassignedWeapons();
		if (variant.getWeaponGroups() == null || variant.getWeaponGroups().isEmpty()) {
			variant.autoGenerateWeaponGroups();
		}
		FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, variant);
		if (member == null) return null;
		String name = ship.optString("name", "");
		if (name.length() > 0) member.setShipName(name);
		member.getRepairTracker().setCR(member.getRepairTracker().getMaxCR());
		if (ship.optBoolean("mothballed", false)) {
			member.getRepairTracker().setMothballed(true);
		}
		return member;
	}

	protected static void addHullmods(ShipVariantAPI variant, JSONObject ship) {
		JSONArray smods = ship.optJSONArray("sMods");
		JSONArray perma = ship.optJSONArray("permaMods");
		JSONArray mods = ship.optJSONArray("hullmods");
		addModList(variant, mods, false, false);
		addModList(variant, perma, true, false);
		addModList(variant, smods, true, true);
	}

	protected static void addModList(ShipVariantAPI variant, JSONArray mods, boolean perma, boolean smod) {
		if (mods == null) return;
		for (int i = 0; i < mods.length(); i++) {
			String id = mods.optString(i, "");
			if (id.length() == 0) continue;
			if (variant.getHullSpec() != null && variant.getHullSpec().isBuiltInMod(id) && !smod) {
				continue;
			}
			if (smod) {
				if (!variant.hasHullMod(id)) variant.addMod(id);
				variant.addPermaMod(id, true);
			} else if (perma) {
				variant.addPermaMod(id);
				if (!variant.hasHullMod(id)) variant.addMod(id);
			} else if (!variant.hasHullMod(id)) {
				variant.addMod(id);
			}
		}
	}

	protected static void addSuppressedMods(ShipVariantAPI variant, JSONArray mods) {
		if (mods == null) return;
		for (int i = 0; i < mods.length(); i++) {
			String id = mods.optString(i, "");
			if (id.length() > 0) variant.addSuppressedMod(id);
		}
	}

	protected static void addWeapons(ShipVariantAPI variant, JSONObject weapons) {
		if (weapons == null) return;
		Iterator<?> keys = weapons.keys();
		ShipHullSpecAPI hull = variant.getHullSpec();
		while (keys.hasNext()) {
			String slot = String.valueOf(keys.next());
			String weaponId = weapons.optString(slot, "");
			if (slot.length() == 0 || weaponId.length() == 0) continue;
			if (hull != null && hull.isBuiltIn(slot)) continue;
			variant.addWeapon(slot, weaponId);
		}
	}

	protected static void addWings(ShipVariantAPI variant, JSONArray wings) {
		if (wings == null) return;
		ShipHullSpecAPI hull = variant.getHullSpec();
		for (int i = 0; i < wings.length(); i++) {
			String wingId = wings.optString(i, "");
			if (wingId.length() == 0) continue;
			if (hull != null && hull.isBuiltInWing(i)) continue;
			variant.setWingId(i, wingId);
		}
	}

	protected static void addWeaponGroups(ShipVariantAPI variant, JSONArray groups) {
		if (groups == null || groups.length() == 0) return;
		for (int i = 0; i < groups.length(); i++) {
			JSONObject groupJson = groups.optJSONObject(i);
			if (groupJson == null) continue;
			WeaponGroupType type = WeaponGroupType.LINKED;
			if ("ALTERNATING".equalsIgnoreCase(groupJson.optString("type", ""))) {
				type = WeaponGroupType.ALTERNATING;
			}
			WeaponGroupSpec group = new WeaponGroupSpec(type);
			group.setAutofireOnByDefault(groupJson.optBoolean("autofire", false));
			JSONArray slots = groupJson.optJSONArray("slots");
			if (slots != null) {
				for (int s = 0; s < slots.length(); s++) {
					String slot = slots.optString(s, "");
					if (slot.length() > 0) group.addSlot(slot);
				}
			}
			variant.addWeaponGroup(group);
		}
	}

	protected static void replaceCargo(CampaignFleetAPI fleet, JSONObject data) {
		CargoAPI cargo = fleet.getCargo();
		if (cargo == null) return;
		float credits = cargo.getCredits().get();
		cargo.clear();
		cargo.getCredits().set(credits);
		cargo.initPartialsIfNeeded();
		JSONObject commodities = data.optJSONObject("commodities");
		if (commodities != null) {
			Iterator<?> keys = commodities.keys();
			while (keys.hasNext()) {
				String id = String.valueOf(keys.next());
				float qty = (float) commodities.optDouble(id, 0d);
				if (id.length() == 0 || qty == 0f) continue;
				cargo.addCommodity(id, qty);
			}
		}
		addItemMap(cargo, CargoItemType.WEAPONS, data.optJSONObject("cargoWeapons"));
		addItemMap(cargo, CargoItemType.FIGHTER_CHIP, data.optJSONObject("cargoFighters"));
		JSONObject hullmods = data.optJSONObject("cargoHullmods");
		if (hullmods != null) {
			Iterator<?> keys = hullmods.keys();
			while (keys.hasNext()) {
				String id = String.valueOf(keys.next());
				int qty = hullmods.optInt(id, 0);
				if (id.length() > 0 && qty > 0) cargo.addHullmods(id, qty);
			}
		}
	}

	protected static void addItemMap(CargoAPI cargo, CargoItemType type, JSONObject items) {
		if (items == null) return;
		Iterator<?> keys = items.keys();
		while (keys.hasNext()) {
			String id = String.valueOf(keys.next());
			int qty = items.optInt(id, 0);
			if (id.length() > 0 && qty > 0) cargo.addItems(type, id, qty);
		}
	}
}
