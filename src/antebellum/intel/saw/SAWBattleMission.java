package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.NavigationModulePlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Second AI War battle proof of concept. One Tri-Tachyon force and one Hegemony force muster at
 * source worlds, travel to a listed destination, and fight. Escorts travel with the lead fleet.
 *
 * Glasnir is the Valhalla planet id {@code glasnir}. The spelling Glasir does not match and is not
 * replaced with another world. Ratatosk is planet id {@code ratatosk}. Druj is planet id
 * {@code duzahk2} in Duzahk. Ogre is planet id {@code tia2} in Tia. Killa, Hanan Pacha, and
 * Salamanca are Yma worlds {@code killa}, {@code hanan_pacha}, and {@code salamanca}. Nidhogg is
 * {@code nidhogg}. Maxios is planet id {@code maxios} in Magec. There is no Maxios system and no
 * Salamanca system. Nova Maxios, id {@code new_maxios}, is a different station and is not used
 * for Maxios.
 */
public class SAWBattleMission implements EveryFrameScript {

	public static final String PLACE_GLASNIR = "glasnir";
	public static final String PLACE_RATATOSK = "ratatosk";
	public static final String PLACE_DRUJ = "duzahk2";
	public static final String PLACE_OGRE = "tia2";
	public static final String PLACE_KILLA = "killa";
	public static final String PLACE_HANAN_PACHA = "hanan_pacha";
	public static final String PLACE_SALAMANCA = "salamanca";
	public static final String PLACE_NIDHOGG = "nidhogg";
	public static final String PLACE_MAXIOS = "maxios";
	public static final String[] PLACES = {
			PLACE_GLASNIR, PLACE_RATATOSK, PLACE_DRUJ, PLACE_OGRE, PLACE_KILLA,
			PLACE_HANAN_PACHA, PLACE_SALAMANCA, PLACE_NIDHOGG, PLACE_MAXIOS};
	public static final String[] PLACE_NAMES = {
			"Glasnir", "Ratatosk", "Druj", "Ogre", "Killa",
			"Hanan Pacha", "Salamanca", "Nidhogg", "Maxios"};
	/** Starting weight for every battle destination. Random picks use these weights. */
	public static final int[] PLACE_WEIGHTS = {10, 10, 10, 10, 10, 10, 10, 10, 10};

	public static final String[] TT_SOURCES = {"culann", "eochu_bres"};
	public static final String[] TT_SOURCE_NAMES = {"Culann", "Eochu Bres"};
	public static final String[] HEG_SOURCES = {"jangala", "chicomoztoc", "eventide"};
	public static final String[] HEG_SOURCE_NAMES = {"Jangala", "Chicomoztoc", "Eventide"};

	public static final float[] SIZE_FP = {190f, 220f, 240f, 270f, 300f};
	public static final float[] SIZE_CHANCE = {0.10f, 0.25f, 0.30f, 0.25f, 0.10f};

	public static final float PREP_DAYS = SAWDisruptPlanetMission.PREP_DAYS;
	public static final float LEASH_DAYS = 7f;
	public static final float WINNER_STAY_DAYS = 30f;
	public static final float HOLD_MARGIN = SAWDisruptPlanetMission.RAID_HOLD_MARGIN;
	public static final float GATHER_WAIT_DAYS = SAWHyperspaceGather.WAIT_DAYS;
	public static final float GATHER_TIME_LIMIT_DAYS = SAWHyperspaceGather.TIME_LIMIT_DAYS;
	public static final float ESCORT_RANGE = 500f;
	public static final float HUNT_RANGE = 2500f;
	public static final float MOSTLY_DESTROYED_FRACTION = SAWDisruptPlanetMission.MOSTLY_DESTROYED_FRACTION;
	public static final int BONUS_POINTS = 5;

	public static final String MEM_FLEET = "$ante_saw_battleFleet";
	public static final String MEM_ACTIVE = "$ante_saw_battleActive";

	protected enum Phase {
		PREP,
		TRAVEL,
		GATHER,
		APPROACH,
		LEASH,
		HUNT,
		WINNER_STAY,
		RETREAT,
		DONE,
	}

	protected static class Force {
		String factionId;
		String sourceId;
		float rolledFP;
		float spawnFP;
		List<CampaignFleetAPI> fleets = new ArrayList<CampaignFleetAPI>();
		Phase phase = Phase.PREP;
		long arriveTimestamp;
		long stayTimestamp;
		boolean arrived;
		boolean defeated;
		boolean fightLogged;
		boolean retreated;
		boolean sourceGone;
		/** True when this force spawned with more than one fleet and gathers before entering. */
		boolean gatherTrip;
		boolean gatherTimedOut;
		SectorEntityToken gatherPoint;
		SectorEntityToken inSystemWaypoint;
		boolean waypointReached;
		long gatherStartTimestamp;
		long gatherReadyTimestamp;
		List<CampaignFleetAPI> gatherCommitted = new ArrayList<CampaignFleetAPI>();
		List<CampaignFleetAPI> joinedPlace = new ArrayList<CampaignFleetAPI>();
		/** Fleets already given the outer-jump order after the hyperspace wait. */
		List<CampaignFleetAPI> outerJumpOrdered = new ArrayList<CampaignFleetAPI>();
	}

	protected String placeId;
	/** True for the Hanan Pacha destruction battle spawned at devastation 200. */
	protected boolean hananDestruction;
	protected Force triTachyon;
	protected Force hegemony;
	protected long startTimestamp;
	protected boolean bonusAwarded;
	protected boolean eventClosed;
	protected String outcome;
	protected boolean done;
	protected float holdDays;
	protected long holdStarted;

	public static String spawn(String args) {
		return spawn(args, false);
	}

	/**
	 * The Hanan Pacha destruction battle starts even when that world already has a battle.
	 * The new battle stays open through the later bombardment animation.
	 */
	public static SAWBattleMission spawnDespiteExisting(String args, float holdDays) {
		if (!SecondAIWar.isActive()) {
			spawnFailure("unknown place", "The Second AI War event is not running. Use AnteWarStart first.");
			return null;
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) {
			spawnFailure(resolved.placeName, resolved.error);
			return null;
		}
		SAWBattleMission mission = new SAWBattleMission();
		String error = mission.begin(resolved);
		if (error != null) {
			spawnFailure(resolved.placeName, error);
			return null;
		}
		mission.holdFightingFor(holdDays);
		Global.getSector().addScript(mission);
		return mission;
	}

	protected static String spawn(String args, boolean allowBusy) {
		if (!SecondAIWar.isActive()) {
			return spawnFailure("unknown place", "The Second AI War event is not running. Use AnteWarStart first.");
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return spawnFailure("unknown place", SAWCeasefire.BLOCK_MESSAGE);
		}
		ResolveResult resolved = resolve(args);
		if (!resolved.ok) return spawnFailure(resolved.placeName, resolved.error);
		if (!allowBusy && isDestinationBusy(resolved.placeId)) {
			return spawnFailure(resolved.placeName, placeName(resolved.placeId) + " already has a battle.");
		}

		SAWBattleMission mission = new SAWBattleMission();
		String error = mission.begin(resolved);
		if (error != null) return spawnFailure(resolved.placeName, error);
		Global.getSector().addScript(mission);
		return mission.describeSpawn();
	}

	public void holdFightingFor(float days) {
		holdDays = days;
		holdStarted = Global.getSector().getClock().getTimestamp();
	}

	public void markHananDestruction() {
		hananDestruction = true;
	}

