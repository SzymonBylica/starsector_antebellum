package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Entities;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.deciv.DecivTracker;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;

import antebellum.AntebellumModPlugin;

/**
 * Success effects for Second AI War strategic bombing.
 * Nachiketa is decivilized. Eochu Bres stays a colony: every industry is disrupted,
 * ruins are added, and the orbital solar array is removed. Once the physical
 * mirrors are gone, Eochu Bres also gains the vanilla Cold condition.
 */
public class SAWStrategicBombingEffects {

	public static final String MARKET_NACHIKETA = "nachiketa";
	public static final String MARKET_EOCHU = "eochu_bres";
	/** Vanilla condition id for the Eochu Bres mirrors. The condition is named Orbital Solar Array. */
	public static final String EOCHU_MIRROR_CONDITION = Conditions.SOLAR_ARRAY;
	/** Vanilla Cold. Applied after the Eochu Bres mirrors are gone. */
	public static final String EOCHU_COLD_CONDITION = Conditions.COLD;
	/** Vanilla Hybrasil ids for the three mirrors that orbit Eochu Bres. */
	public static final String[] EOCHU_MIRROR_IDS = {
			"eochu_bres_mirror1",
			"eochu_bres_mirror2",
			"eochu_bres_mirror3",
	};

	private SAWStrategicBombingEffects() {
	}

	public static String applyNachiketa(MarketAPI market) {
		if (market == null) return "Nachiketa is missing.";
		if (market.isPlanetConditionMarketOnly()) {
			return market.getName() + " is already decivilized.";
		}
		DecivTracker.decivilize(market, false, true);
		AntebellumModPlugin.log.info("Antebellum: strategic bombing decivilized " + market.getName()
				+ " and added ruins.");
		return null;
	}

	public static String applyEochu(MarketAPI market) {
		if (market == null) return "Eochu Bres is missing.";
		if (market.isPlanetConditionMarketOnly()) {
			return market.getName() + " is already decivilized.";
		}
		int disrupted = disruptEveryIndustry(market);
		addSurveyedRuins(market);
		boolean removedCondition = removeMirrorCondition(market);
		// Experimental: keep the mirrors for a short bombardment coda while they
		// close toward the planet. Set SAWEochuMirrorBombingScript.ENABLED to false
		// to restore immediate removal.
		String mirrors = SAWEochuMirrorBombingScript.beginAfterBombing(market);
		boolean addedCold = applyColdIfMirrorsGone(market);
		AntebellumModPlugin.log.info("Antebellum: strategic bombing of " + market.getName()
				+ " disrupted " + disrupted + " industries, added ruins, "
				+ (removedCondition ? "removed the orbital solar array, " : "found no orbital solar array, ")
				+ mirrors
				+ (addedCold ? " Added the cold condition." : ""));
		return null;
	}

	protected static int disruptEveryIndustry(MarketAPI market) {
		int duration = MarketCMD.getBombardDisruptDuration();
		int count = 0;
		List<Industry> industries = market.getIndustries();
		if (industries == null) return 0;
		for (int i = 0; i < industries.size(); i++) {
			Industry industry = industries.get(i);
			if (industry == null) continue;
			industry.setDisrupted(duration);
			count++;
		}
		return count;
	}

	protected static void addSurveyedRuins(MarketAPI market) {
		String ruinsId = ruinsForSize(market.getSize());
		if (market.hasCondition(Conditions.RUINS_SCATTERED)) market.removeCondition(Conditions.RUINS_SCATTERED);
		if (market.hasCondition(Conditions.RUINS_WIDESPREAD)) market.removeCondition(Conditions.RUINS_WIDESPREAD);
		if (market.hasCondition(Conditions.RUINS_EXTENSIVE)) market.removeCondition(Conditions.RUINS_EXTENSIVE);
		if (market.hasCondition(Conditions.RUINS_VAST)) market.removeCondition(Conditions.RUINS_VAST);
		String id = market.addCondition(ruinsId);
		MarketConditionAPI ruins = market.getSpecificCondition(id);
		if (ruins != null) ruins.setSurveyed(true);
	}

	protected static String ruinsForSize(int size) {
		if (size <= 3) return Conditions.RUINS_SCATTERED;
		if (size <= 4) return Conditions.RUINS_WIDESPREAD;
		if (size <= 6) return Conditions.RUINS_EXTENSIVE;
		return Conditions.RUINS_VAST;
	}

	protected static boolean removeMirrorCondition(MarketAPI market) {
		if (!market.hasCondition(EOCHU_MIRROR_CONDITION)) return false;
		market.removeCondition(EOCHU_MIRROR_CONDITION);
		market.reapplyConditions();
		return true;
	}

	/**
	 * Adds vanilla Cold to Eochu Bres once its stellar mirrors are gone.
	 * Does nothing while the orbital solar array or any of those mirrors remain,
	 * or if Cold is already present. Load uses this so a save whose mirrors were
	 * already destroyed still picks Cold up.
	 */
	public static boolean applyColdIfMirrorsGone() {
		return applyColdIfMirrorsGone(findMarket(MARKET_EOCHU));
	}

