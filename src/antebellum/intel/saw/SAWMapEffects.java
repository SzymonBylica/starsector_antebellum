package antebellum.intel.saw;

import java.awt.Color;

import antebellum.AntebellumModPlugin;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.sd.SDResolution;
import com.fs.starfarer.api.util.Misc;

/**
 * Applies Second AI War map changes at devastation thresholds.
 * Epiphany at 50 becomes a Luddic Path planet. Garnir at 100, Donn at 150, Kanni at 350,
 * and Port Tse at 450 become pirate free ports.
 * The Garnir and Donn flips also place two pirate fleets at those worlds.
 * Hanan Pacha and Killa change at 200. Qaras at 250 gets unrest and a stability penalty,
 * and stays under its current owner. Devastation 300 shows a placeholder dialog that
 * Artemisia Sun is stepping down. Devastation 500 launches the existing pirate invasion
 * of Tibicena. Later interest points stay presentation-only.
 */
public class SAWMapEffects {

	public static final String MEM_EPIPHANY_PATHERS = "$ante_epiphany_pather_flip_done";
	public static final String MEM_GARNIR_PIRATES = "$ante_garnir_pirate_flip_done";
	public static final String MEM_DONN_PIRATES = "$ante_donn_pirate_flip_done";
	public static final String MEM_KANNI_PIRATES = "$ante_kanni_pirate_flip_done";
	public static final String MEM_PORT_TSE_PIRATES = "$ante_port_tse_pirate_flip_done";
	/** Set once devastation 500 has launched or skipped the Tibicena invasion. */
	public static final String MEM_KANTA_TIBICENA = "$ante_kanta_tibicena_invasion_done";

	public static final String MARKET_EPIPHANY = "epiphany";
	public static final String DESC_EPIPHANY_PATHERS = "planet_epiphany_pathers";
	/** Primary entity / market id for Garnir (Corvus III-A). */
	public static final String MARKET_GARNIR = "corvus_IIIa";
	public static final String MARKET_DONN = "donn";
	public static final String MARKET_KANNI = "kanni";
	public static final String MARKET_PORT_TSE = "port_tse";

	/** Two pirate fleets that appear at Garnir or Donn when that world flips. 50% above the old 50 and 70. */
	public static final float[] PIRATE_FLEET_FP = {75f, 105f};
	public static final String MEM_GARNIR_FLEET = "$ante_garnir_pirate_fleet";
	public static final String MEM_DONN_FLEET = "$ante_donn_pirate_fleet";

	public static void applyThresholds(int progressBefore, int progressAfter) {
		if (progressBefore < SAWDevastationThresholds.EPIPHANY_PATHERS
				&& progressAfter >= SAWDevastationThresholds.EPIPHANY_PATHERS) {
			applyEpiphanyPatherFlip();
		}
		if (progressBefore < SAWDevastationThresholds.PLAYTEST_GARNIR_PIRATE_FLIP
				&& progressAfter >= SAWDevastationThresholds.PLAYTEST_GARNIR_PIRATE_FLIP) {
			applyPlaytestGarnirPirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.DONN_PIRATES
				&& progressAfter >= SAWDevastationThresholds.DONN_PIRATES) {
			applyDonnPirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.PLAYTEST_HANAN_PACHA_PLANETKILLER
				&& progressAfter >= SAWDevastationThresholds.PLAYTEST_HANAN_PACHA_PLANETKILLER) {
			SAWYmaWarEffects.applyPlaytestHananPachaPlanetKiller();
		}
		if (progressBefore < SAWDevastationThresholds.QARAS_UNREST
				&& progressAfter >= SAWDevastationThresholds.QARAS_UNREST) {
			SAWQarasUnrestScript.applyFromThreshold();
		}
		if (progressBefore < SAWDevastationThresholds.SUN_STEPS_DOWN
				&& progressAfter >= SAWDevastationThresholds.SUN_STEPS_DOWN) {
			SAWSunStepsDownScript.applyFromThreshold();
		}
		if (progressBefore < SAWDevastationThresholds.KANNI_MERCENARIES
				&& progressAfter >= SAWDevastationThresholds.KANNI_MERCENARIES) {
			applyKanniPirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.PORT_TSE_MERCENARIES
				&& progressAfter >= SAWDevastationThresholds.PORT_TSE_MERCENARIES) {
			applyPortTsePirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.KANTA_TIBICENA
				&& progressAfter >= SAWDevastationThresholds.KANTA_TIBICENA) {
			applyKantaTibicenaInvasion();
		}
	}

	/** A save already past 300 still needs the Sun placeholder dialog if it has not been shown. */
	public static void ensureSunStepsDown(int progress) {
		if (progress >= SAWDevastationThresholds.SUN_STEPS_DOWN) {
			SAWSunStepsDownScript.applyFromThreshold();
		}
	}