	public static SAWBattleMission findHananDestructionBattle() {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWBattleMission) || script.isDone()) continue;
			SAWBattleMission mission = (SAWBattleMission) script;
			if (mission.hananDestruction) return mission;
		}
		return null;
	}

	/**
	 * True when both destruction-battle lead fleets are at Hanan Pacha and their orders
	 * have changed to engage, or those fleets are already in a battle there.
	 */
	public boolean destructionFightStarted() {
		if (!hananDestruction || !bothArrived()) return false;
		CampaignFleetAPI tt = lead(triTachyon);
		CampaignFleetAPI heg = lead(hegemony);
		if (!fleetNearHanan(tt) || !fleetNearHanan(heg)) return false;
		return fleetEngaging(tt, heg) && fleetEngaging(heg, tt);
	}

	protected boolean fleetNearHanan(CampaignFleetAPI fleet) {
		SectorEntityToken destination = place();
		if (destination == null || !fleetAlive(fleet) || fleet.isEmpty()) return false;
		if (fleet.getContainingLocation() != destination.getContainingLocation()) return false;
		float reach = destination.getRadius() + fleet.getRadius() + HOLD_MARGIN;
		return Misc.getDistance(fleet, destination) <= reach;
	}

	protected boolean fleetEngaging(CampaignFleetAPI fleet, CampaignFleetAPI enemy) {
		if (fleet == null || enemy == null) return false;
		if (fleet.getBattle() != null) return true;
		return assignmentIs(fleet, FleetAssignment.INTERCEPT, enemy);
	}

	protected boolean holdingFight() {
		if (holdStarted == 0L || holdDays <= 0f) return false;
		return Global.getSector().getClock().getElapsedDaysSince(holdStarted) < holdDays;
	}

	public static boolean isActive() {
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWBattleMission && !script.isDone()) return true;
		}
		return false;
	}

	public static boolean isDestinationBusy(String placeId) {
		if (placeId == null) return false;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (!(script instanceof SAWBattleMission) || script.isDone()) continue;
			if (placeId.equals(((SAWBattleMission) script).placeId)) return true;
		}
		return false;
	}

	public static boolean allDestinationsBusy() {
		for (int i = 0; i < PLACES.length; i++) {
			if (!isDestinationBusy(PLACES[i])) return false;
		}
		return true;
	}

	/**
	 * Kept for callers that still use the earlier two-destination name.
	 * True only when every listed battle destination is busy.
	 */
	public static boolean bothDestinationsBusy() {
		return allDestinationsBusy();
	}

	protected static String freeDestination(Random random) {
		List<Integer> free = new ArrayList<Integer>();
		for (int i = 0; i < PLACES.length; i++) {
			if (!isDestinationBusy(PLACES[i])) free.add(Integer.valueOf(i));
		}
		if (free.isEmpty()) return null;
		int picked = SAWTargetWeights.pickFrom(random, free, PLACE_WEIGHTS);
		if (picked < 0) return null;
		return PLACES[picked];
	}

	public static void abortAll() {
		List<EveryFrameScript> copy = new ArrayList<EveryFrameScript>(Global.getSector().getScripts());
		for (EveryFrameScript script : copy) {
			if (script instanceof SAWBattleMission) {
				((SAWBattleMission) script).abortBecauseWarEnded();
			}
		}
	}

	public static String describeOptions() {
		StringBuilder places = new StringBuilder();
		for (int i = 0; i < PLACES.length; i++) {
			if (i > 0) places.append(", ");
			places.append(PLACE_NAMES[i]).append(" [").append(PLACES[i]).append("]");
		}
		return "Places: " + places + ". "
				+ "Tri-Tachyon sources: Culann [culann], Eochu Bres [eochu_bres]. "
				+ "Hegemony sources: Jangala [jangala], Chicomoztoc [chicomoztoc], Eventide [eventide]. "
				+ "Glasir does not match a planet or market. Use random to pick a free destination and both sources. "
				+ "Each destination can have one battle at a time. "
				+ "Yma, with Salamanca, is already an active system. There is no Salamanca system and no Maxios system. "
				+ "Maxios is in Magec. Nova Maxios is a different station and is not used.";
	}

	protected static class ResolveResult {
		boolean ok;
		String error;
		String placeId;
		String placeName;
		String ttSourceId;
		String hegSourceId;
	}

	/**
	 * Empty args are not resolved here. {@code random} picks the place and both sources.
	 * A place may be followed by one or both source worlds. Chicko resolves to Chicomoztoc.
	 * Glasir is reported and rejected.
	 */
	public static ResolveResult resolve(String args) {
		ResolveResult result = new ResolveResult();
		result.placeName = "unknown place";
		String raw = args == null ? "" : args.trim();
		if (raw.isEmpty()) {
			result.error = "No battle place given. " + describeOptions();
			return result;
		}
		raw = raw.replaceAll("(?i)eochu\\s+bres", "eochu_bres");
		raw = raw.replaceAll("(?i)hanan\\s+pacha", "hanan_pacha");
		raw = raw.replaceAll("(?i)maxios\\s+system", "maxios_system");
		raw = raw.replaceAll("(?i)salamanca\\s+system", "salamanca_system");

		String[] parts = raw.split("\\s+");
		Random random = new Random();
		int index = 0;
		if ("random".equalsIgnoreCase(parts[0])) {
			String free = freeDestination(random);
			if (free == null) {
				result.placeName = "all battle destinations";
				result.error = "All battle destinations are busy.";
				return result;
			}
			result.placeId = free;
			index = 1;
		} else {
			String place = matchPlace(parts[0]);
			if (place == null) {
				result.error = placeMismatch(parts[0]);
				return result;
			}
			result.placeId = place;
			index = 1;
		}
		result.placeName = placeName(result.placeId);

		String tt = null;
		String heg = null;
		for (int i = index; i < parts.length; i++) {
			String source = matchSource(parts[i]);
			if (source == null) {
				result.error = "\"" + parts[i] + "\" did not match Culann, Eochu Bres, Jangala, Chicomoztoc, or Eventide.";
				return result;
			}
			if (isTtSource(source)) {
				if (tt != null) {
					result.error = "Two Tri-Tachyon sources were given.";
					return result;
				}
				tt = source;
			} else {
				if (heg != null) {
					result.error = "Two Hegemony sources were given.";
					return result;
				}
				heg = source;
			}
		}
		if (tt == null) tt = pickOwnedSource(TT_SOURCES, Factions.TRITACHYON, random);
		if (heg == null) heg = pickOwnedSource(HEG_SOURCES, Factions.HEGEMONY, random);
		if (tt == null) {
			result.error = "No Tri-Tachyon battle source is currently owned by Tri-Tachyon.";
			return result;
		}
		if (heg == null) {
			result.error = "No Hegemony battle source is currently owned by the Hegemony.";
			return result;
		}
		result.ttSourceId = tt;
		result.hegSourceId = heg;
		result.ok = true;
		return result;
	}

	protected static String matchPlace(String token) {
		String norm = normalize(token);
		if ("glasir".equals(norm)) return null;
		for (int i = 0; i < PLACES.length; i++) {
			if (norm.equals(normalize(PLACES[i])) || norm.equals(normalize(PLACE_NAMES[i]))) return PLACES[i];
		}
		return null;
	}

	protected static String placeMismatch(String token) {
		String norm = normalize(token);
		if ("glasir".equals(norm)) {
			return "\"Glasir\" did not match a planet or market. The Valhalla planet is Glasnir, id glasnir. No other world was substituted.";
		}
		if ("duzhak".equals(norm) || "duzahk".equals(norm)) {
			return "\"" + token + "\" did not match a battle place. The Duzahk world is Druj, id duzahk2. No other world was substituted.";
		}
		if ("maxiosystem".equals(norm)) {
			return "\"Maxios system\" did not match a star system. Maxios is planet id maxios in Magec. No other world was substituted.";
		}
		if ("salamancasystem".equals(norm)) {
			return "\"Salamanca system\" did not match a star system. Salamanca is planet id salamanca in Yma. No other world was substituted.";
		}
		if ("newmaxios".equals(norm) || "novamaxios".equals(norm)) {
			return "\"" + token + "\" is not Maxios. Nova Maxios is station id new_maxios. No other world was substituted.";
		}
		return "\"" + token + "\" did not match a listed battle place. No other world was substituted.";
	}

	protected static String matchSource(String token) {
		String norm = normalize(token);
		if ("chicko".equals(norm) || "chicomoztoc".equals(norm)) return "chicomoztoc";
		if ("culann".equals(norm)) return "culann";
		if ("eochubres".equals(norm) || "eochu".equals(norm)) return "eochu_bres";
		if ("jangala".equals(norm)) return "jangala";
		if ("eventide".equals(norm) || "samarra".equals(norm)) return "eventide";
		return null;
	}

	protected static String pickOwnedSource(String[] sources, String factionId, Random random) {
		ArrayList<String> open = new ArrayList<String>();
		for (int i = 0; i < sources.length; i++) {
			MarketAPI source = Global.getSector().getEconomy().getMarket(sources[i]);
			if (source != null && source.getPrimaryEntity() != null && factionId.equals(source.getFactionId())) {
				open.add(sources[i]);
			}
		}
		if (open.isEmpty()) return null;
		return open.get(random.nextInt(open.size()));
	}

	protected static boolean isTtSource(String sourceId) {
		return "culann".equals(sourceId) || "eochu_bres".equals(sourceId);
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}

	protected static String placeName(String placeId) {
		for (int i = 0; i < PLACES.length; i++) {
			if (PLACES[i].equals(placeId)) return PLACE_NAMES[i];
		}
		return placeId;
	}

	protected String begin(ResolveResult resolved) {
		placeId = resolved.placeId;
		SectorEntityToken place = place();
		if (place == null || place.getContainingLocation() == null) {
			return "Battle place " + placeName(placeId) + " is missing.";
		}

		triTachyon = createForce(Factions.TRITACHYON, resolved.ttSourceId);
		if (triTachyon == null) return "Failed to create the Tri-Tachyon force at " + sourceName(resolved.ttSourceId) + ".";
		hegemony = createForce(Factions.HEGEMONY, resolved.hegSourceId);
		if (hegemony == null) {
			despawnForce(triTachyon);
			return "Failed to create the Hegemony force at " + sourceName(resolved.hegSourceId) + ".";
		}

		startTimestamp = Global.getSector().getClock().getTimestamp();
		givePrep(triTachyon);
		givePrep(hegemony);
		Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);

		String message = describeSpawn();
		AntebellumModPlugin.log.info("Antebellum: battle start " + message);
		postMessage(message, false);
		return null;
	}

	protected Force createForce(String factionId, String sourceId) {
		MarketAPI source = market(sourceId);
		if (source == null || source.getPrimaryEntity() == null) return null;
		if (!factionId.equals(source.getFactionId())) return null;

		Force force = new Force();
		force.factionId = factionId;
		force.sourceId = sourceId;
		force.rolledFP = rollSize();
		float[] pieces = split(force.rolledFP);
		for (int i = 0; i < pieces.length; i++) {
			CampaignFleetAPI fleet = createWarFleet(source, factionId, pieces[i], fleetType(i, pieces.length), maxShipSize(i, pieces.length));
			if (fleet == null) {
				despawnForce(force);
				return null;
			}
			fleet.setName(fleetName(i, pieces.length));
			fleet.getMemoryWithoutUpdate().set(MEM_FLEET, factionId);
			placeAt(fleet, source.getPrimaryEntity(), 80f + i * 40f);
			force.fleets.add(fleet);
			force.spawnFP += Math.max(1f, fleet.getFleetPoints());
		}
		refreshForceHostility(force);
		return force;
	}

	public static float rollSize() {
		float r = new Random().nextFloat();
		float cumulative = 0f;
		for (int i = 0; i < SIZE_FP.length; i++) {
			cumulative += SIZE_CHANCE[i];
			if (r < cumulative) return SIZE_FP[i];
		}
		return SIZE_FP[SIZE_FP.length - 1];
	}

	/**
	 * One fleet, a lead plus a small picket, or a lead plus a medium fleet plus a small picket.
	 * The requested combat fleet points add up to the rolled size.
	 */
	protected float[] split(float total) {
		float r = new Random().nextFloat();
		if (r < 0.34f) return new float[] {total};
		if (r < 0.67f) {
			float small = 45f;
			if (total - small < 80f) small = 40f;
			return new float[] {total - small, small};
		}
		float small = 40f;
		float medium = 70f;
		return new float[] {total - small - medium, medium, small};
	}

	protected String fleetType(int index, int count) {
		if (count == 1 || index == 0) return FleetTypes.TASK_FORCE;
		if (index == count - 1) return FleetTypes.PATROL_SMALL;
		return FleetTypes.PATROL_MEDIUM;
	}

	protected int maxShipSize(int index, int count) {
		if (count > 1 && index == count - 1) return 2;
		if (count > 2 && index == 1) return 3;
		return -1;
	}

	protected String fleetName(int index, int count) {
		if (count == 1 || index == 0) return "Battle Force";
		if (index == count - 1) return "Battle Picket";
		return "Battle Detachment";
	}

	protected CampaignFleetAPI createWarFleet(MarketAPI source, String factionId, float combatFP, String fleetType,
			int maxShipSize) {
		FleetParamsV3 params = new FleetParamsV3(
				source,
				source.getLocationInHyperspace(),
				factionId,
				null,
				fleetType,
				combatFP,
				0f, 0f, 0f, 0f, 0f,
				0f);
		params.ignoreMarketFleetSizeMult = Boolean.TRUE;
		params.withOfficers = true;
		if (maxShipSize > 0) params.maxShipSize = maxShipSize;
		CampaignFleetAPI fleet = FleetFactoryV3.createFleet(params);
		if (fleet == null) return null;
		fleet.setFaction(factionId, true);
		fleet.setNoAutoDespawn(Boolean.TRUE);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_WAR_FLEET, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_LOW_REP_IMPACT, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_FIGHT_TO_THE_LAST, true);
		clearPlayerHostility(fleet);
		holdMissionCourse(fleet);
		return fleet;
	}

	protected void placeAt(CampaignFleetAPI fleet, SectorEntityToken around, float offset) {
		around.getContainingLocation().spawnFleet(around, offset, 0f, fleet);
	}

	protected String describeSpawn() {
		return "Battle at " + placeName(placeId) + ": "
				+ factionName(Factions.TRITACHYON) + " from " + sourceName(triTachyon.sourceId)
				+ " (" + describeForce(triTachyon) + ") and "
				+ factionName(Factions.HEGEMONY) + " from " + sourceName(hegemony.sourceId)
				+ " (" + describeForce(hegemony) + "). "
				+ "Escorts follow the lead fleet. Prep " + (int) PREP_DAYS
				+ " days. A force of several fleets gathers in hyperspace near the destination for up to "
				+ (int) GATHER_TIME_LIMIT_DAYS + " days, then goes to the jump it waited at and enters through that jump, "
				+ "then regroups at the matching jump inside the system, then travels, then a "
				+ (int) LEASH_DAYS + "-day leash.";
	}

	protected String describeForce(Force force) {
		return (int) force.rolledFP + " combat FP in " + force.fleets.size()
				+ (force.fleets.size() == 1 ? " fleet" : " fleets")
				+ ", " + (int) force.spawnFP + " FP spawned";
	}

	protected void givePrep(Force force) {
		SectorEntityToken source = sourceEntity(force);
		if (source == null) return;
		float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
		if (left < 0.2f) left = 0.2f;
		CampaignFleetAPI lead = lead(force);
		orderLead(lead, FleetAssignment.ORBIT_PASSIVE, source, left, "preparing for battle at " + placeName(placeId));
		orderEscorts(force);
	}

	protected void giveTravel(Force force) {
		SectorEntityToken destination = place();
		if (destination == null) return;
		CampaignFleetAPI lead = lead(force);
		orderLead(lead, FleetAssignment.GO_TO_LOCATION, destination, 1000f, "traveling to " + placeName(placeId));
		ignoreInterdictionRetreat(force);
		orderEscorts(force);
	}

	protected int livingFleetCount(Force force) {
		if (force == null) return 0;
		int count = 0;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (fleetAlive(fleet) && !fleet.isEmpty()) count++;
		}
		return count;
	}

	protected void beginTravel(Force force) {
		if (force == null) return;
		if (livingFleetCount(force) > 1 && ensureGatherPoint(force) != null) {
			force.gatherTrip = true;
			force.phase = Phase.TRAVEL;
			giveGatherTravel(force);
			AntebellumModPlugin.log.info("Antebellum: battle " + factionName(force.factionId)
					+ " traveling to gather at " + SAWHyperspaceGather.name(force.gatherPoint)
					+ " near " + placeName(placeId) + ".");
			return;
		}
		force.gatherTrip = false;
		force.phase = Phase.TRAVEL;
		giveTravel(force);
	}

	protected SectorEntityToken ensureGatherPoint(Force force) {
		if (force == null) return null;
		if (force.gatherPoint != null && force.gatherPoint.getContainingLocation() != null) return force.gatherPoint;
		force.gatherPoint = SAWHyperspaceGather.pick(place());
		return force.gatherPoint;
	}

	protected void giveGatherTravel(Force force) {
		SectorEntityToken gather = ensureGatherPoint(force);
		if (gather == null) {
			beginApproach(force, false);
			return;
		}
		String text = "traveling to gather for the battle at " + placeName(placeId);
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty() || fleet.getBattle() != null) continue;
			if (isResupplying(fleet)) continue;
			keepGatherFleet(fleet, true);
			if (SAWHyperspaceGather.fleetAtGather(fleet, gather, HOLD_MARGIN)) {
				orderFleet(fleet, FleetAssignment.ORBIT_PASSIVE, gather, GATHER_TIME_LIMIT_DAYS + 1f,
						"waiting to gather for the battle at " + placeName(placeId));
			} else {
				orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, gather, 1000f, text);
			}
		}
	}

	protected void giveGatherWait(Force force) {
		giveGatherTravel(force);
	}

	protected void beginGather(Force force) {
		force.phase = Phase.GATHER;
		if (force.gatherStartTimestamp == 0L) {
			force.gatherStartTimestamp = Global.getSector().getClock().getTimestamp();
		}
		giveGatherWait(force);
		AntebellumModPlugin.log.info("Antebellum: battle " + factionName(force.factionId)
				+ " gathering at " + SAWHyperspaceGather.name(force.gatherPoint)
				+ " near " + placeName(placeId)
				+ ". Form-up wait " + (int) GATHER_WAIT_DAYS + " day, time limit "
				+ (int) GATHER_TIME_LIMIT_DAYS + " days.");
	}

	protected void beginApproach(Force force, boolean timedOut) {
		force.gatherTimedOut = timedOut;
		force.gatherCommitted.clear();
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (!timedOut || SAWHyperspaceGather.fleetAtGather(fleet, force.gatherPoint, HOLD_MARGIN)
					|| fightingAtGather(fleet, force.gatherPoint)) {
				force.gatherCommitted.add(fleet);
			}
		}
		if (force.gatherCommitted.isEmpty() && lead(force) != null) force.gatherCommitted.add(lead(force));
		force.outerJumpOrdered.clear();
		force.gatherTrip = false;
		force.phase = Phase.APPROACH;
		force.inSystemWaypoint = SAWHyperspaceGather.pickInSystemWaypoint(force.gatherPoint, place());
		force.waypointReached = force.inSystemWaypoint == null;
		int missing = missingGatherCount(force);
		String via = force.inSystemWaypoint != null
				? " by " + SAWHyperspaceGather.name(force.inSystemWaypoint) : "";
		if (timedOut) {
			AntebellumModPlugin.log.info("Antebellum: battle gather time limit expired at "
					+ SAWHyperspaceGather.name(force.gatherPoint)
					+ " with " + missing + " missing fleet" + (missing == 1 ? "" : "s")
					+ ". The arrived force is entering " + placeName(placeId) + via
					+ ". Missing fleets stay assigned and keep traveling to catch up.");
		} else {
			AntebellumModPlugin.log.info("Antebellum: battle " + factionName(force.factionId)
					+ " gathered at " + SAWHyperspaceGather.name(force.gatherPoint)
					+ "; entering " + placeName(placeId) + via + ".");
		}
		giveApproach(force);
	}

	protected void giveApproach(Force force) {
		if (force == null) return;
		if (!force.waypointReached && force.inSystemWaypoint != null) {
			giveWaypointApproach(force);
			return;
		}
		SectorEntityToken destination = place();
		if (destination == null) return;
		keepGatherAssigned(force, false);
		CampaignFleetAPI lead = leadForApproach(force);
		orderLead(lead, FleetAssignment.GO_TO_LOCATION, destination, 1000f, "traveling to " + placeName(placeId));
		ignoreInterdictionRetreat(force);
		orderEscorts(force);
		orderCatchUp(force);
	}

	protected void giveWaypointApproach(Force force) {
		if (force == null || force.inSystemWaypoint == null) return;
		keepGatherAssigned(force, true);
		ignoreInterdictionRetreat(force);
		String wait = "regrouping at " + SAWHyperspaceGather.name(force.inSystemWaypoint)
				+ " for the battle at " + placeName(placeId);
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty() || fleet.getBattle() != null) continue;
			if (isResupplying(fleet)) continue;
			if (force.gatherTimedOut && catchingUp(force, fleet)) continue;
			orderApproachHop(force, fleet, wait);
		}
		orderCatchUp(force);
	}

	protected void orderApproachHop(Force force, CampaignFleetAPI fleet, String waitText) {
		SectorEntityToken hop = approachHop(force, fleet);
		if (hop == null || force == null) return;
		SectorEntityToken entrance = SAWHyperspaceGather.pickHyperEntrance(force.gatherPoint, place());
		if (entrance != null && hop == entrance) {
			if (!force.outerJumpOrdered.contains(fleet)) force.outerJumpOrdered.add(fleet);
			orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, entrance, 1000f,
					"going to " + SAWHyperspaceGather.name(entrance) + " to enter " + placeName(placeId));
			return;
		}
		if (hop == force.inSystemWaypoint && fleetAtWaypoint(force, fleet)) {
			orderFleet(fleet, FleetAssignment.ORBIT_PASSIVE, force.inSystemWaypoint, 2f, waitText);
			return;
		}
		orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, hop, 1000f,
				"entering " + placeName(placeId) + " by " + SAWHyperspaceGather.name(hop));
	}

	protected SectorEntityToken approachHop(Force force, CampaignFleetAPI fleet) {
		if (force == null) return place();
		if (force.inSystemWaypoint == null) return place();
		if (force.waypointReached && fleetInTargetSystem(fleet)) return place();
		return SAWHyperspaceGather.entryHop(fleet, force.gatherPoint, force.inSystemWaypoint, place(),
				force.outerJumpOrdered.contains(fleet));
	}

	protected boolean fleetInTargetSystem(CampaignFleetAPI fleet) {
		SectorEntityToken destination = place();
		if (!fleetAlive(fleet) || destination == null) return false;
		return fleet.getContainingLocation() == destination.getContainingLocation();
	}

	protected CampaignFleetAPI leadForApproach(Force force) {
		if (force != null && force.gatherTimedOut && !force.gatherCommitted.isEmpty()) {
			for (int i = 0; i < force.gatherCommitted.size(); i++) {
				CampaignFleetAPI fleet = force.gatherCommitted.get(i);
				if (fleetAlive(fleet) && !fleet.isEmpty()) return fleet;
			}
		}
		return lead(force);
	}

	protected void orderCatchUp(Force force) {
		if (force == null || !force.gatherTimedOut) return;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!catchingUp(force, fleet) || fleet.getBattle() != null) continue;
			keepGatherFleet(fleet, !force.waypointReached);
			if (force.inSystemWaypoint != null && (!force.waypointReached || !fleetInTargetSystem(fleet))) {
				orderApproachHop(force, fleet, "catching up with the battle force at " + placeName(placeId));
				continue;
			}
			SectorEntityToken destination = place();
			if (destination == null) continue;
			orderFleet(fleet, FleetAssignment.GO_TO_LOCATION, destination, 1000f,
					"catching up with the battle force at " + placeName(placeId));
		}
	}

	protected boolean catchingUp(Force force, CampaignFleetAPI fleet) {
		if (force == null || !force.gatherTimedOut || !fleetAlive(fleet) || fleet.isEmpty()) return false;
		if (force.joinedPlace.contains(fleet) || force.gatherCommitted.contains(fleet)) return false;
		return true;
	}

	protected void markJoined(Force force) {
		SectorEntityToken destination = place();
		if (force == null || destination == null) return;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (fleetNearPlace(fleet, destination) && !force.joinedPlace.contains(fleet)) {
				force.joinedPlace.add(fleet);
			}
		}
	}

	protected boolean forceNearPlaceForArrival(Force force) {
		SectorEntityToken destination = place();
		if (destination == null || force == null) return false;
		boolean any = false;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(force, fleet)) continue;
			any = true;
			if (!fleetNearPlace(fleet, destination)) return false;
		}
		return any;
	}

	protected boolean fleetNearPlace(CampaignFleetAPI fleet, SectorEntityToken destination) {
		if (!fleetAlive(fleet) || destination == null) return false;
		if (fleet.getContainingLocation() != destination.getContainingLocation()) return false;
		float reach = destination.getRadius() + fleet.getRadius() + HOLD_MARGIN;
		return Misc.getDistance(fleet, destination) <= reach;
	}

	protected boolean gatherFinished(Force force) {
		if (force == null || force.gatherStartTimestamp == 0L) return false;
		float waited = Global.getSector().getClock().getElapsedDaysSince(force.gatherStartTimestamp);
		if (waited >= GATHER_TIME_LIMIT_DAYS) return true;
		if (mostForceMissing(force) || !forceGathered(force)) {
			force.gatherReadyTimestamp = 0L;
			return false;
		}
		if (force.gatherReadyTimestamp == 0L) {
			force.gatherReadyTimestamp = Global.getSector().getClock().getTimestamp();
		}
		return Global.getSector().getClock().getElapsedDaysSince(force.gatherReadyTimestamp) >= GATHER_WAIT_DAYS;
	}

	/** True when more than half of the living force is not yet at the gather point. */
	protected boolean mostForceMissing(Force force) {
		if (force == null) return true;
		int living = 0;
		int arrived = 0;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			living++;
			if (SAWHyperspaceGather.fleetAtGather(fleet, force.gatherPoint, HOLD_MARGIN)
					|| fightingAtGather(fleet, force.gatherPoint)) {
				arrived++;
			}
		}
		if (living == 0) return true;
		return (living - arrived) * 2 > living;
	}

	protected boolean fleetAtWaypoint(Force force, CampaignFleetAPI fleet) {
		if (force == null || !fleetAlive(fleet) || fleet.isEmpty()) return false;
		if (fleet.getBattle() != null && force.inSystemWaypoint != null
				&& fleet.getContainingLocation() == force.inSystemWaypoint.getContainingLocation()) {
			return SAWHyperspaceGather.fleetAtWaypoint(fleet, force.inSystemWaypoint, HUNT_RANGE);
		}
		return SAWHyperspaceGather.fleetAtWaypoint(fleet, force.inSystemWaypoint, HOLD_MARGIN);
	}

	protected boolean forceAtWaypoint(Force force) {
		if (force == null || force.inSystemWaypoint == null) return true;
		boolean any = false;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (catchingUp(force, fleet)) continue;
			any = true;
			if (!fleetAtWaypoint(force, fleet)) return false;
		}
		return any;
	}

	protected boolean forceGathered(Force force) {
		boolean any = false;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			any = true;
			if (!SAWHyperspaceGather.fleetAtGather(fleet, force.gatherPoint, HOLD_MARGIN)) return false;
		}
		return any;
	}

	protected boolean anyFleetAtGather(Force force) {
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (fleetAlive(fleet) && !fleet.isEmpty()
					&& SAWHyperspaceGather.fleetAtGather(fleet, force.gatherPoint, HOLD_MARGIN)) {
				return true;
			}
		}
		return false;
	}

	protected boolean fightingAtGather(CampaignFleetAPI fleet, SectorEntityToken gather) {
		if (!fleetAlive(fleet) || fleet.getBattle() == null || gather == null) return false;
		return fleet.getContainingLocation() == gather.getContainingLocation();
	}

	protected int missingGatherCount(Force force) {
		int missing = 0;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			if (!force.gatherCommitted.contains(fleet)) missing++;
		}
		return missing;
	}

	protected void keepGatherAssigned(Force force, boolean traveling) {
		if (force == null) return;
		for (int i = 0; i < force.fleets.size(); i++) {
			keepGatherFleet(force.fleets.get(i), traveling);
		}
	}

	protected void keepGatherFleet(CampaignFleetAPI fleet, boolean traveling) {
		if (!fleetAlive(fleet)) return;
		holdMissionCourse(fleet);
		if (traveling) {
			fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true);
		} else {
			fleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_IGNORES_OTHER_FLEETS);
		}
	}

	protected void orderFleet(CampaignFleetAPI fleet, FleetAssignment assignment, SectorEntityToken target,
			float days, String text) {
		if (!fleetAlive(fleet) || assignment == null || target == null) return;
		boolean planetOrbit = hasPlanetOrbit(fleet);
		clearPlanetOrbit(fleet);
		if (!planetOrbit && assignmentIs(fleet, assignment, target)) return;
		fleet.clearAssignments();
		holdMissionCourse(fleet);
		fleet.addAssignment(assignment, target, days, text);
	}

	protected void giveLeash(Force force) {
		SectorEntityToken destination = place();
		if (destination == null) return;
		CampaignFleetAPI lead = lead(force);
		orderLead(lead, FleetAssignment.ORBIT_PASSIVE, destination, LEASH_DAYS + 1f,
				"holding at " + placeName(placeId));
		clearPlanetOrbit(lead);
		orderEscorts(force);
	}

	protected void giveHunt(Force force, CampaignFleetAPI target) {
		CampaignFleetAPI lead = lead(force);
		if (lead == null) return;
		if (target != null) {
			orderLead(lead, FleetAssignment.INTERCEPT, target, 1f, "engaging a hostile fleet");
		} else {
			SectorEntityToken destination = place();
			if (destination == null) return;
			orderLead(lead, FleetAssignment.ORBIT_AGGRESSIVE, destination, 2f,
					"looking for a fight near " + placeName(placeId));
			clearPlanetOrbit(lead);
		}
		orderEscorts(force);
	}

	protected void giveRetreat(Force force) {
		SectorEntityToken source = sourceEntity(force);
		CampaignFleetAPI lead = lead(force);
		if (lead == null || source == null) {
			despawnForce(force);
			force.phase = Phase.DONE;
			force.retreated = true;
			return;
		}
		orderLead(lead, FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source, 1000f,
				"retreating to " + sourceName(force.sourceId));
		lead.setNoAutoDespawn(Boolean.FALSE);
		for (int i = 1; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet)) continue;
			fleet.clearAssignments();
			holdMissionCourse(fleet);
			clearPlanetOrbit(fleet);
			fleet.addAssignment(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source, 1000f,
					"retreating to " + sourceName(force.sourceId));
			fleet.setNoAutoDespawn(Boolean.FALSE);
		}
		force.phase = Phase.RETREAT;
		force.retreated = true;
	}

	protected void orderLead(CampaignFleetAPI lead, FleetAssignment assignment, SectorEntityToken target,
			float days, String text) {
		if (!fleetAlive(lead) || target == null) return;
		holdMissionCourse(lead);
		if (assignmentIs(lead, assignment, target)) return;
		lead.clearAssignments();
		lead.addAssignment(assignment, target, days, text);
	}

	/**
	 * Escorts stay with the lead. {@link FleetAssignment#FOLLOW} only asks the tactical AI to chase
	 * the lead. That chase does not break a planet orbit, and once the lead leaves the system the
	 * strategic AI drops the chase, so the escort can keep orbiting the source while its status still
	 * says it is following. A separated escort is sent to the lead. An escort that is with the lead
	 * takes the same course as the lead.
	 */
	protected void orderEscorts(Force force) {
		CampaignFleetAPI lead = lead(force);
		if (lead == null) return;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (fleet == lead || !fleetAlive(fleet) || fleet.getBattle() != null) continue;
			holdMissionCourse(fleet);
			if (isResupplying(fleet)) continue;
			if (!escortWithLead(fleet, lead) || lead.getBattle() != null) {
				orderEscort(fleet, FleetAssignment.GO_TO_LOCATION, lead, 1000f, "following the battle force");
				continue;
			}
			orderEscortAlong(force, fleet);
		}
	}

	protected void orderEscortAlong(Force force, CampaignFleetAPI fleet) {
		CampaignFleetAPI lead = lead(force);
		FleetAssignmentDataAPI leadOrder = lead != null ? lead.getCurrentAssignment() : null;
		switch (force.phase) {
		case PREP: {
			SectorEntityToken source = sourceEntity(force);
			float left = PREP_DAYS - Global.getSector().getClock().getElapsedDaysSince(startTimestamp);
			if (left < 0.2f) left = 0.2f;
			orderEscort(fleet, FleetAssignment.ORBIT_PASSIVE, source, left,
					"preparing for battle at " + placeName(placeId));
			break;
		}
		case TRAVEL:
		case APPROACH:
			orderEscort(fleet, FleetAssignment.GO_TO_LOCATION, place(), 1000f,
					"traveling to " + placeName(placeId));
			break;
		case LEASH:
			orderEscort(fleet, FleetAssignment.ORBIT_PASSIVE, place(), LEASH_DAYS + 1f,
					"holding at " + placeName(placeId));
			break;
		case HUNT:
		case WINNER_STAY:
			if (leadOrder != null && leadOrder.getTarget() != null
					&& (leadOrder.getAssignment() == FleetAssignment.INTERCEPT
					|| leadOrder.getAssignment() == FleetAssignment.ORBIT_AGGRESSIVE
					|| leadOrder.getAssignment() == FleetAssignment.ORBIT_PASSIVE)) {
				orderEscort(fleet, leadOrder.getAssignment(), leadOrder.getTarget(), 2f,
						leadOrder.getActionText());
			} else {
				orderEscort(fleet, FleetAssignment.ORBIT_AGGRESSIVE, place(), 2f,
						"looking for a fight near " + placeName(placeId));
			}
			break;
		default:
			orderEscort(fleet, FleetAssignment.GO_TO_LOCATION, lead, 1000f, "following the battle force");
			break;
		}
	}

	protected void orderEscort(CampaignFleetAPI fleet, FleetAssignment assignment, SectorEntityToken target,
			float days, String text) {
		if (!fleetAlive(fleet) || assignment == null || target == null) return;
		boolean planetOrbit = hasPlanetOrbit(fleet);
		clearPlanetOrbit(fleet);
		if (!planetOrbit && assignmentIs(fleet, assignment, target)) return;
		fleet.clearAssignments();
		holdMissionCourse(fleet);
		if (text == null) text = "following the battle force";
		fleet.addAssignment(assignment, target, days, text);
	}

	protected boolean escortWithLead(CampaignFleetAPI fleet, CampaignFleetAPI lead) {
		if (!fleetAlive(fleet) || !fleetAlive(lead)) return false;
		if (fleet.getContainingLocation() != lead.getContainingLocation()) return false;
		float reach = ESCORT_RANGE + fleet.getRadius() + lead.getRadius();
		return Misc.getDistance(fleet, lead) <= reach;
	}

	protected void holdLeadForEscorts(Force force) {
		CampaignFleetAPI lead = lead(force);
		SectorEntityToken destination = place();
		if (!fleetAlive(lead) || destination == null || lead.getBattle() != null) return;
		if (lead.getContainingLocation() != destination.getContainingLocation()) return;
		float reach = destination.getRadius() + lead.getRadius() + HOLD_MARGIN;
		if (Misc.getDistance(lead, destination) > reach) return;
		if (needsLeadOrder(force, FleetAssignment.ORBIT_PASSIVE, destination)) {
			orderLead(lead, FleetAssignment.ORBIT_PASSIVE, destination, 2f,
					"waiting for the battle force at " + placeName(placeId));
		}
		clearPlanetOrbit(lead);
	}

	protected void holdMissionCourse(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_FLEET_DO_NOT_GET_SIDETRACKED, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_BUSY, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NO_MILITARY_RESPONSE, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_NOT_CHASING_GHOST, true);
		fleet.getMemoryWithoutUpdate().set(MemFlags.DO_NOT_TRY_TO_AVOID_NEARBY_FLEETS, true);
	}

	protected void ignoreInterdictionRetreat(Force force) {
		if (force == null) return;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.getAI() == null) continue;
			if (!(fleet.getAI() instanceof ModularFleetAIAPI)) continue;
			NavigationModulePlugin nav = ((ModularFleetAIAPI) fleet.getAI()).getNavModule();
			if (nav != null) nav.clearAvoidList();
		}
	}

	protected void clearPlanetOrbit(CampaignFleetAPI fleet) {
		if (!hasPlanetOrbit(fleet)) return;
		fleet.setOrbit(null);
		if (fleet.getVelocity() != null) fleet.getVelocity().set(0f, 0f);
	}

	protected boolean hasPlanetOrbit(CampaignFleetAPI fleet) {
		return fleet != null && fleet.getOrbit() != null && fleet.getCircularOrbitPeriod() > 0f;
	}

	protected void refreshForceHostility(Force force) {
		if (force == null) return;
		String enemy = opposing(force.factionId);
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet)) continue;
			clearPlayerHostility(fleet);
			Misc.makeHostileToFaction(fleet, enemy, 30f);
		}
	}

	protected void clearPlayerHostility(CampaignFleetAPI fleet) {
		if (fleet == null) return;
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
		fleet.getMemoryWithoutUpdate().unset(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE);
	}

	@Override
	public boolean isDone() {
		return done;
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (done) return;
		if (!SecondAIWar.isActive()) {
			abortBecauseWarEnded();
			return;
		}
		if (place() == null) {
			finishBattle("Battle place " + placeName(placeId) + " disappeared.");
			return;
		}

		refreshForceHostility(triTachyon);
		refreshForceHostility(hegemony);
		standDownMissingSource(triTachyon);
		standDownMissingSource(hegemony);
		tickForce(triTachyon, hegemony);
		tickForce(hegemony, triTachyon);
		resolveDefeats();
		maybeFinish();
	}

	protected void tickForce(Force force, Force enemy) {
		if (force == null || force.phase == Phase.DONE) return;
		prune(force);
		if (force.phase == Phase.RETREAT) {
			tickRetreat(force);
			return;
		}
		if (lead(force) == null) return;
		if (forceInBattle(force)) {
			logFight(force, enemy);
			if (force.phase == Phase.GATHER || (force.phase == Phase.TRAVEL && force.gatherTrip)) {
				giveGatherTravel(force);
			} else if (force.phase == Phase.APPROACH) {
				orderCatchUp(force);
				if (!force.waypointReached && force.inSystemWaypoint != null) {
					giveWaypointApproach(force);
				} else {
					orderEscorts(force);
				}
			} else {
				orderEscorts(force);
			}
			return;
		}

		SectorEntityToken destination = place();
		switch (force.phase) {
		case PREP:
			if (Global.getSector().getClock().getElapsedDaysSince(startTimestamp) >= PREP_DAYS) {
				beginTravel(force);
			} else if (needsLeadOrder(force, FleetAssignment.ORBIT_PASSIVE, sourceEntity(force))) {
				givePrep(force);
			} else {
				orderEscorts(force);
			}
			break;
		case TRAVEL:
			ignoreInterdictionRetreat(force);
			if (force.gatherTrip) {
				keepGatherAssigned(force, true);
				if (ensureGatherPoint(force) == null) {
					beginApproach(force, false);
				} else if (anyFleetAtGather(force)) {
					beginGather(force);
				} else {
					giveGatherTravel(force);
				}
				break;
			}
			if (forceNearPlace(force)) {
				arrive(force);
			} else if (leadNearPlace(force)) {
				// The lead can reach the planet before its escorts. Holding the lead here
				// and then sending it back to GO_TO on the next tick made the fleet switch
				// between orbiting and traveling for as long as an escort was still out.
				holdLeadForEscorts(force);
				orderEscorts(force);
			} else if (needsLeadOrder(force, FleetAssignment.GO_TO_LOCATION, destination)) {
				giveTravel(force);
			} else {
				orderEscorts(force);
			}
			break;
		case GATHER:
			ignoreInterdictionRetreat(force);
			keepGatherAssigned(force, true);
			if (ensureGatherPoint(force) == null) {
				beginApproach(force, false);
			} else if (gatherFinished(force)) {
				boolean timedOut = !forceGathered(force)
						&& Global.getSector().getClock().getElapsedDaysSince(force.gatherStartTimestamp) >= GATHER_TIME_LIMIT_DAYS;
				beginApproach(force, timedOut);
			} else {
				giveGatherWait(force);
			}
			break;
		case APPROACH:
			ignoreInterdictionRetreat(force);
			keepGatherAssigned(force, !force.waypointReached);
			markJoined(force);
			orderCatchUp(force);
			if (!force.waypointReached && force.inSystemWaypoint != null) {
				if (forceAtWaypoint(force)) {
					force.waypointReached = true;
					AntebellumModPlugin.log.info("Antebellum: battle " + factionName(force.factionId)
							+ " regrouped at " + SAWHyperspaceGather.name(force.inSystemWaypoint)
							+ "; traveling to " + placeName(placeId) + ".");
				}
				giveApproach(force);
				break;
			}
			if (forceNearPlaceForArrival(force)) {
				arrive(force);
			} else if (leadNearPlace(force)) {
				holdLeadForEscorts(force);
				orderEscorts(force);
			} else if (needsLeadOrder(force, FleetAssignment.GO_TO_LOCATION, destination)) {
				giveApproach(force);
			} else {
				orderEscorts(force);
			}
			break;
		case LEASH:
			if (bothArrived() && enemyAlive(enemy)) {
				keepEngaged(force, enemy);
			} else if (Global.getSector().getClock().getElapsedDaysSince(force.arriveTimestamp) >= LEASH_DAYS) {
				force.phase = Phase.HUNT;
				logHunt(force);
				giveHunt(force, findHostile(force));
			} else if (!leadNearPlace(force) || needsLeadOrder(force, FleetAssignment.ORBIT_PASSIVE, destination)) {
				giveLeash(force);
			} else {
				clearPlanetOrbit(lead(force));
				orderEscorts(force);
			}
			break;
		case HUNT:
			if (bothArrived() && enemyAlive(enemy) && !eventClosed) {
				keepEngaged(force, enemy);
			} else {
				CampaignFleetAPI hostile = findHostile(force);
				CampaignFleetAPI lead = lead(force);
				if (hostile != null && needsLeadOrder(force, FleetAssignment.INTERCEPT, hostile)) {
					giveHunt(force, hostile);
				} else if (hostile == null && destination != null
						&& needsLeadOrder(force, FleetAssignment.ORBIT_AGGRESSIVE, destination)) {
					giveHunt(force, null);
				} else {
					orderEscorts(force);
				}
				if (lead != null) clearPlanetOrbit(lead);
			}
			break;
		case WINNER_STAY:
			if (!holdingFight()
					&& Global.getSector().getClock().getElapsedDaysSince(force.stayTimestamp) >= WINNER_STAY_DAYS) {
				giveRetreat(force);
			} else {
				CampaignFleetAPI hostile = findHostile(force);
				if (hostile != null && needsLeadOrder(force, FleetAssignment.INTERCEPT, hostile)) {
					giveHunt(force, hostile);
				} else if (hostile == null && destination != null
						&& needsLeadOrder(force, FleetAssignment.ORBIT_AGGRESSIVE, destination)) {
					giveHunt(force, null);
				} else {
					orderEscorts(force);
				}
			}
			break;
		default:
			break;
		}
	}

	protected void arrive(Force force) {
		force.arrived = true;
		force.arriveTimestamp = Global.getSector().getClock().getTimestamp();
		if (eventClosed && !force.defeated) {
			force.phase = Phase.WINNER_STAY;
			force.stayTimestamp = force.arriveTimestamp;
			giveHunt(force, findHostile(force));
		} else {
			force.phase = Phase.LEASH;
			giveLeash(force);
		}
		String message = factionName(force.factionId) + " battle force arrived at " + placeName(placeId) + ".";
		AntebellumModPlugin.log.info("Antebellum: battle arrival " + message);
		postMessage(message, false);
		if (bothArrived()) {
			String fight = "Both battle forces are at " + placeName(placeId) + " and can fight.";
			AntebellumModPlugin.log.info("Antebellum: battle fight " + fight);
			postMessage(fight, false);
			engageEnemy(triTachyon, hegemony);
			engageEnemy(hegemony, triTachyon);
			if (hananDestruction && destructionFightStarted()) {
				SAWYmaWarEffects.startHananSequenceFromBattle();
			}
		}
	}

	protected void engageEnemy(Force force, Force enemy) {
		CampaignFleetAPI target = lead(enemy);
		if (target == null) target = firstAlive(enemy);
		if (target == null) return;
		giveHunt(force, target);
		logFight(force, enemy);
	}

	protected void keepEngaged(Force force, Force enemy) {
		CampaignFleetAPI target = lead(enemy);
		if (target == null) return;
		if (needsLeadOrder(force, FleetAssignment.INTERCEPT, target)) engageEnemy(force, enemy);
		else orderEscorts(force);
	}

	protected void logFight(Force force, Force enemy) {
		if (force.fightLogged) return;
		if (!forceInBattle(force) && !bothArrived()) return;
		force.fightLogged = true;
		String message = factionName(force.factionId) + " battle force is fighting at " + placeName(placeId);
		if (enemy != null) message += " against " + factionName(enemy.factionId);
		message += ".";
		AntebellumModPlugin.log.info("Antebellum: battle fight " + message);
	}

	protected void logHunt(Force force) {
		String message = factionName(force.factionId) + " battle force is looking for a fight near "
				+ placeName(placeId) + ".";
		AntebellumModPlugin.log.info("Antebellum: battle fight " + message);
	}

	protected void resolveDefeats() {
		boolean ttLost = triTachyon != null && !triTachyon.defeated && !leavingAfterMission(triTachyon)
				&& forceDefeated(triTachyon);
		boolean hegLost = hegemony != null && !hegemony.defeated && !leavingAfterMission(hegemony)
				&& forceDefeated(hegemony);
		if (holdingFight()) return;
		if (!ttLost && !hegLost) return;

		if (ttLost) markDefeated(triTachyon);
		if (hegLost) markDefeated(hegemony);

		if (!bonusAwarded && ttLost && hegLost) {
			bonusAwarded = true;
			eventClosed = true;
			String draw = "Battle at " + placeName(placeId) + " ended with both forces defeated. No bonus points.";
			AntebellumModPlugin.log.info("Antebellum: battle bonus " + draw);
			outcome = draw;
		} else if (!bonusAwarded && ttLost) {
			awardBonus(hegemony);
			beginWinnerStay(hegemony);
		} else if (!bonusAwarded && hegLost) {
			awardBonus(triTachyon);
			beginWinnerStay(triTachyon);
		}
	}

	protected void markDefeated(Force loser) {
		loser.defeated = true;
		String message = factionName(loser.factionId) + " battle force was defeated at " + placeName(placeId) + ".";
		AntebellumModPlugin.log.info("Antebellum: battle defeat " + message);
		postMessage(message, true);
		outcome = message;
		if (lead(loser) != null) giveRetreat(loser);
		else loser.phase = Phase.DONE;
	}

	protected void beginWinnerStay(Force winner) {
		if (winner == null || winner.defeated || lead(winner) == null) return;
		if (winner.phase == Phase.RETREAT || winner.phase == Phase.DONE) return;
		if (!winner.arrived) return;
		winner.phase = Phase.WINNER_STAY;
		winner.stayTimestamp = Global.getSector().getClock().getTimestamp();
		giveHunt(winner, findHostile(winner));
	}

	protected void awardBonus(Force winner) {
		bonusAwarded = true;
		eventClosed = true;
		SAWBalanceIntel balance = SAWBalanceIntel.get();
		int points = Factions.HEGEMONY.equals(winner.factionId) ? BONUS_POINTS : -BONUS_POINTS;
		if (balance != null) {
			String desc = factionName(winner.factionId) + " won the battle at " + placeName(placeId);
			String tooltip = factionName(winner.factionId) + " defeated the opposing battle force at "
					+ placeName(placeId) + " and gained " + BONUS_POINTS + " bonus balance points.";
			balance.addFactor(new SAWMissionFactor(points, desc, tooltip), null);
			balance.checkThresholds(null);
		}
		String message = factionName(winner.factionId) + " gains " + BONUS_POINTS
				+ " bonus war-balance points for the battle at " + placeName(placeId) + ".";
		AntebellumModPlugin.log.info("Antebellum: battle bonus " + message + SAWLog.balanceTotal() + ".");
		postMessage(message, false);
		outcome = message;
	}

	/**
	 * A retreat or despawn after the battle is over is not a defeat.
	 * Defeat is only the force dropping to the threshold or being destroyed while still fighting.
	 */
	protected boolean leavingAfterMission(Force force) {
		if (force == null) return false;
		if (force.phase == Phase.RETREAT || force.phase == Phase.DONE) return true;
		return force.retreated;
	}

	protected boolean forceDefeated(Force force) {
		if (force == null) return true;
		prune(force);
		if (force.spawnFP <= 0f) return false;
		float remaining = remainingFP(force);
		return remaining <= force.spawnFP * MOSTLY_DESTROYED_FRACTION;
	}

	protected float remainingFP(Force force) {
		float fp = 0f;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (fleetAlive(fleet) && !fleet.isEmpty()) fp += fleet.getFleetPoints();
		}
		return fp;
	}

	protected void standDownMissingSource(Force force) {
		if (force == null || force.phase == Phase.DONE) return;
		if (sourceEntity(force) != null) return;
		if (!force.sourceGone) {
			force.sourceGone = true;
			AntebellumModPlugin.log.info("Antebellum: battle " + factionName(force.factionId)
					+ " source " + sourceName(force.sourceId)
					+ " disappeared. The force is standing down. No substitute world used.");
		}
		giveRetreat(force);
	}

	protected void tickRetreat(Force force) {
		boolean any = false;
		SectorEntityToken source = sourceEntity(force);
		if (source == null) {
			despawnForce(force);
			force.phase = Phase.DONE;
			return;
		}
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet)) continue;
			any = true;
			if (fleet.getBattle() != null || isResupplying(fleet)) continue;
			if (!assignmentIs(fleet, FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source)) {
				if (fleet.getOrbit() != null) fleet.setOrbit(null);
				fleet.clearAssignments();
				holdMissionCourse(fleet);
				fleet.setNoAutoDespawn(Boolean.FALSE);
				fleet.addAssignment(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, source, 1000f,
						"retreating to " + sourceName(force.sourceId));
			}
		}
		if (!any) force.phase = Phase.DONE;
	}

	protected CampaignFleetAPI findHostile(Force force) {
		CampaignFleetAPI lead = lead(force);
		SectorEntityToken destination = place();
		if (lead == null || destination == null) return null;
		LocationAPI location = destination.getContainingLocation();
		if (location == null || lead.getContainingLocation() != location) return null;
		CampaignFleetAPI best = null;
		float bestDist = HUNT_RANGE;
		List<CampaignFleetAPI> fleets = location.getFleets();
		for (int i = 0; i < fleets.size(); i++) {
			CampaignFleetAPI other = fleets.get(i);
			if (!fleetAlive(other) || other.isEmpty()) continue;
			if (belongsTo(force, other) || belongsTo(triTachyon, other) || belongsTo(hegemony, other)) continue;
			if (other.getMemoryWithoutUpdate().getString(MEM_FLEET) != null) continue;
			if (!lead.isHostileTo(other)) continue;
			float dist = Misc.getDistance(lead, other);
			if (dist < bestDist) {
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}

	protected boolean belongsTo(Force force, CampaignFleetAPI fleet) {
		for (int i = 0; i < force.fleets.size(); i++) {
			if (force.fleets.get(i) == fleet) return true;
		}
		return false;
	}

	protected boolean bothArrived() {
		return triTachyon != null && hegemony != null && triTachyon.arrived && hegemony.arrived
				&& !triTachyon.defeated && !hegemony.defeated;
	}

	protected boolean enemyAlive(Force enemy) {
		return enemy != null && !enemy.defeated && lead(enemy) != null;
	}

	protected boolean leadNearPlace(Force force) {
		SectorEntityToken destination = place();
		CampaignFleetAPI lead = lead(force);
		if (destination == null || !fleetAlive(lead) || lead.isEmpty()) return false;
		if (lead.getContainingLocation() != destination.getContainingLocation()) return false;
		float reach = destination.getRadius() + lead.getRadius() + HOLD_MARGIN;
		return Misc.getDistance(lead, destination) <= reach;
	}

	protected boolean forceNearPlace(Force force) {
		SectorEntityToken destination = place();
		if (destination == null || force == null) return false;
		boolean any = false;
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) continue;
			any = true;
			if (fleet.getContainingLocation() != destination.getContainingLocation()) return false;
			float reach = destination.getRadius() + fleet.getRadius() + HOLD_MARGIN;
			if (Misc.getDistance(fleet, destination) > reach) return false;
		}
		return any;
	}

	protected boolean forceInBattle(Force force) {
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (fleetAlive(fleet) && fleet.getBattle() != null) return true;
		}
		return false;
	}

	protected boolean needsLeadOrder(Force force, FleetAssignment assignment, SectorEntityToken target) {
		CampaignFleetAPI lead = lead(force);
		if (!fleetAlive(lead) || lead.getBattle() != null) return false;
		holdMissionCourse(lead);
		if (isResupplying(lead)) return false;
		return !assignmentIs(lead, assignment, target);
	}

	protected boolean assignmentIs(CampaignFleetAPI fleet, FleetAssignment assignment, SectorEntityToken target) {
		if (fleet == null) return false;
		FleetAssignmentDataAPI current = fleet.getCurrentAssignment();
		if (current == null || current.getAssignment() != assignment) return false;
		return target == null || current.getTarget() == target;
	}

	protected boolean isResupplying(CampaignFleetAPI fleet) {
		FleetAssignmentDataAPI current = fleet != null ? fleet.getCurrentAssignment() : null;
		return current != null && current.getAssignment() == FleetAssignment.RESUPPLY;
	}

	protected CampaignFleetAPI lead(Force force) {
		if (force == null) return null;
		if (force.gatherTimedOut && !force.gatherCommitted.isEmpty()) {
			for (int i = 0; i < force.gatherCommitted.size(); i++) {
				CampaignFleetAPI fleet = force.gatherCommitted.get(i);
				if (fleetAlive(fleet) && !fleet.isEmpty()) return fleet;
			}
		}
		for (int i = 0; i < force.fleets.size(); i++) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (fleetAlive(fleet) && !fleet.isEmpty()) return fleet;
		}
		return null;
	}

	protected CampaignFleetAPI firstAlive(Force force) {
		return lead(force);
	}

	protected void prune(Force force) {
		if (force == null) return;
		for (int i = force.fleets.size() - 1; i >= 0; i--) {
			CampaignFleetAPI fleet = force.fleets.get(i);
			if (!fleetAlive(fleet) || fleet.isEmpty()) force.fleets.remove(i);
		}
	}

	protected boolean fleetAlive(CampaignFleetAPI fleet) {
		return fleet != null && fleet.isAlive() && fleet.getContainingLocation() != null && !fleet.isDespawning();
	}

	protected void despawnForce(Force force) {
		if (force == null) return;
		for (int i = 0; i < force.fleets.size(); i++) despawnFleet(force.fleets.get(i));
		force.fleets.clear();
	}

	protected void despawnFleet(CampaignFleetAPI fleet) {
		SAWFleetDespawn.fade(fleet);
	}

	protected void finishBattle(String reason) {
		outcome = describeFailure(placeName(placeId), reason);
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		despawnForce(triTachyon);
		despawnForce(hegemony);
		done = true;
		refreshActiveFlag();
	}

	protected void abortBecauseWarEnded() {
		if (done) return;
		outcome = describeFailure(placeName(placeId), "War ended; battle cancelled.");
		AntebellumModPlugin.log.info("Antebellum: " + outcome);
		despawnForce(triTachyon);
		despawnForce(hegemony);
		done = true;
		refreshActiveFlag();
	}

	protected void maybeFinish() {
		if (holdingFight()) return;
		if (forceStillOut(triTachyon) || forceStillOut(hegemony)) return;
		done = true;
		refreshActiveFlag();
	}

	protected static void refreshActiveFlag() {
		if (isActive()) Global.getSector().getMemoryWithoutUpdate().set(MEM_ACTIVE, true);
		else Global.getSector().getMemoryWithoutUpdate().unset(MEM_ACTIVE);
	}

	protected boolean forceStillOut(Force force) {
		if (force == null || force.phase == Phase.DONE) return false;
		return lead(force) != null;
	}

	protected SectorEntityToken place() {
		if (placeId == null) return null;
		return Global.getSector().getEntityById(placeId);
	}

	protected SectorEntityToken sourceEntity(Force force) {
		MarketAPI source = market(force.sourceId);
		return source != null ? source.getPrimaryEntity() : null;
	}

	protected MarketAPI market(String id) {
		return Global.getSector().getEconomy().getMarket(id);
	}

	protected String sourceName(String sourceId) {
		MarketAPI source = market(sourceId);
		if (source != null && source.getName() != null) return source.getName();
		return sourceId;
	}

	protected String factionName(String factionId) {
		FactionAPI faction = Global.getSector().getFaction(factionId);
		return faction != null ? faction.getDisplayName() : factionId;
	}

	protected String opposing(String factionId) {
		if (Factions.TRITACHYON.equals(factionId)) return Factions.HEGEMONY;
		return Factions.TRITACHYON;
	}

	protected void postMessage(String text, boolean negative) {
		MessageIntel intel = new MessageIntel(text, negative ? Misc.getNegativeHighlightColor() : Misc.getHighlightColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "ante_saw_balance"));
		Global.getSector().getIntelManager().addIntel(intel);
	}

	public static String spawnFailure(String place, String reason) {
		String message = describeFailure(place, reason);
		AntebellumModPlugin.log.info("Antebellum: " + message);
		return message;
	}

	public static String describeFailure(String place, String reason) {
		return "Battle failed at " + place + ": " + reason;
	}
}