	public static boolean applyColdIfMirrorsGone(MarketAPI market) {
		if (market == null) return false;
		if (!lookedForPhysicalMirrors(market)) return false;
		if (market.hasCondition(EOCHU_MIRROR_CONDITION)) return false;
		if (!findPhysicalMirrors(market).isEmpty()) return false;
		if (market.hasCondition(EOCHU_COLD_CONDITION)) return false;
		market.addCondition(EOCHU_COLD_CONDITION);
		market.reapplyConditions();
		AntebellumModPlugin.log.info("Antebellum: " + market.getName()
				+ " gained the cold condition after its stellar mirrors were gone.");
		return true;
	}

	/** True when the planet and its location can be inspected for stellar mirrors. */
	protected static boolean lookedForPhysicalMirrors(MarketAPI market) {
		if (market == null) return false;
		SectorEntityToken planet = market.getPrimaryEntity();
		return planet != null && planet.getContainingLocation() != null;
	}

	/**
	 * Removes stellar-mirror custom entities that orbit Eochu Bres.
	 * {@link LocationAPI#removeEntity} is public. The Qaras mirror is in another system and is left alone.
	 */
	protected static String removePhysicalMirrors(MarketAPI market) {
		if (market == null) {
			return "could not look for stellar mirrors because the market is missing.";
		}
		SectorEntityToken planet = market.getPrimaryEntity();
		if (planet == null || planet.getContainingLocation() == null) {
			return "could not look for stellar mirrors because the planet is missing.";
		}
		LocationAPI location = planet.getContainingLocation();
		List<SectorEntityToken> found = findPhysicalMirrors(market);
		if (found.isEmpty()) {
			return "found no stellar-mirror entities orbiting the planet.";
		}
		StringBuilder ids = new StringBuilder();
		for (int i = 0; i < found.size(); i++) {
			SectorEntityToken mirror = found.get(i);
			if (i > 0) ids.append(", ");
			ids.append(mirror.getId() != null ? mirror.getId() : mirror.getName());
			location.removeEntity(mirror);
		}
		return "removed stellar-mirror entities " + ids + ".";
	}

	/** Stellar mirrors that orbit Eochu Bres. The Qaras mirror is in another system and is left out. */
	protected static List<SectorEntityToken> findPhysicalMirrors(MarketAPI market) {
		List<SectorEntityToken> found = new ArrayList<SectorEntityToken>();
		if (market == null) return found;
		SectorEntityToken planet = market.getPrimaryEntity();
		if (planet == null || planet.getContainingLocation() == null) return found;
		LocationAPI location = planet.getContainingLocation();
		collectMirrors(location.getAllEntities(), planet, found);
		if (market.getConnectedEntities() != null) {
			collectMirrors(market.getConnectedEntities(), planet, found);
		}
		for (int i = 0; i < EOCHU_MIRROR_IDS.length; i++) {
			SectorEntityToken known = Global.getSector().getEntityById(EOCHU_MIRROR_IDS[i]);
			if (known != null && !found.contains(known)) found.add(known);
		}
		return found;
	}

	protected static void collectMirrors(Iterable<SectorEntityToken> entities, SectorEntityToken planet,
			List<SectorEntityToken> found) {
		if (entities == null) return;
		for (SectorEntityToken entity : entities) {
			if (entity == null || found.contains(entity)) continue;
			if (!isStellarMirror(entity)) continue;
			if (!orbitsPlanet(entity, planet)) continue;
			found.add(entity);
		}
	}

	protected static boolean isStellarMirror(SectorEntityToken entity) {
		if (Entities.STELLAR_MIRROR.equals(entity.getCustomEntityType())) return true;
		return entity.hasTag(Tags.STELLAR_MIRROR);
	}

	protected static boolean orbitsPlanet(SectorEntityToken entity, SectorEntityToken planet) {
		if (entity == planet) return false;
		SectorEntityToken focus = entity.getOrbitFocus();
		int guard = 0;
		while (focus != null && guard++ < 8) {
			if (focus == planet) return true;
			if (planet.getId() != null && planet.getId().equals(focus.getId())) return true;
			focus = focus.getOrbitFocus();
		}
		return false;
	}

	public static boolean nachiketaAlreadyLost() {
		MarketAPI market = findMarket(MARKET_NACHIKETA);
		return market == null || market.isPlanetConditionMarketOnly();
	}

	public static boolean eochuAlreadyLost() {
		MarketAPI market = findMarket(MARKET_EOCHU);
		return market == null || market.isPlanetConditionMarketOnly();
	}

	protected static MarketAPI findMarket(String key) {
		if (key == null || Global.getSector() == null) return null;
		if (Global.getSector().getEconomy() != null) {
			MarketAPI market = Global.getSector().getEconomy().getMarket(key);
			if (market != null) return market;
		}
		SectorEntityToken entity = Global.getSector().getEntityById(key);
		if (entity instanceof PlanetAPI && entity.getMarket() != null) return entity.getMarket();
		if (entity != null && entity.getMarket() != null) return entity.getMarket();
		return null;
	}
}