	/** A save already past 250 still needs the Qaras unrest mark. */
	public static void ensureQarasUnrest(int progress) {
		if (progress >= SAWDevastationThresholds.QARAS_UNREST) {
			SAWQarasUnrestScript.applyFromThreshold();
		} else {
			SAWQarasUnrestScript.ensure();
		}
	}

	/** A save already past 50 still needs the Epiphany Path flip if it has not been applied. */
	public static void ensureEpiphanyPatherFlip(int progress) {
		if (progress >= SAWDevastationThresholds.EPIPHANY_PATHERS) {
			applyEpiphanyPatherFlip();
		}
	}

	/** A save already past 150, 350, or 450 still needs the pirate flips if they have not been applied. */
	public static void ensurePirateFlips(int progress) {
		if (progress >= SAWDevastationThresholds.GARNIR_PIRATES) {
			applyPlaytestGarnirPirateFlip();
		}
		if (progress >= SAWDevastationThresholds.DONN_PIRATES) {
			applyDonnPirateFlip();
			ensureDonnPirateFleets();
		}
		if (progress >= SAWDevastationThresholds.KANNI_MERCENARIES) {
			applyKanniPirateFlip();
		}
		if (progress >= SAWDevastationThresholds.PORT_TSE_MERCENARIES) {
			applyPortTsePirateFlip();
		}
	}

	/** A save already past 500 still needs the Tibicena invasion if it has not been launched. */
	public static void ensureKantaTibicenaInvasion(int progress) {
		if (progress >= SAWDevastationThresholds.KANTA_TIBICENA) {
			applyKantaTibicenaInvasion();
		}
	}

	/**
	 * Starts the existing pirate invasion of Tibicena. Does not spawn a second mission
	 * if that invasion is already running or Tibicena is already pirate owned.
	 */
	public static void applyKantaTibicenaInvasion() {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_KANTA_TIBICENA)) return;

		MarketAPI tibicena = findMarket(SAWInvasionMission.DEBUG_TARGET);
		if (tibicena != null && Factions.PIRATES.equals(tibicena.getFactionId())) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_KANTA_TIBICENA, true);
			AntebellumModPlugin.log.info("Antebellum: devastation 500 skipped the Tibicena invasion; Tibicena is already pirate owned.");
			return;
		}
		String targetId = tibicena != null ? tibicena.getId() : SAWInvasionMission.DEBUG_TARGET;
		if (SAWInvasionMission.isTargetActive(targetId)
				|| SAWInvasionMission.isTargetActive(SAWInvasionMission.DEBUG_TARGET)) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_KANTA_TIBICENA, true);
			AntebellumModPlugin.log.info("Antebellum: devastation 500 skipped the Tibicena invasion; an invasion is already active.");
			return;
		}

		if (SAWCeasefire.blocksCombatSpawns()) {
			AntebellumModPlugin.log.info("Antebellum: devastation 500 delayed the Tibicena invasion during the ceasefire.");
			return;
		}
		String result = SAWInvasionMission.spawnDebug();
		if (result != null && result.startsWith("Invasion failed")) {
			AntebellumModPlugin.log.warn("Antebellum: devastation 500 could not launch the Tibicena invasion: " + result);
			return;
		}
		Global.getSector().getMemoryWithoutUpdate().set(MEM_KANTA_TIBICENA, true);
		AntebellumModPlugin.log.info("Antebellum: devastation 500 launched the pirate invasion of Tibicena.");
	}

	protected static MarketAPI findMarket(String key) {
		if (key == null || key.length() == 0) return null;
		if (Global.getSector() == null) return null;
		if (Global.getSector().getEconomy() != null) {
			MarketAPI market = Global.getSector().getEconomy().getMarket(key);
			if (market != null) return market;
		}
		SectorEntityToken entity = Global.getSector().getEntityById(key);
		if (entity != null && entity.getMarket() != null) return entity.getMarket();
		return null;
	}

	/**
	 * Finishes the existing devastation-50 Epiphany gate. The same kind of threshold
	 * used for Garnir, Donn, Kanni, and Port Tse: crossing the interest point changes
	 * ownership. Epiphany becomes Luddic Path and is not made a free port.
	 */
	public static void applyEpiphanyPatherFlip() {
		try {
			if (Global.getSector() == null || Global.getSector().getMemoryWithoutUpdate() == null) return;
			if (Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_EPIPHANY_PATHERS)) return;

			MarketAPI market = findMarket(MARKET_EPIPHANY);
			if (market == null) {
				AntebellumModPlugin.log.warn("Antebellum: Epiphany market " + MARKET_EPIPHANY
						+ " not found for the Pather flip");
				return;
			}
			if (!Factions.LUDDIC_PATH.equals(market.getFactionId())) {
				SDResolution.changeFaction(market, Factions.LUDDIC_PATH, null, 0);
				SectorEntityToken entity = market.getPrimaryEntity();
				if (entity != null) {
					entity.setFaction(Factions.LUDDIC_PATH);
				}
			}
			SectorEntityToken planet = market.getPrimaryEntity();
			if (planet != null) {
				planet.setCustomDescriptionId(DESC_EPIPHANY_PATHERS);
			}
			antebellum.world.AnteSector.reassignObjectives(
					Global.getSector().getStarSystem("Al Gebbar"), "Al Gebbar",
					Factions.INDEPENDENT, Factions.LUDDIC_PATH);

			Global.getSector().getMemoryWithoutUpdate().set(MEM_EPIPHANY_PATHERS, true);

			MessageIntel intel = new MessageIntel();
			Color pathColor = Misc.getNegativeHighlightColor();
			if (Global.getSector().getFaction(Factions.LUDDIC_PATH) != null) {
				pathColor = Global.getSector().getFaction(Factions.LUDDIC_PATH).getColor();
			}
			intel.addLine(
					"War chaos on the fringes: the civilian council of Epiphany has been swept aside. "
							+ "The Luddic Path now holds the world.",
					Misc.getNegativeHighlightColor(),
					new String[] {"Epiphany", "Luddic Path"},
					Misc.getHighlightColor(),
					pathColor);
			if (Global.getSettings() != null) {
				intel.setIcon(Global.getSettings().getSpriteName("events", "sd_devastation"));
			}
			if (Global.getSector().getIntelManager() != null) {
				Global.getSector().getIntelManager().addIntel(intel);
			}
			AntebellumModPlugin.log.info("Antebellum: Epiphany flipped to the Luddic Path at devastation "
					+ SAWDevastationThresholds.EPIPHANY_PATHERS + ".");
		} catch (RuntimeException ex) {
			AntebellumModPlugin.log.warn("Antebellum: Epiphany Pather flip failed", ex);
		}
	}

	public static void applyPlaytestGarnirPirateFlip() {
		applyPirateFlip(MARKET_GARNIR, MEM_GARNIR_PIRATES, "Garnir",
				"War chaos on the fringes: the independent miners of Garnir have been swept aside. "
						+ "Brigands now run the moon as a free port, much as they did in later cycles.");
	}

	public static void applyDonnPirateFlip() {
		applyPirateFlip(MARKET_DONN, MEM_DONN_PIRATES, "Donn",
				"War chaos on the fringes: the independent recruiters of Donn have been swept aside. "
						+ "Brigands now run the world as a free port.");
		ensureDonnPirateFleets();
	}

	public static void applyKanniPirateFlip() {
		applyPirateFlip(MARKET_KANNI, MEM_KANNI_PIRATES, "Kanni",
				"War chaos on the fringes: the corporate concession on Kanni has been swept aside. "
						+ "Brigands now run the world as a free port.");
	}

	public static void applyPortTsePirateFlip() {
		applyPirateFlip(MARKET_PORT_TSE, MEM_PORT_TSE_PIRATES, "Port Tse",
				"War chaos on the fringes: the company station at Port Tse has been swept aside. "
						+ "Brigands now run the station as a free port.");
	}

	protected static void applyPirateFlip(String marketId, String memoryKey, String worldName, String message) {
		try {
			if (Global.getSector() == null || Global.getSector().getMemoryWithoutUpdate() == null) return;
			if (Global.getSector().getMemoryWithoutUpdate().getBoolean(memoryKey)) return;

			MarketAPI market = findMarket(marketId);
			if (market == null) {
				AntebellumModPlugin.log.warn("Antebellum: " + worldName + " market " + marketId + " not found for pirate flip");
				return;
			}
			if (Factions.PIRATES.equals(market.getFactionId())) {
				Global.getSector().getMemoryWithoutUpdate().set(memoryKey, true);
				AntebellumModPlugin.log.info("Antebellum: " + worldName + " is already pirate owned; pirate flip skipped.");
				return;
			}

			SDResolution.changeFaction(market, Factions.PIRATES, null, 0);
			market.setFreePort(true);
			SectorEntityToken entity = market.getPrimaryEntity();
			if (entity != null) {
				entity.setFaction(Factions.PIRATES);
			}

			Global.getSector().getMemoryWithoutUpdate().set(memoryKey, true);
			if (MARKET_GARNIR.equals(marketId)) {
				spawnPirateFleets(market, "Garnir", MEM_GARNIR_FLEET);
			}
			if (MARKET_DONN.equals(marketId)) {
				spawnPirateFleets(market, "Donn", MEM_DONN_FLEET);
			}

			MessageIntel intel = new MessageIntel();
			Color pirateColor = Misc.getNegativeHighlightColor();
			if (Global.getSector().getFaction(Factions.PIRATES) != null) {
				pirateColor = Global.getSector().getFaction(Factions.PIRATES).getColor();
			}
			intel.addLine(
					message,
					Misc.getNegativeHighlightColor(),
					new String[] {worldName, "free port"},
					Misc.getHighlightColor(),
					pirateColor);
			if (Global.getSettings() != null) {
				intel.setIcon(Global.getSettings().getSpriteName("events", "sd_devastation"));
			}
			if (Global.getSector().getIntelManager() != null) {
				Global.getSector().getIntelManager().addIntel(intel);
			}
		} catch (RuntimeException ex) {
			AntebellumModPlugin.log.warn("Antebellum: " + worldName + " pirate flip failed", ex);
		}
	}

	/**
	 * A save that already flipped Donn before fleets were added still needs those fleets
	 * if none of the tagged Donn pirate fleets remain.
	 */
	protected static void ensureDonnPirateFleets() {
		MarketAPI market = findMarket(MARKET_DONN);
		if (market == null || !Factions.PIRATES.equals(market.getFactionId())) return;
		if (hasTaggedFleet(MEM_DONN_FLEET)) return;
		spawnPirateFleets(market, "Donn", MEM_DONN_FLEET);
	}

	protected static boolean hasTaggedFleet(String memoryKey) {
		if (Global.getSector() == null || memoryKey == null) return false;
		java.util.List<com.fs.starfarer.api.campaign.LocationAPI> locations = Global.getSector().getAllLocations();
		if (locations == null) return false;
		for (int i = 0; i < locations.size(); i++) {
			com.fs.starfarer.api.campaign.LocationAPI location = locations.get(i);
			if (location == null || location.getFleets() == null) continue;
			for (int j = 0; j < location.getFleets().size(); j++) {
				CampaignFleetAPI fleet = location.getFleets().get(j);
				if (fleet != null && fleet.getMemoryWithoutUpdate().getBoolean(memoryKey)) return true;
			}
		}
		return false;
	}

	/**
	 * Two pirate fleets appear at the flipped world. They belong to the pirates and
	 * patrol that world. This is a local presence, not an invasion.
	 */
	protected static void spawnPirateFleets(MarketAPI market, String worldName, String fleetMemory) {
		if (market == null || market.getPrimaryEntity() == null || market.getContainingLocation() == null) {
			AntebellumModPlugin.log.warn("Antebellum: " + worldName + " pirate fleets skipped; "
					+ worldName + " has no spawn point.");
			return;
		}
		int spawned = 0;
		for (int i = 0; i < PIRATE_FLEET_FP.length; i++) {
			CampaignFleetAPI fleet = createPirateFleet(market, worldName, fleetMemory, PIRATE_FLEET_FP[i], i);
			if (fleet == null) continue;
			market.getContainingLocation().spawnFleet(market.getPrimaryEntity(), 120f + (i * 80f), 0f, fleet);
			fleet.addAssignment(FleetAssignment.PATROL_SYSTEM, market.getPrimaryEntity(), 1000f,
					"patrolling " + worldName);
			spawned++;
		}
		AntebellumModPlugin.log.info("Antebellum: spawned " + spawned
				+ " pirate fleets at " + worldName + " (" + (int) PIRATE_FLEET_FP[0] + " and "
				+ (int) PIRATE_FLEET_FP[1] + " combat FP).");
	}

	protected static CampaignFleetAPI createPirateFleet(MarketAPI market, String worldName, String fleetMemory,
			float combatFP, int index) {
		FleetParamsV3 params = new FleetParamsV3(
				market,
				market.getLocationInHyperspace(),
				Factions.PIRATES,
				null,
				index == 0 ? FleetTypes.PATROL_SMALL : FleetTypes.PATROL_MEDIUM,
				combatFP,
				0f, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.withOfficers = true;
		CampaignFleetAPI fleet = FleetFactoryV3.createFleet(params);
		if (fleet == null) {
			AntebellumModPlugin.log.warn("Antebellum: failed to create a " + worldName + " pirate fleet of "
					+ (int) combatFP + " combat FP.");
			return null;
		}
		fleet.setFaction(Factions.PIRATES, true);
		fleet.setNoAutoDespawn(Boolean.TRUE);
		fleet.setName(index == 0 ? worldName + " Pirate Picket" : worldName + " Pirate Fleet");
		fleet.getMemoryWithoutUpdate().set(fleetMemory, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_SOURCE_MARKET, market.getId());
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_PIRATE, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_LOW_REP_IMPACT, true);
		return fleet;
	}
}
